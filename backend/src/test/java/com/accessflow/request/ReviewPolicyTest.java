package com.accessflow.request;

import com.accessflow.common.error.ErrorCode;
import com.accessflow.security.AuthenticatedUser;
import com.accessflow.security.Role;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ReviewPolicyTest {

    private final UUID requester = UUID.randomUUID();
    private final UUID owner = UUID.randomUUID();

    private static AuthenticatedUser actor(UUID id, Role role) {
        return new AuthenticatedUser(id, "x@test.local", "X", role);
    }

    @Test
    void resourceOwnerWithApproverRoleMayReview() {
        assertThat(ReviewPolicy.denialReason(actor(owner, Role.APPROVER), requester, owner)).isEmpty();
    }

    @Test
    void approverWhoDoesNotOwnTheResourceMayNot() {
        assertThat(ReviewPolicy.denialReason(actor(UUID.randomUUID(), Role.APPROVER), requester, owner))
                .contains(ErrorCode.NOT_RESOURCE_APPROVER);
    }

    @Test
    void administratorMayReviewAnyResource() {
        assertThat(ReviewPolicy.canReview(actor(UUID.randomUUID(), Role.ADMIN), requester, owner)).isTrue();
    }

    @Test
    void ownershipAloneIsNotEnoughWithoutApproverRole() {
        // e.g. an owner who was demoted to EMPLOYEE keeps the owner_id until reassigned
        assertThat(ReviewPolicy.denialReason(actor(owner, Role.EMPLOYEE), requester, owner))
                .contains(ErrorCode.NOT_RESOURCE_APPROVER);
    }

    @Test
    void nobodyMayReviewTheirOwnRequestNotEvenAnAdministrator() {
        assertThat(ReviewPolicy.denialReason(actor(requester, Role.ADMIN), requester, owner))
                .contains(ErrorCode.SELF_APPROVAL_FORBIDDEN);
        assertThat(ReviewPolicy.denialReason(actor(requester, Role.APPROVER), requester, requester))
                .contains(ErrorCode.SELF_APPROVAL_FORBIDDEN);
    }

    @Test
    void employeesMayNotReview() {
        assertThat(ReviewPolicy.canReview(actor(UUID.randomUUID(), Role.EMPLOYEE), requester, owner)).isFalse();
    }
}
