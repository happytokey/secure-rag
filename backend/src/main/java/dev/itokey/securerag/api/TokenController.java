package dev.itokey.securerag.api;

import dev.itokey.securerag.security.ApiTokenService;
import dev.itokey.securerag.security.DemoUserService;
import dev.itokey.securerag.security.Role;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

/**
 * 令牌管理（仅 ADMIN）：
 *   POST /api/admin/tokens            {"username":"sales_wang","name":"Claude Desktop","days":30}
 *   GET  /api/admin/tokens
 *   POST /api/admin/tokens/{id}/revoke
 */
@RestController
@RequestMapping("/api/admin/tokens")
public class TokenController {

    private final DemoUserService users;
    private final ApiTokenService tokens;

    public TokenController(DemoUserService users, ApiTokenService tokens) {
        this.users = users;
        this.tokens = tokens;
    }

    public record IssueRequest(String username, String name, Integer days) { }

    @PostMapping
    public ApiTokenService.IssuedToken issue(@RequestHeader("X-Demo-User") String admin,
                                             @RequestBody IssueRequest req) {
        requireAdmin(admin);
        try {
            return tokens.issue(req.username(), req.name(), req.days() == null ? 30 : req.days());
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    @GetMapping
    public List<Map<String, Object>> list(@RequestHeader("X-Demo-User") String admin) {
        requireAdmin(admin);
        return tokens.list();
    }

    @PostMapping("/{id}/revoke")
    public Map<String, Object> revoke(@RequestHeader("X-Demo-User") String admin, @PathVariable long id) {
        requireAdmin(admin);
        return Map.of("id", id, "revoked", tokens.revoke(id));
    }

    private void requireAdmin(String username) {
        if (users.load(username).role() != Role.ADMIN) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "只有 ADMIN 可以管理令牌");
        }
    }
}
