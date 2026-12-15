package com.accessflow.grant;

import com.accessflow.resource.ResourceRef;
import com.accessflow.user.UserRef;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;

public final class GrantDtos {

    /** Grants expiring within this window are flagged in responses and on the dashboard. */
    public static final Duration EXPIRING_SOON = Duration.ofDays(7);

    private GrantDtos() {
    }

    public record RevokeRequest(@NotBlank @Size(min = 5, max = 500) String reason, Long version) {
    }

    public record GrantResponse(
            UUID id,
            UserRef user,
            ResourceRef resource,
            PermissionLevel permissionLevel,
            GrantStatus status,
            UUID sourceRequestId,
            UserRef grantedBy,
            Instant grantedAt,
            Instant expiresAt,
            boolean expiringSoon,
            Instant endedAt,
            UserRef endedBy,
            String endReason,
            Long version) {

        public static GrantResponse from(AccessGrant g, Instant now) {
            boolean expiringSoon = g.getStatus() == GrantStatus.ACTIVE && g.getExpiresAt() != null
                    && g.getExpiresAt().isBefore(now.plus(EXPIRING_SOON));
            return new GrantResponse(g.getId(), UserRef.from(g.getUser()), ResourceRef.from(g.getResource()),
                    g.getPermissionLevel(), g.getStatus(), g.getSourceRequestId(), UserRef.from(g.getGrantedBy()),
                    g.getGrantedAt(), g.getExpiresAt(), expiringSoon, g.getEndedAt(), UserRef.from(g.getEndedBy()),
                    g.getEndReason(), g.getVersion());
        }
    }

    public record GrantQuery(
            boolean mine,
            GrantStatus status,
            UUID resourceId,
            UUID userId,
            PermissionLevel permissionLevel,
            Integer expiringWithinDays,
            String search) {
    }
}
