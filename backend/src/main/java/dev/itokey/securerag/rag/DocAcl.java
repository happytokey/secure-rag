package dev.itokey.securerag.rag;

import dev.itokey.securerag.security.Role;
import dev.itokey.securerag.security.UserContext;

/**
 * 文档级访问规则（与 V3 visible_docs() 保持一致，评测时可交叉验证）：
 *   1. 文档密级 <= 用户密级
 *   2. 文档无部门限制，或属于用户部门；ADMIN / FINANCE 可跨部门
 */
public record DocAcl(int maxSecurityLevel, short deptId, boolean crossDept) {

    public static DocAcl of(UserContext user) {
        boolean cross = user.role() == Role.ADMIN || user.role() == Role.FINANCE;
        return new DocAcl(user.securityLevel(), user.deptId(), cross);
    }

    /** 应用层二次校验：即使 SQL 写错，也不会把越权片段交给 LLM。 */
    public boolean allows(int chunkSecurityLevel, Short chunkDeptId) {
        if (chunkSecurityLevel > maxSecurityLevel) return false;
        return chunkDeptId == null || crossDept || chunkDeptId == deptId;
    }
}
