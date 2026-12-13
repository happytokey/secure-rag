package dev.itokey.securerag.security;

import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Array;
import java.util.HashSet;
import java.util.Set;

/**
 * 演示用：按用户名从数据库加载 UserContext。
 * 后续接入 JWT 后改为从 token 中取用户名，再调用这里加载——
 * 权限字段始终来自数据库，而不是来自请求参数。
 */
@Service
public class DemoUserService {

    private final JdbcTemplate jdbc;

    public DemoUserService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public UserContext load(String username) {
        try {
            return jdbc.queryForObject("""
                    SELECT id, username, role, dept_id, region_ids, security_level
                    FROM sys_user WHERE username = ? AND enabled""",
                (rs, i) -> new UserContext(
                        rs.getLong("id"),
                        rs.getString("username"),
                        Role.valueOf(rs.getString("role")),
                        rs.getShort("dept_id"),
                        toShortSet(rs.getArray("region_ids")),
                        rs.getInt("security_level")),
                username);
        } catch (EmptyResultDataAccessException e) {
            throw new IllegalArgumentException("未知或已禁用的用户: " + username);
        }
    }

    /** smallint[] 在不同驱动版本下可能映射为 Short[] 或 Integer[]，统一按 Number 处理。 */
    private static Set<Short> toShortSet(Array array) throws java.sql.SQLException {
        Set<Short> out = new HashSet<>();
        if (array == null) return out;
        for (Object o : (Object[]) array.getArray()) {
            out.add(((Number) o).shortValue());
        }
        return out;
    }
}
