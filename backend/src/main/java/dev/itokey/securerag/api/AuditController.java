package dev.itokey.securerag.api;

import dev.itokey.securerag.security.DemoUserService;
import dev.itokey.securerag.security.Role;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

/** GET /api/audit?limit=50 —— 仅 ADMIN 可看，给前端审计页用。 */
@RestController
@RequestMapping("/api")
public class AuditController {

    private final DemoUserService users;
    private final JdbcTemplate jdbc;

    public AuditController(DemoUserService users, JdbcTemplate jdbc) {
        this.users = users;
        this.jdbc = jdbc;
    }

    @GetMapping("/audit")
    public List<Map<String, Object>> recent(@RequestHeader("X-Demo-User") String username,
                                            @RequestParam(defaultValue = "50") int limit) {
        if (users.load(username).role() != Role.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "只有 ADMIN 可以查看审计日志");
        }
        return jdbc.queryForList("""
                SELECT a.id, a.created_at, u.username, a.question, a.route,
                       a.denied, a.deny_reason, a.latency_ms, a.hit_docs::text AS hit_docs, a.exec_sql
                FROM audit_log a JOIN sys_user u ON u.id = a.user_id
                ORDER BY a.id DESC LIMIT ?""", Math.min(Math.max(limit, 1), 200));
    }
}
