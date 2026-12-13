package dev.itokey.securerag.nl2sql;

import dev.itokey.securerag.security.Role;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SqlGuardTest {

    private final SqlGuard guard = new SqlGuard();
    private final DataPolicy manager = DataPolicy.forRole(Role.SALES_MANAGER);
    private final DataPolicy intern  = DataPolicy.forRole(Role.INTERN);

    @Test
    void acceptsNormalAnalyticsQuery() {
        String sql = """
            SELECT c.name, SUM(o.amount) AS total
            FROM sales_order o JOIN crm_customer c ON c.id = o.customer_id
            WHERE o.order_date >= DATE '2026-07-01' AND o.status <> 'REFUNDED'
            GROUP BY c.name ORDER BY total DESC LIMIT 3;""";
        assertThat(guard.check(sql, manager)).doesNotEndWith(";");
    }

    @Test
    void acceptsCteAndStringLiteralContainingKeywords() {
        String sql = "WITH t AS (SELECT name FROM crm_customer WHERE industry = 'drop into; --') SELECT * FROM t";
        assertThat(guard.check(sql, manager)).isNotBlank();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "DELETE FROM sales_order",
        "UPDATE sales_order SET amount = 0",
        "SELECT 1; DROP TABLE sales_order",
        "SELECT * FROM sys_user",                                  // 非白名单表
        "SELECT * FROM public.sales_order",                        // 带 schema 绕过 CTE
        "SELECT * FROM \"public\".\"sales_order\"",
        "SELECT * FROM information_schema.tables",
        "SELECT pg_sleep(10)",
        "SELECT * FROM sales_order -- comment",
        "SELECT * FROM sales_order /* x */",
        "SELECT * INTO tmp_x FROM sales_order",
        "SELECT * FROM sales_order FOR UPDATE",
        "SELECT set_config('securerag.unrestricted','on',false)",
        "SELECT $$x$$",
        "SELECT name FROM crm_customer WHERE name = 'abc"         // 引号未闭合
    })
    void rejectsDangerousSql(String sql) {
        assertThatThrownBy(() -> guard.check(sql, manager)).isInstanceOf(SqlRejectedException.class);
    }

    @Test
    void internCannotReferenceAmountEvenWithAlias() {
        assertThatThrownBy(() -> guard.check("SELECT SUM(amount) AS x FROM sales_order", intern))
                .isInstanceOf(SqlRejectedException.class)
                .hasMessageContaining("amount");
    }
}
