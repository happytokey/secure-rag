package dev.itokey.securerag.nl2sql;

import dev.itokey.securerag.security.Role;

import java.util.Set;

/**
 * 角色 → 数据可见性策略。
 *  - unrestrictedRows：是否不受区域行级过滤
 *  - maskPhone      ：客户手机号是否脱敏
 *  - hideAmount     ：订单金额是否完全不可见
 */
public record DataPolicy(boolean unrestrictedRows, boolean maskPhone, boolean hideAmount) {

    public static DataPolicy forRole(Role role) {
        return switch (role) {
            case ADMIN, FINANCE  -> new DataPolicy(true,  false, false);
            case SALES_MANAGER   -> new DataPolicy(false, true,  false);
            case INTERN          -> new DataPolicy(false, true,  true);
        };
    }

    /** 该角色在 SQL 中不允许出现的列（出现即拒绝，给出明确原因）。 */
    public Set<String> deniedColumns() {
        return hideAmount ? Set.of("amount") : Set.of();
    }
}
