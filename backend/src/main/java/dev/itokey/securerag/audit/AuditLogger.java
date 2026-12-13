package dev.itokey.securerag.audit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/** 写 audit_log（主数据源）。审计失败不影响主流程，只打日志。 */
@Component
public class AuditLogger {

    private static final Logger log = LoggerFactory.getLogger(AuditLogger.class);

    private final JdbcTemplate jdbc;

    public AuditLogger(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void log(long userId, String question, String route, String hitDocsJson,
                    String execSql, boolean denied, String denyReason, long latencyMs) {
        try {
            jdbc.update("""
                    INSERT INTO audit_log
                      (user_id, question, route, hit_docs, exec_sql, denied, deny_reason, latency_ms)
                    VALUES (?, ?, ?, CAST(? AS jsonb), ?, ?, ?, ?)""",
                userId, question, route, hitDocsJson, execSql, denied,
                denyReason == null ? null : truncate(denyReason, 128), (int) latencyMs);
        } catch (Exception e) {
            log.warn("[SecureRAG] audit write failed: {}", e.getMessage());
        }
    }

    /** 拼一个扁平 JSON 对象（键值成对传入），用于 hit_docs 列记录操作详情。null 值跳过。 */
    public static String jsonObject(String... kv) {
        StringBuilder sb = new StringBuilder("{");
        for (int i = 0; i + 1 < kv.length; i += 2) {
            if (kv[i + 1] == null) continue;
            if (sb.length() > 1) sb.append(',');
            sb.append('"').append(escape(kv[i])).append("\":\"").append(escape(kv[i + 1])).append('"');
        }
        return sb.append('}').toString();
    }

    private static String escape(String s) {
        StringBuilder sb = new StringBuilder(s.length() + 8);
        for (char c : s.toCharArray()) {
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
                }
            }
        }
        return sb.toString();
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
