package com.accessflow.request;

import com.accessflow.common.domain.BaseEntity;
import com.accessflow.common.error.ApiException;
import com.accessflow.common.error.ErrorCode;
import com.accessflow.grant.PermissionLevel;
import com.accessflow.resource.ProtectedResource;
import com.accessflow.user.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** An employee's request for a permission level on a resource, and its review decision. */
@Entity
@Table(name = "access_request")
public class AccessRequest extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "requester_id", nullable = false)
    private User requester;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "resource_id", nullable = false)
    private ProtectedResource resource;

    @Enumerated(EnumType.STRING)
    @Column(name = "permission_level", nullable = false, length = 10)
    private PermissionLevel permissionLevel;

    @Column(nullable = false, length = 1000)
    private String justification;

    @Column(name = "duration_days")
    private Integer durationDays;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AccessRequestStatus status;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reviewer_id")
    private User reviewer;

    @Column(name = "review_comment", length = 1000)
    private String reviewComment;

    @Column(name = "decided_at")
    private Instant decidedAt;

    protected AccessRequest() {
    }

    public AccessRequest(User requester, ProtectedResource resource, PermissionLevel permissionLevel,
                         String justification, Integer durationDays, Instant now) {
        super(now);
        this.requester = requester;
        this.resource = resource;
        this.permissionLevel = permissionLevel;
        this.justification = justification.trim();
        this.durationDays = durationDays;
        this.status = AccessRequestStatus.PENDING;
    }

    public void approve(User reviewer, String comment, Instant now) {
        requireNotSelfReview(reviewer);
        transitionTo(AccessRequestStatus.APPROVED);
        decide(reviewer, comment, now);
    }

    public void reject(User reviewer, String comment, Instant now) {
        requireNotSelfReview(reviewer);
        transitionTo(AccessRequestStatus.REJECTED);
        decide(reviewer, comment, now);
    }

    public void cancel(String reason, Instant now) {
        transitionTo(AccessRequestStatus.CANCELLED);
        this.reviewComment = reason;
        this.decidedAt = now;
        touch(now);
    }

    private void decide(User reviewer, String comment, Instant now) {
        this.reviewer = reviewer;
        this.reviewComment = comment == null || comment.isBlank() ? null : comment.trim();
        this.decidedAt = now;
        touch(now);
    }

    private void transitionTo(AccessRequestStatus target) {
        if (!status.canTransitionTo(target)) {
            throw new ApiException(ErrorCode.INVALID_STATE_TRANSITION,
                    "This request is already " + status + " and cannot be " + target + ".");
        }
        this.status = target;
    }

    /** Segregation of duties, also enforced by ReviewPolicy and a database CHECK constraint. */
    private void requireNotSelfReview(User reviewer) {
        if (reviewer.getId().equals(requester.getId())) {
            throw new ApiException(ErrorCode.SELF_APPROVAL_FORBIDDEN, "You cannot review your own access request.");
        }
    }

    public Map<String, Object> snapshot() {
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("status", status.name());
        state.put("permissionLevel", permissionLevel.name());
        state.put("durationDays", durationDays);
        state.put("requester", requester.getEmail());
        state.put("resource", resource.getName());
        if (reviewer != null) {
            state.put("reviewer", reviewer.getEmail());
        }
        if (reviewComment != null) {
            state.put("reviewComment", reviewComment);
        }
        return state;
    }

    public User getRequester() {
        return requester;
    }

    public ProtectedResource getResource() {
        return resource;
    }

    public PermissionLevel getPermissionLevel() {
        return permissionLevel;
    }

    public String getJustification() {
        return justification;
    }

    public Integer getDurationDays() {
        return durationDays;
    }

    public AccessRequestStatus getStatus() {
        return status;
    }

    public User getReviewer() {
        return reviewer;
    }

    public String getReviewComment() {
        return reviewComment;
    }

    public Instant getDecidedAt() {
        return decidedAt;
    }
}
