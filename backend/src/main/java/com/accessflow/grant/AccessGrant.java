package com.accessflow.grant;

import com.accessflow.common.domain.BaseEntity;
import com.accessflow.common.error.ApiException;
import com.accessflow.common.error.ErrorCode;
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
import java.util.UUID;

@Entity
@Table(name = "access_grant")
public class AccessGrant extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "resource_id", nullable = false)
    private ProtectedResource resource;

    @Enumerated(EnumType.STRING)
    @Column(name = "permission_level", nullable = false, length = 10)
    private PermissionLevel permissionLevel;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private GrantStatus status;

    /** Plain id rather than an association: keeps the grant module independent of the request module. */
    @Column(name = "source_request_id")
    private UUID sourceRequestId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "granted_by_id", nullable = false)
    private User grantedBy;

    @Column(name = "granted_at", nullable = false)
    private Instant grantedAt;

    @Column(name = "expires_at")
    private Instant expiresAt;

    @Column(name = "ended_at")
    private Instant endedAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "ended_by_id")
    private User endedBy;

    @Column(name = "end_reason", length = 500)
    private String endReason;

    protected AccessGrant() {
    }

    public AccessGrant(User user, ProtectedResource resource, PermissionLevel level, UUID sourceRequestId,
                       User grantedBy, Instant grantedAt, Instant expiresAt) {
        super(grantedAt);
        this.user = user;
        this.resource = resource;
        this.permissionLevel = level;
        this.status = GrantStatus.ACTIVE;
        this.sourceRequestId = sourceRequestId;
        this.grantedBy = grantedBy;
        this.grantedAt = grantedAt;
        this.expiresAt = expiresAt;
    }

    /** ACTIVE and not past its expiry, even if the expiration job has not run yet. */
    public boolean isEffective(Instant now) {
        return status == GrantStatus.ACTIVE && (expiresAt == null || expiresAt.isAfter(now));
    }

    public void end(GrantStatus target, User actor, String reason, Instant now) {
        if (!status.canTransitionTo(target)) {
            throw new ApiException(ErrorCode.INVALID_STATE_TRANSITION,
                    "Grant is " + status + " and cannot become " + target + ".");
        }
        this.status = target;
        this.endedAt = now;
        this.endedBy = actor;
        this.endReason = reason;
        touch(now);
    }

    public Map<String, Object> snapshot() {
        Map<String, Object> state = new LinkedHashMap<>();
        state.put("status", status.name());
        state.put("permissionLevel", permissionLevel.name());
        state.put("userEmail", user.getEmail());
        state.put("resource", resource.getName());
        state.put("expiresAt", expiresAt == null ? null : expiresAt.toString());
        if (endedAt != null) {
            state.put("endedAt", endedAt.toString());
            state.put("endReason", endReason);
        }
        return state;
    }

    public User getUser() {
        return user;
    }

    public ProtectedResource getResource() {
        return resource;
    }

    public PermissionLevel getPermissionLevel() {
        return permissionLevel;
    }

    public GrantStatus getStatus() {
        return status;
    }

    public UUID getSourceRequestId() {
        return sourceRequestId;
    }

    public User getGrantedBy() {
        return grantedBy;
    }

    public Instant getGrantedAt() {
        return grantedAt;
    }

    public Instant getExpiresAt() {
        return expiresAt;
    }

    public Instant getEndedAt() {
        return endedAt;
    }

    public User getEndedBy() {
        return endedBy;
    }

    public String getEndReason() {
        return endReason;
    }
}
