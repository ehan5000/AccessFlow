package com.accessflow.request;

import com.accessflow.common.error.ErrorCode;
import com.accessflow.security.AuthenticatedUser;
import com.accessflow.security.Role;

import java.util.Optional;
import java.util.UUID;

/**
 * Who may decide an access request.
 *
 * <ol>
 *   <li>Nobody may review their own request, administrators included (segregation of duties).</li>
 *   <li>Administrators may review any other request.</li>
 *   <li>Approvers may review requests only for resources they own.</li>
 *   <li>Employees may not review requests.</li>
 * </ol>
 */
public final class ReviewPolicy {

    private ReviewPolicy() {
    }

    /** @return the reason the actor may not review, or empty if they may */
    public static Optional<ErrorCode> denialReason(AuthenticatedUser actor, UUID requesterId, UUID resourceOwnerId) {
        if (actor.id().equals(requesterId)) {
            return Optional.of(ErrorCode.SELF_APPROVAL_FORBIDDEN);
        }
        if (actor.role() == Role.ADMIN) {
            return Optional.empty();
        }
        if (actor.role() == Role.APPROVER && actor.id().equals(resourceOwnerId)) {
            return Optional.empty();
        }
        return Optional.of(ErrorCode.NOT_RESOURCE_APPROVER);
    }

    public static boolean canReview(AuthenticatedUser actor, UUID requesterId, UUID resourceOwnerId) {
        return denialReason(actor, requesterId, resourceOwnerId).isEmpty();
    }
}
