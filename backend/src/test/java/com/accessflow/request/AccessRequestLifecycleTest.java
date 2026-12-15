package com.accessflow.request;

import com.accessflow.common.error.ApiException;
import com.accessflow.common.error.ErrorCode;
import com.accessflow.grant.PermissionLevel;
import com.accessflow.resource.ProtectedResource;
import com.accessflow.resource.Sensitivity;
import com.accessflow.security.Role;
import com.accessflow.user.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static com.accessflow.support.TestEntities.NOW;
import static com.accessflow.support.TestEntities.pendingRequest;
import static com.accessflow.support.TestEntities.resource;
import static com.accessflow.support.TestEntities.user;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccessRequestLifecycleTest {

    private User requester;
    private User owner;
    private AccessRequest request;

    @BeforeEach
    void setUp() {
        requester = user(Role.EMPLOYEE);
        owner = user(Role.APPROVER);
        ProtectedResource resource = resource(owner, Sensitivity.MEDIUM, null);
        request = pendingRequest(requester, resource, PermissionLevel.READ);
    }

    @Test
    void pendingCanMoveToEveryDecisionState() {
        assertThat(AccessRequestStatus.PENDING.allowedTransitions())
                .containsExactlyInAnyOrder(AccessRequestStatus.APPROVED, AccessRequestStatus.REJECTED, AccessRequestStatus.CANCELLED);
        assertThat(AccessRequestStatus.PENDING.isTerminal()).isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = AccessRequestStatus.class, names = {"APPROVED", "REJECTED", "CANCELLED"})
    void decidedStatesAreTerminal(AccessRequestStatus status) {
        assertThat(status.isTerminal()).isTrue();
        for (AccessRequestStatus target : AccessRequestStatus.values()) {
            assertThat(status.canTransitionTo(target)).as("%s -> %s", status, target).isFalse();
        }
    }

    @Test
    void approveRecordsReviewerCommentAndTime() {
        request.approve(owner, "  Approved for the incident window.  ", NOW.plusSeconds(60));

        assertThat(request.getStatus()).isEqualTo(AccessRequestStatus.APPROVED);
        assertThat(request.getReviewer()).isEqualTo(owner);
        assertThat(request.getReviewComment()).isEqualTo("Approved for the incident window.");
        assertThat(request.getDecidedAt()).isEqualTo(NOW.plusSeconds(60));
        assertThat(request.getUpdatedAt()).isEqualTo(NOW.plusSeconds(60));
    }

    @Test
    void blankCommentIsStoredAsNull() {
        request.approve(owner, "   ", NOW);
        assertThat(request.getReviewComment()).isNull();
    }

    @Test
    void requesterCannotReviewOwnRequest() {
        assertThatThrownBy(() -> request.approve(requester, null, NOW))
                .isInstanceOf(ApiException.class)
                .extracting(e -> ((ApiException) e).code()).isEqualTo(ErrorCode.SELF_APPROVAL_FORBIDDEN);
        assertThatThrownBy(() -> request.reject(requester, "no", NOW))
                .extracting(e -> ((ApiException) e).code()).isEqualTo(ErrorCode.SELF_APPROVAL_FORBIDDEN);
        assertThat(request.getStatus()).isEqualTo(AccessRequestStatus.PENDING);
    }

    @Test
    void approvedRequestCannotBeRejectedOrCancelled() {
        request.approve(owner, null, NOW);

        assertThatThrownBy(() -> request.reject(owner, "changed my mind", NOW))
                .extracting(e -> ((ApiException) e).code()).isEqualTo(ErrorCode.INVALID_STATE_TRANSITION);
        assertThatThrownBy(() -> request.cancel("too late", NOW))
                .extracting(e -> ((ApiException) e).code()).isEqualTo(ErrorCode.INVALID_STATE_TRANSITION);
        assertThat(request.getStatus()).isEqualTo(AccessRequestStatus.APPROVED);
    }

    @Test
    void rejectedRequestCannotBeApprovedLater() {
        request.reject(owner, "Missing ticket reference", NOW);

        assertThatThrownBy(() -> request.approve(owner, null, NOW))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("REJECTED");
    }

    @Test
    void cancelKeepsReviewerEmptyButRecordsDecisionTime() {
        request.cancel("Cancelled by requester", NOW);

        assertThat(request.getStatus()).isEqualTo(AccessRequestStatus.CANCELLED);
        assertThat(request.getReviewer()).isNull();
        assertThat(request.getDecidedAt()).isEqualTo(NOW);
    }

    @Test
    void snapshotCapturesAuditRelevantFieldsOnly() {
        request.approve(owner, "ok", NOW);

        assertThat(request.snapshot())
                .containsEntry("status", "APPROVED")
                .containsEntry("permissionLevel", "READ")
                .containsEntry("requester", requester.getEmail())
                .containsEntry("reviewer", owner.getEmail())
                .doesNotContainKey("justification");
    }
}
