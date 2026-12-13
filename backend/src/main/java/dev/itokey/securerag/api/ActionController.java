package dev.itokey.securerag.api;

import dev.itokey.securerag.action.CustomerActionService;
import dev.itokey.securerag.audit.AuditLogger;
import dev.itokey.securerag.security.DemoUserService;
import dev.itokey.securerag.security.UserContext;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * 人工确认接口。确认这一步完全不经过大模型：
 *   POST /api/actions/{id}/confirm
 *   POST /api/actions/{id}/cancel
 */
@RestController
@RequestMapping("/api/actions")
public class ActionController {

    private final DemoUserService users;
    private final CustomerActionService actions;
    private final AuditLogger audit;

    public ActionController(DemoUserService users, CustomerActionService actions, AuditLogger audit) {
        this.users = users;
        this.actions = actions;
        this.audit = audit;
    }

    @PostMapping("/{id}/confirm")
    public CustomerActionService.ActionOutcome confirm(@RequestHeader("X-Demo-User") String username,
                                                       @PathVariable UUID id) {
        long start = System.currentTimeMillis();
        UserContext user = users.load(username);
        var outcome = actions.confirm(user, id);
        audit.log(user.userId(), "[确认操作] " + id, "ACTION",
                AuditLogger.jsonObject("step", "确认", "action_id", id.toString(),
                        "status", outcome.status(), "result", outcome.message()),
                null, !outcome.ok(),
                outcome.ok() ? null : outcome.message(), System.currentTimeMillis() - start);
        return outcome;
    }

    @PostMapping("/{id}/cancel")
    public CustomerActionService.ActionOutcome cancel(@RequestHeader("X-Demo-User") String username,
                                                      @PathVariable UUID id) {
        long start = System.currentTimeMillis();
        UserContext user = users.load(username);
        var outcome = actions.cancel(user, id);
        audit.log(user.userId(), "[取消操作] " + id, "ACTION",
                AuditLogger.jsonObject("step", "取消", "action_id", id.toString(),
                        "status", outcome.status(), "result", outcome.message()),
                null, false, outcome.message(),
                System.currentTimeMillis() - start);
        return outcome;
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public CustomerActionService.ActionOutcome bad(IllegalArgumentException e) {
        return new CustomerActionService.ActionOutcome(false, "BAD_REQUEST", e.getMessage());
    }
}
