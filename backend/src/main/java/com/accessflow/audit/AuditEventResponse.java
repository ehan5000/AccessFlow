package com.accessflow.audit;

import java.time.Instant;
import java.util.UUID;

public record AuditEventResponse(
        Long id,
        Instant occurredAt,
        UUID actorId,
        String actorEmail,
        AuditAction action,
        AuditCategory category,
        AuditOutcome outcome,
        String entityType,
        String entityId,
        UUID resourceId,
        String summary,
        String beforeState,
        String afterState,
        String ipAddress,
        String requestId) {

    public static AuditEventResponse from(AuditEvent e) {
        return new AuditEventResponse(e.getId(), e.getOccurredAt(), e.getActorId(), e.getActorEmail(), e.getAction(),
                e.getAction().category(), e.getOutcome(), e.getEntityType(), e.getEntityId(), e.getResourceId(),
                e.getSummary(), e.getBeforeState(), e.getAfterState(), e.getIpAddress(), e.getRequestId());
    }
}
