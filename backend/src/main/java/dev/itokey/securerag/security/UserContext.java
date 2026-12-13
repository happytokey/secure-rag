package dev.itokey.securerag.security;

import java.util.Set;

/**
 * 当前请求的用户身份。由 JWT 过滤器从数据库加载后放入请求上下文，
 * 权限判定只信任这里的字段，绝不信任 LLM 输出或前端传参。
 */
public record UserContext(
        long userId,
        String username,
        Role role,
        short deptId,
        Set<Short> regionIds,      // 空集合 = 不限区域（仅当角色允许时生效）
        int securityLevel) {

    public UserContext {
        regionIds = regionIds == null ? Set.of() : Set.copyOf(regionIds);
    }
}
