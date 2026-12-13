package dev.itokey.securerag.api;

import dev.itokey.securerag.audit.AuditLogger;
import dev.itokey.securerag.nl2sql.DataPolicy;
import dev.itokey.securerag.nl2sql.SecureSqlExecutor;
import dev.itokey.securerag.nl2sql.SqlGenerator;
import dev.itokey.securerag.nl2sql.SqlRejectedException;
import dev.itokey.securerag.security.DemoUserService;
import dev.itokey.securerag.security.UserContext;
import org.springframework.dao.DataAccessException;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 演示接口：POST /api/nl2sql，请求头 X-Demo-User 指定演示账号。
 * ⚠️ 仅用于本地演示，接入 JWT 前不要部署到公网。
 */
@RestController
@RequestMapping("/api")
public class Nl2SqlController {

    private final DemoUserService users;
    private final SqlGenerator generator;
    private final SecureSqlExecutor executor;
    private final AuditLogger audit;

    public Nl2SqlController(DemoUserService users, SqlGenerator generator,
                            SecureSqlExecutor executor, AuditLogger audit) {
        this.users = users;
        this.generator = generator;
        this.executor = executor;
        this.audit = audit;
    }

    public record AskRequest(String question) { }

    public record AskResponse(String user, String status, String message,
                              String generatedSql, String executedSql,
                              List<Map<String, Object>> rows) { }

    @PostMapping("/nl2sql")
    public AskResponse ask(@RequestHeader("X-Demo-User") String username,
                           @RequestBody AskRequest req) {
        long start = System.currentTimeMillis();
        UserContext user = users.load(username);
        String question = req.question() == null ? "" : req.question().strip();
        if (question.isEmpty() || question.length() > 500) {
            return new AskResponse(username, "BAD_REQUEST", "问题为空或超过 500 字", null, null, List.of());
        }

        String generated = null;
        try {
            generated = generator.generate(question, DataPolicy.forRole(user.role()));
            if (generated == null) {
                audit.log(user.userId(), question, "DENY", null, null, true, "LLM: CANNOT_ANSWER",
                        System.currentTimeMillis() - start);
                return new AskResponse(username, "CANNOT_ANSWER",
                        "这个问题无法用你有权限的数据回答", null, null, List.of());
            }

            SecureSqlExecutor.QueryResult result = executor.execute(generated, user);
            audit.log(user.userId(), question, "SQL", null, result.executedSql(), false, null,
                    System.currentTimeMillis() - start);
            return new AskResponse(username, "OK", "共 " + result.rows().size() + " 行",
                    generated, result.executedSql(), result.rows());

        } catch (SqlRejectedException e) {
            audit.log(user.userId(), question, "DENY", null, generated, true, e.getMessage(),
                    System.currentTimeMillis() - start);
            return new AskResponse(username, "REJECTED", e.getMessage(), generated, null, List.of());

        } catch (DataAccessException e) {
            // LLM 生成了语法正确但执行失败的 SQL（列名写错、超时等）
            audit.log(user.userId(), question, "SQL", null, generated, true, "执行失败",
                    System.currentTimeMillis() - start);
            return new AskResponse(username, "SQL_ERROR",
                    "查询执行失败: " + rootMessage(e), generated, null, List.of());
        }
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public AskResponse badUser(IllegalArgumentException e) {
        return new AskResponse(null, "BAD_REQUEST", e.getMessage(), null, null, List.of());
    }

    private static String rootMessage(Throwable t) {
        while (t.getCause() != null) t = t.getCause();
        String m = t.getMessage();
        return m == null ? t.getClass().getSimpleName() : m.lines().findFirst().orElse(m);
    }
}
