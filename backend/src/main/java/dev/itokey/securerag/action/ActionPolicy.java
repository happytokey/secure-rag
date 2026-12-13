package dev.itokey.securerag.action;

import dev.itokey.securerag.security.Role;
import dev.itokey.securerag.security.UserContext;

/**
 * 写权限规则：
 *  - ADMIN：可以改任意区域的客户
 *  - SALES_MANAGER：只能改自己负责区域的客户
 *  - FINANCE、INTERN：只读
 */
public final class ActionPolicy {

    private ActionPolicy() { }

    public static boolean canWrite(Role role) {
        return role == Role.ADMIN || role == Role.SALES_MANAGER;
    }

    public static boolean canTouchRegion(UserContext user, short regionId) {
        if (!canWrite(user.role())) return false;
        return user.role() == Role.ADMIN || user.regionIds().contains(regionId);
    }
}
