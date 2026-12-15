package com.accessflow.grant;

import com.accessflow.common.error.ApiException;
import com.accessflow.resource.ProtectedResource;
import com.accessflow.resource.Sensitivity;
import com.accessflow.security.Role;
import com.accessflow.user.User;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static com.accessflow.support.TestEntities.NOW;
import static com.accessflow.support.TestEntities.activeGrant;
import static com.accessflow.support.TestEntities.resource;
import static com.accessflow.support.TestEntities.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccessGrantTest {

    private final User owner = user(Role.APPROVER);
    private final ProtectedResource resource = resource(owner, Sensitivity.MEDIUM, null);

    @ParameterizedTest(name = "{0} covers {1}: {2}")
    @CsvSource({
            "ADMIN, READ, true", "ADMIN, WRITE, true", "ADMIN, ADMIN, true",
            "WRITE, READ, true", "WRITE, WRITE, true", "WRITE, ADMIN, false",
            "READ, READ, true", "READ, WRITE, false", "READ, ADMIN, false"})
    void permissionLevelsAreOrdered(PermissionLevel held, PermissionLevel requested, boolean covers) {
        assertThat(held.covers(requested)).isEqualTo(covers);
    }

    @Test
    void grantWithoutExpiryStaysEffective() {
        assertThat(activeGrant(user(Role.EMPLOYEE), resource, PermissionLevel.READ, null).isEffective(NOW.plusSeconds(10_000_000)))
                .isTrue();
    }

    @Test
    void grantStopsBeingEffectiveAtItsExpiryInstant() {
        AccessGrant grant = activeGrant(user(Role.EMPLOYEE), resource, PermissionLevel.READ, NOW);

        assertThat(grant.isEffective(NOW.minusMillis(1))).isTrue();
        assertThat(grant.isEffective(NOW)).isFalse();
    }

    @Test
    void endedGrantIsNotEffectiveAndCannotEndTwice() {
        AccessGrant grant = activeGrant(user(Role.EMPLOYEE), resource, PermissionLevel.READ, null);
        grant.end(GrantStatus.REVOKED, owner, "Access review", NOW);

        assertThat(grant.isEffective(NOW)).isFalse();
        assertThat(grant.getEndedAt()).isEqualTo(NOW);
        assertThatThrownBy(() -> grant.end(GrantStatus.EXPIRED, null, "Time limit reached", NOW))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("REVOKED");
    }

    @Test
    void activeIsNotAValidTargetState() {
        assertThat(GrantStatus.ACTIVE.canTransitionTo(GrantStatus.ACTIVE)).isFalse();
        assertThat(GrantStatus.REVOKED.canTransitionTo(GrantStatus.ACTIVE)).isFalse();
        assertThat(GrantStatus.ACTIVE.canTransitionTo(GrantStatus.SUPERSEDED)).isTrue();
    }
}
