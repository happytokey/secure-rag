package dev.itokey.securerag.action;

import dev.itokey.securerag.security.Role;
import dev.itokey.securerag.security.UserContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * 写操作的两阶段流程：
 *   1. propose：校验权限 → 生成变更预览 → 写入 pending_action（不改业务数据）
 *   2. confirm：只有起草人本人、在有效期内、状态为 PENDING 才能执行；
 *      执行前重新校验权限，并用乐观条件（原状态未变）更新，防止确认期间数据被别人改过
 */
@Service
public class CustomerActionService {

    public static final String ACTION_UPDATE_FOLLOW_STATUS = "UPDATE_FOLLOW_STATUS";
    static final Set<String> STATUSES = Set.of("NEW", "FOLLOWING", "SIGNED", "LOST");
    static final Map<String, String> STATUS_CN = Map.of(
            "NEW", "新客户", "FOLLOWING", "跟进中", "SIGNED", "已签约", "LOST", "已流失");
    static final Duration TTL = Duration.ofMinutes(10);

    /** 不区分“不存在”和“无权限”，避免泄露其他区域的客户是否存在。 */
    private static final String NOT_ACCESSIBLE = "客户不存在或你无权操作该客户";

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;

    public CustomerActionService(JdbcTemplate jdbc, TransactionTemplate tx) {
        this.jdbc = jdbc;
        this.tx = tx;
    }

    public record PendingAction(UUID id, String actionType, long targetId, String preview,
                                String status, OffsetDateTime expiresAt) { }

    public record ActionOutcome(boolean ok, String status, String message) { }

    record CustomerRow(long id, String name, short regionId, String followStatus) { }

    // ---------------------------------------------------------------- 查询（给 AI 工具用）

    public List<Map<String, Object>> findCustomers(UserContext user, String keyword) {
        if (!ActionPolicy.canWrite(user.role()) || keyword == null || keyword.isBlank()) {
            return List.of();
        }
        String like = "%" + keyword.strip().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        return jdbc.queryForList("""
                SELECT id, name, follow_status FROM crm_customer
                WHERE name LIKE ? AND (? OR region_id = ANY (CAST(? AS smallint[])))
                ORDER BY id LIMIT 5""",
                like, user.role() == Role.ADMIN, regionArray(user));
    }

    // ---------------------------------------------------------------- 阶段 1：起草

    public PendingAction proposeFollowStatus(UserContext user, long customerId, String newStatus) {
        if (!ActionPolicy.canWrite(user.role())) {
            throw new ActionDeniedException("你的角色只能查询，不能修改数据");
        }
        String to = newStatus == null ? "" : newStatus.strip().toUpperCase();
        if (!STATUSES.contains(to)) {
            throw new ActionDeniedException("不支持的状态：" + newStatus + "，可选 NEW/FOLLOWING/SIGNED/LOST");
        }
        CustomerRow c = loadCustomer(customerId);
        if (c == null || !ActionPolicy.canTouchRegion(user, c.regionId())) {
            throw new ActionDeniedException(NOT_ACCESSIBLE);
        }
        if (c.followStatus().equals(to)) {
            throw new ActionDeniedException("客户「" + c.name() + "」当前已经是" + STATUS_CN.get(to) + "，无需修改");
        }

        UUID id = UUID.randomUUID();
        OffsetDateTime expiresAt = OffsetDateTime.now().plus(TTL);
        String preview = "将客户「%s」(ID %d) 的跟进状态从「%s」改为「%s」".formatted(
                c.name(), c.id(), STATUS_CN.get(c.followStatus()), STATUS_CN.get(to));
        String params = "{\"from\":\"%s\",\"to\":\"%s\"}".formatted(c.followStatus(), to);

        jdbc.update("""
                INSERT INTO pending_action (id, user_id, action_type, target_id, params, preview, expires_at)
                VALUES (?, ?, ?, ?, CAST(? AS jsonb), ?, ?)""",
                id, user.userId(), ACTION_UPDATE_FOLLOW_STATUS, c.id(), params, preview, expiresAt);
        return new PendingAction(id, ACTION_UPDATE_FOLLOW_STATUS, c.id(), preview, "PENDING", expiresAt);
    }

    // ---------------------------------------------------------------- 阶段 2：确认 / 取消

