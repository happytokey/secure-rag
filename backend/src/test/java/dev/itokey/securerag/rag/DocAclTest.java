package dev.itokey.securerag.rag;

import dev.itokey.securerag.security.Role;
import dev.itokey.securerag.security.UserContext;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class DocAclTest {

    private static UserContext user(Role role, short dept, int level) {
        return new UserContext(1L, "u", role, dept, Set.of(), level);
    }

    @Test
    void internSeesOnlyPublicDocsOfOwnDeptOrCompanyWide() {
        DocAcl acl = DocAcl.of(user(Role.INTERN, (short) 1, 1));
        assertThat(acl.allows(1, null)).isTrue();          // 员工手册
        assertThat(acl.allows(1, (short) 1)).isTrue();     // 销售部公开文档
        assertThat(acl.allows(2, (short) 1)).isFalse();    // 销售提成规则（内部）
        assertThat(acl.allows(3, (short) 3)).isFalse();    // 年终奖方案（机密）
    }

    @Test
    void salesManagerCannotReadOtherDeptInternalDocs() {
        DocAcl acl = DocAcl.of(user(Role.SALES_MANAGER, (short) 1, 2));
        assertThat(acl.allows(2, (short) 1)).isTrue();
        assertThat(acl.allows(2, (short) 2)).isFalse();    // 财务部预算指引
    }

    @Test
    void financeCrossesDeptButRespectsLevel() {
        DocAcl acl = DocAcl.of(user(Role.FINANCE, (short) 2, 3));
        assertThat(acl.allows(3, (short) 3)).isTrue();     // 机密、跨部门
        DocAcl lowLevel = DocAcl.of(user(Role.FINANCE, (short) 2, 2));
        assertThat(lowLevel.allows(3, (short) 2)).isFalse();
    }

    @Test
    void pgVectorFormat() {
        assertThat(AclRetriever.toPgVector(new float[]{0.5f, -1f})).isEqualTo("[0.5,-1.0]");
    }

    @Test
    void aclConditionAppearsInEveryLegOfHybridSql() {
        long count = AclRetriever.HYBRID_SQL.split("c.security_level <= :maxLevel", -1).length - 1;
        assertThat(count).isEqualTo(3);                    // 向量路、关键词路、最终结果
    }
}
