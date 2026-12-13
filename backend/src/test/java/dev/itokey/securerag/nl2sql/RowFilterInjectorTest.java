package dev.itokey.securerag.nl2sql;

import dev.itokey.securerag.security.Role;
import dev.itokey.securerag.security.UserContext;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class RowFilterInjectorTest {

    private final RowFilterInjector injector = new RowFilterInjector();
    private static final String SQL = "SELECT name, phone FROM crm_customer";

    private static UserContext user(Role role, Set<Short> regions) {
        return new UserContext(1L, "u", role, (short) 1, regions, 2);
    }

    @Test
    void salesManagerGetsRegionFilterAndMaskedPhone() {
        var u = user(Role.SALES_MANAGER, Set.of((short) 3, (short) 1));
        String out = injector.rewrite(SQL, u, DataPolicy.forRole(u.role()));
        assertThat(out).contains("region_id = ANY ('{1,3}'::smallint[])")
                       .contains("'****'")
                       .contains("FROM public.crm_customer")
                       .endsWith("LIMIT " + RowFilterInjector.MAX_ROWS);
    }

    @Test
    void financeIsUnrestrictedAndUnmasked() {
        var u = user(Role.FINANCE, Set.of());
        String out = injector.rewrite(SQL, u, DataPolicy.forRole(u.role()));
        assertThat(out).contains("WHERE TRUE").doesNotContain("'****'");
    }

    @Test
    void restrictedRoleWithoutRegionSeesNothing() {
        var u = user(Role.SALES_MANAGER, Set.of());
        assertThat(injector.rewrite(SQL, u, DataPolicy.forRole(u.role()))).contains("WHERE FALSE");
    }

    @Test
    void internAmountIsNulledInCte() {
        var u = user(Role.INTERN, Set.of((short) 1));
        assertThat(injector.rewrite("SELECT order_no FROM sales_order", u, DataPolicy.forRole(u.role())))
                .contains("NULL::numeric(12,2) AS amount");
    }
}
