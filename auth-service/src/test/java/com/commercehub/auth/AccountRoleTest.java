package com.commercehub.auth;

import java.util.Set;

import com.commercehub.auth.entity.AccountRole;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;

class AccountRoleTest {

    @ParameterizedTest
    @EnumSource(AccountRole.class)
    void grantsOnlyTheDocumentedHumanScopes(AccountRole role) {
        Set<String> granted = switch (role) {
            case CUSTOMER -> Set.of("users.self", "cart.self", "orders.self");
            case SELLER -> Set.of("users.self", "cart.self", "orders.self", "seller.profile", "catalog.write");
            case STAFF -> Set.of("users.self", "cart.self", "orders.self", "users.admin", "catalog.categories.write", "inventory.adjust");
        };
        assertThat(role.permits(granted)).isTrue();
        for (String scope : Set.of("users.self", "cart.self", "orders.self", "seller.profile", "users.admin", "catalog.write",
                "catalog.categories.write", "inventory.adjust", "inventory.reserve")) {
            assertThat(role.permits(Set.of(scope))).as("%s requests %s", role, scope).isEqualTo(granted.contains(scope));
        }
        assertThat(role.permits(Set.of("users.self", "cart.self", "orders.self", "unknown.scope"))).isFalse();
    }
}
