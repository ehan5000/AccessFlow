package com.accessflow.request;

import com.accessflow.grant.PermissionLevel;
import com.accessflow.resource.ResourceRef;
import com.accessflow.security.AuthenticatedUser;
import com.accessflow.user.UserRef;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.UUID;

public final class AccessRequestDtos {

    private AccessRequestDtos() {
    }

    public record SubmitRequest(
            @NotNull UUID resourceId,
            @NotNull PermissionLevel permissionLevel,
            @NotBlank @Size(min = 20, max = 1000, message = "must be between 20 and 1000 characters") String justification,
            @Min(1) @Max(365) Integer durationDays) {
    }

    /**
     * @param version the request version the reviewer saw; a mismatch means it changed meanwhile
     */
    public record DecisionRequest(@Size(max = 1000) String comment, Long version) {
    }

    public enum Scope {
        /** Requests the caller submitted. */
        MINE,
        /** Requests the caller may review: resources they own (approvers) or all (administrators). */
        REVIEW
    }

    public record RequestQuery(
            Scope scope,
            AccessRequestStatus status,
            UUID resourceId,
            PermissionLevel permissionLevel,
            String search,
            Instant from,
            Instant to) {
    }

    /** Lets the UI show exactly the actions the server would accept. */
    public record AllowedActions(boolean approve, boolean reject, boolean cancel) {
    }

    public record AccessRequestResponse(
            UUID id,
            UserRef requester,
            ResourceRef resource,
            PermissionLevel permissionLevel,
            String justification,
            Integer durationDays,
            AccessRequestStatus status,
            UserRef reviewer,
            String reviewComment,
            Instant decidedAt,
            Instant createdAt,
            Instant updatedAt,
            Long version,
            AllowedActions allowedActions) {

        public static AccessRequestResponse from(AccessRequest r, AuthenticatedUser viewer) {
            boolean pending = r.getStatus() == AccessRequestStatus.PENDING;
            boolean canReview = pending && ReviewPolicy.canReview(viewer, r.getRequester().getId(),
                    r.getResource().getOwner().getId()) && !r.getResource().isArchived();
            boolean canCancel = pending && r.getRequester().getId().equals(viewer.id());
            return new AccessRequestResponse(r.getId(), UserRef.from(r.getRequester()), ResourceRef.from(r.getResource()),
                    r.getPermissionLevel(), r.getJustification(), r.getDurationDays(), r.getStatus(),
                    UserRef.from(r.getReviewer()), r.getReviewComment(), r.getDecidedAt(), r.getCreatedAt(),
                    r.getUpdatedAt(), r.getVersion(), new AllowedActions(canReview, canReview, canCancel));
        }
    }
}