    public ActionOutcome confirm(UserContext user, UUID actionId) {
        return tx.execute(status -> {
            Map<String, Object> a = lockOwnPending(user, actionId);
            if (a == null) return new ActionOutcome(false, "NOT_FOUND", "操作不存在");
            String current = (String) a.get("status");
            if (!"PENDING".equals(current)) {
                return new ActionOutcome(false, current, "该操作已处理：" + current);
            }
            if (((OffsetDateTime) a.get("expires_at")).isBefore(OffsetDateTime.now())) {
                decide(actionId, "EXPIRED", "超过 " + TTL.toMinutes() + " 分钟未确认");
                return new ActionOutcome(false, "EXPIRED", "操作已过期，请重新发起");
            }

            long customerId = ((Number) a.get("target_id")).longValue();
            String params = a.get("params").toString();
            String from = jsonField(params, "from");
            String to = jsonField(params, "to");

            // 确认时重新判权：起草后权限可能被收回
            CustomerRow c = loadCustomer(customerId);
            if (c == null || !ActionPolicy.canTouchRegion(user, c.regionId())) {
                decide(actionId, "FAILED", NOT_ACCESSIBLE);
                return new ActionOutcome(false, "FAILED", NOT_ACCESSIBLE);
            }

            int n = jdbc.update("""
                    UPDATE crm_customer SET follow_status = ?
                    WHERE id = ? AND follow_status = ?
                      AND (? OR region_id = ANY (CAST(? AS smallint[])))""",
                    to, customerId, from, user.role() == Role.ADMIN, regionArray(user));
            if (n == 0) {
                decide(actionId, "FAILED", "客户状态已被修改，请重新发起");
                return new ActionOutcome(false, "FAILED", "客户状态在确认前已被修改，请重新发起");
            }
            String msg = "已执行：" + a.get("preview");
            decide(actionId, "CONFIRMED", msg);
            return new ActionOutcome(true, "CONFIRMED", msg);
        });
    }

    public ActionOutcome cancel(UserContext user, UUID actionId) {
        return tx.execute(status -> {
            Map<String, Object> a = lockOwnPending(user, actionId);
            if (a == null) return new ActionOutcome(false, "NOT_FOUND", "操作不存在");
            if (!"PENDING".equals(a.get("status"))) {
                return new ActionOutcome(false, (String) a.get("status"), "该操作已处理：" + a.get("status"));
            }
            decide(actionId, "CANCELLED", "用户取消");
            return new ActionOutcome(true, "CANCELLED", "已取消，数据未做任何修改");
        });
    }

    // ---------------------------------------------------------------- 内部方法

    /** 只返回当前用户自己起草的操作；别人的操作一律当作不存在。 */
    private Map<String, Object> lockOwnPending(UserContext user, UUID actionId) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT id, user_id, target_id, params::text AS params, preview, status, expires_at
                FROM pending_action WHERE id = ? FOR UPDATE""", actionId);
        if (rows.isEmpty()) return null;
        Map<String, Object> a = rows.get(0);
        if (((Number) a.get("user_id")).longValue() != user.userId()) return null;
        Object exp = a.get("expires_at");
        if (exp instanceof java.sql.Timestamp ts) {
            a.put("expires_at", ts.toInstant().atOffset(OffsetDateTime.now().getOffset()));
        }
        return a;
    }

    private void decide(UUID id, String status, String result) {
        jdbc.update("UPDATE pending_action SET status = ?, decided_at = now(), result = ? WHERE id = ?",
                status, result, id);
    }

    private CustomerRow loadCustomer(long id) {
        List<CustomerRow> rows = jdbc.query(
                "SELECT id, name, region_id, follow_status FROM crm_customer WHERE id = ?",
                (rs, i) -> new CustomerRow(rs.getLong("id"), rs.getString("name"),
                        rs.getShort("region_id"), rs.getString("follow_status")),
                id);
        return rows.isEmpty() ? null : rows.get(0);
    }

    static String regionArray(UserContext user) {
        return user.regionIds().stream().sorted().map(String::valueOf)
                .collect(Collectors.joining(",", "{", "}"));
    }

    /** params 由本类生成，格式固定，简单提取即可。 */
    static String jsonField(String json, String key) {
        var m = java.util.regex.Pattern.compile("\"" + key + "\"\\s*:\\s*\"([A-Z]+)\"").matcher(json);
        return m.find() ? m.group(1) : null;
    }
}
