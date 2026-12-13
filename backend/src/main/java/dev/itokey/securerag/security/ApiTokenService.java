package dev.itokey.securerag.security;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;

/**
 * API 令牌：MCP 客户端（Claude Desktop / Cursor）用它证明“我是谁”。
 * - 数据库只存 SHA-256，明文只在签发时返回一次
 * - 每次工具调用都重新校验：撤销或过期后立即失效
 * - 令牌只映射到用户名，具体权限仍从 sys_user 实时加载
 */
@Service
public class ApiTokenService {

    static final String PREFIX = "srk_";
    static final int MAX_DAYS = 90;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final JdbcTemplate jdbc;
    private final DemoUserService users;

    public ApiTokenService(JdbcTemplate jdbc, DemoUserService users) {
        this.jdbc = jdbc;
        this.users = users;
    }

    public record IssuedToken(long id, String username, String name, String token, OffsetDateTime expiresAt) { }

    public IssuedToken issue(String username, String name, int days) {
        UserContext user = users.load(username);          // 用户不存在或已禁用会抛异常
        int d = Math.min(Math.max(days, 1), MAX_DAYS);
        String token = newToken();
        String label = (name == null || name.isBlank()) ? "MCP client" : name.strip();
        OffsetDateTime expiresAt = OffsetDateTime.now().plusDays(d);
        Long id = jdbc.queryForObject("""
                INSERT INTO sys_api_token (user_id, name, token_hash, token_prefix, expires_at)
                VALUES (?, ?, ?, ?, ?) RETURNING id""",
                Long.class, user.userId(), truncate(label, 64), sha256Hex(token), token.substring(0, 12), expiresAt);
        return new IssuedToken(id, user.username(), label, token, expiresAt);
    }

    public UserContext resolve(String token) {
        if (token == null || token.isBlank()) {
            throw new InvalidTokenException("未配置 SECURERAG_TOKEN 环境变量");
        }
        if (!token.strip().startsWith(PREFIX)) {
            throw new InvalidTokenException("SECURERAG_TOKEN 格式不正确");
        }
        List<String> names = jdbc.queryForList("""
                UPDATE sys_api_token t SET last_used_at = now()
                FROM sys_user u
                WHERE t.token_hash = ? AND t.revoked_at IS NULL AND t.expires_at > now()
                  AND u.id = t.user_id
                RETURNING u.username""",
                String.class, sha256Hex(token.strip()));
        if (names.isEmpty()) {
            throw new InvalidTokenException("令牌无效、已过期或已被撤销");
        }
        return users.load(names.get(0));
    }

    public List<Map<String, Object>> list() {
        return jdbc.queryForList("""
                SELECT t.id, u.username, t.name, t.token_prefix, t.created_at, t.expires_at,
                       t.revoked_at, t.last_used_at
                FROM sys_api_token t JOIN sys_user u ON u.id = t.user_id
                ORDER BY t.id DESC""");
    }

    public boolean revoke(long id) {
        return jdbc.update("UPDATE sys_api_token SET revoked_at = now() WHERE id = ? AND revoked_at IS NULL", id) > 0;
    }

    static String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String sha256Hex(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }
}
