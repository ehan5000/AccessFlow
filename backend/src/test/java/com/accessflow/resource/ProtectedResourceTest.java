package com.accessflow.resource;

import com.accessflow.common.error.ApiException;
import com.accessflow.common.error.ErrorCode;
import com.accessflow.security.Role;
import com.accessflow.user.User;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static com.accessflow.support.TestEntities.NOW;
import static com.accessflow.support.TestEntities.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProtectedResourceTest {

    private final User owner = user(Role.APPROVER);

    @ParameterizedTest
    @EnumSource(value = Sensitivity.class, names = {"HIGH", "CRITICAL"})
    void sensitiveResourcesMustBeTimeBound(Sensitivity sensitivity) {
        assertThatThrownBy(() -> new ProtectedResource("Vault", ResourceType.INTERNAL_SERVICE, "Secrets storage",
                sensitivity, owner, null, NOW))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).code()).isEqualTo(ErrorCode.POLICY_VIOLATION));
    }

    @ParameterizedTest
    @EnumSource(value = Sensitivity.class, names = {"LOW", "MEDIUM"})
    void lowerSensitivityMayGrantPermanentAccess(Sensitivity sensitivity) {
        ProtectedResource resource = new ProtectedResource("  Wiki  ", ResourceType.APPLICATION, " Team wiki ",
                sensitivity, owner, null, NOW);
        assertThat(resource.getName()).isEqualTo("Wiki");
        assertThat(resource.getDescription()).isEqualTo("Team wiki");
        assertThat(resource.getMaxGrantDays()).isNull();
    }

    @Test
    void updateCannotRemoveTheTimeLimitFromASensitiveResource() {
        ProtectedResource resource = new ProtectedResource("Ledger", ResourceType.APPLICATION, "Finance system",
                Sensitivity.CRITICAL, owner, 30, NOW);

        assertThatThrownBy(() -> resource.update("Ledger", ResourceType.APPLICATION, "Finance system",
                Sensitivity.CRITICAL, owner, null, NOW)).isInstanceOf(ApiException.class);
        assertThat(resource.getMaxGrantDays()).isEqualTo(30);
    }

    @Test
    void archivingIsRecordedAndReflectedInTheSnapshot() {
        ProtectedResource resource = new ProtectedResource("Wiki", ResourceType.APPLICATION, "Team wiki",
                Sensitivity.LOW, owner, null, NOW);
        resource.archive(NOW.plusSeconds(5));

        assertThat(resource.isArchived()).isTrue();
        assertThat(resource.snapshot()).containsEntry("archived", true).containsEntry("ownerEmail", owner.getEmail());
    }
}
