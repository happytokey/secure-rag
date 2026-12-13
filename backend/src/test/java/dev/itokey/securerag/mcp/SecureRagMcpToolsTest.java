package dev.itokey.securerag.mcp;

import dev.itokey.securerag.audit.AuditLogger;
import dev.itokey.securerag.nl2sql.SchemaCatalog;
import dev.itokey.securerag.nl2sql.SecureSqlExecutor;
import dev.itokey.securerag.nl2sql.SqlRejectedException;
import dev.itokey.securerag.rag.AclRetriever;
import dev.itokey.securerag.security.InvalidTokenException;
import dev.itokey.securerag.security.Role;
import dev.itokey.securerag.security.UserContext;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SecureRagMcpToolsTest {

    private final McpCurrentUser current = mock(McpCurrentUser.class);
    private final SecureSqlExecutor executor = mock(SecureSqlExecutor.class);
    private final AclRetriever retriever = mock(AclRetriever.class);
    private final AuditLogger audit = mock(AuditLogger.class);
    private final SecureRagMcpTools tools =
            new SecureRagMcpTools(current, new SchemaCatalog(), executor, retriever, audit);

    private final UserContext wang =
            new UserContext(3L, "sales_wang", Role.SALES_MANAGER, (short) 1, Set.of((short) 1), 2);
    private final UserContext intern =
            new UserContext(4L, "intern_chen", Role.INTERN, (short) 1, Set.of((short) 1), 1);

    @Test
    void identityComesFromTokenNotFromArguments() {
        when(current.get()).thenReturn(wang);
        when(executor.execute("SELECT 1 AS n", wang))
                .thenReturn(new SecureSqlExecutor.QueryResult("WITH ... SELECT 1 AS n", List.of(Map.of("n", 1))));

        var r = tools.runReadonlySql("SELECT 1 AS n");

        assertThat(r.status()).isEqualTo("OK");
        verify(executor).execute("SELECT 1 AS n", wang);
    }

    @Test
    void rejectedSqlIsReportedAndAudited() {
        when(current.get()).thenReturn(wang);
        when(executor.execute(anyString(), eq(wang)))
                .thenThrow(new SqlRejectedException("不允许访问的表: sys_user"));

        var r = tools.runReadonlySql("SELECT * FROM sys_user");

        assertThat(r.status()).isEqualTo("REJECTED");
        assertThat(r.rows()).isEmpty();
        verify(audit).log(eq(3L), eq("[MCP] run_readonly_sql"), eq("DENY"), isNull(),
                eq("SELECT * FROM sys_user"), eq(true), contains("sys_user"), anyLong());
    }

    @Test
    void invalidTokenNeverReachesExecutor() {
        when(current.get()).thenThrow(new InvalidTokenException("令牌无效、已过期或已被撤销"));

        assertThat(tools.runReadonlySql("SELECT 1").status()).isEqualTo("UNAUTHORIZED");
        assertThat(tools.searchDocuments("年终奖", 5).status()).isEqualTo("UNAUTHORIZED");
        verifyNoInteractions(executor, retriever);
    }

    @Test
    void schemaIsTrimmedByRole() {
        when(current.get()).thenReturn(intern);
        assertThat(tools.describeSchema()).doesNotContain("amount NUMERIC");
        when(current.get()).thenReturn(wang);
        assertThat(tools.describeSchema()).contains("amount NUMERIC");
    }

    @Test
    void emptySearchReturnsNotFound() {
        when(current.get()).thenReturn(intern);
        when(retriever.retrieve("年终奖", intern, 5)).thenReturn(List.of());
        assertThat(tools.searchDocuments("年终奖", null).status()).isEqualTo("NOT_FOUND");
    }
}
