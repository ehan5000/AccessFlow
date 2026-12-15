package com.accessflow.audit;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Describes an event to be recorded. Built fluently by callers; the {@link AuditService} adds
 * the timestamp, client IP and request correlation id.
 */
public final class AuditEntry {

    private final AuditAction action;
    private AuditOutcome outcome = AuditOutcome.SUCCESS;
    private UUID actorId;
    private String actorEmail;
    private String entityType;
    private String entityId;
    private UUID resourceId;
    private String summary;
    private Map<String, Object> before;
    private Map<String, Object> after;
    private Instant occurredAt;

    private AuditEntry(AuditAction action) {
        this.action = Objects.requireNonNull(action);
    }

    public static AuditEntry of(AuditAction action) {
        return new AuditEntry(action);
    }

    public AuditEntry actor(UUID id, String email) {
        this.actorId = id;
        this.actorEmail = email;
        return this;
    }

    public AuditEntry systemActor() {
        this.actorId = null;
        this.actorEmail = "system";
        return this;
    }

    public AuditEntry entity(String type, Object id) {
        this.entityType = type;
        this.entityId = id == null ? null : id.toString();
        return this;
    }

    public AuditEntry resource(UUID resourceId) {
        this.resourceId = resourceId;
        return this;
    }

    public AuditEntry summary(String summary) {
        this.summary = summary;
        return this;
    }

    public AuditEntry before(Map<String, Object> before) {
        this.before = before;
        return this;
    }

    public AuditEntry after(Map<String, Object> after) {
        this.after = after;
        return this;
    }

    public AuditEntry failure() {
        this.outcome = AuditOutcome.FAILURE;
        return this;
    }

    /** Overrides the event time; used only when importing historical demo data. */
    public AuditEntry occurredAt(Instant occurredAt) {
        this.occurredAt = occurredAt;
        return this;
    }

    public AuditAction action() {
        return action;
    }

    public AuditOutcome outcome() {
        return outcome;
    }

    public UUID actorId() {
        return actorId;
    }

    public String actorEmail() {
        return actorEmail;
    }

    public String entityType() {
        return entityType;
    }

    public String entityId() {
        return entityId;
    }

    public UUID resourceId() {
        return resourceId;
    }

    public String summary() {
        return summary;
    }

    public Map<String, Object> before() {
        return before;
    }

    public Map<String, Object> after() {
        return after;
    }

    public Instant occurredAt() {
        return occurredAt;
    }
}
