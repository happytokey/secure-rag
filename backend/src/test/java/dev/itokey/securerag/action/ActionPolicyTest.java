package dev.itokey.securerag.action;

import dev.itokey.securerag.security.Role;
import dev.itokey.securerag.security.UserContext;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class ActionPolicyTest {

    private static UserContext user(Role role, Set<Short> regions) {
        return new UserContext(1L, "u", role, (short) 1, regions, 2);
    }

    @Test
    void onlyAdminAndSalesManagerCanWrite() {
        assertThat(ActionPolicy.canWrite(Role.ADMIN)).isTrue();
        assertThat(ActionPolicy.canWrite(Role.SALES_MANAGER)).isTrue();
        assertThat(ActionPolicy.canWrite(Role.FINANCE)).isFalse();
        assertThat(ActionPolicy.canWrite(Role.INTERN)).isFalse();
    }

    @Test
    void salesManagerLimitedToOwnRegion() {
        UserContext wang = user(Role.SALES_MANAGER, Set.of((short) 1));
        assertThat(ActionPolicy.canTouchRegion(wang, (short) 1)).isTrue();
        assertThat(ActionPolicy.canTouchRegion(wang, (short) 2)).isFalse();
    }

    @Test
    void financeCannotTouchEvenThoughItReadsEverything() {
        assertThat(ActionPolicy.canTouchRegion(user(Role.FINANCE, Set.of()), (short) 1)).isFalse();
    }

    @Test
    void adminTouchesAnyRegion() {
        assertThat(ActionPolicy.canTouchRegion(user(Role.ADMIN, Set.of()), (short) 4)).isTrue();
    }

    @Test
    void helpers() {
        assertThat(CustomerActionService.regionArray(user(Role.SALES_MANAGER, Set.of((short) 3, (short) 1))))
                .isEqualTo("{1,3}");
        assertThat(CustomerActionService.jsonField("{\"from\":\"FOLLOWING\",\"to\":\"SIGNED\"}", "to"))
                .isEqualTo("SIGNED");
    }
}
