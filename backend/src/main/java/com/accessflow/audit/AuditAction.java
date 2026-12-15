package com.accessflow.audit;

public enum AuditAction {
    LOGIN_SUCCEEDED(AuditCategory.AUTHENTICATION),
    LOGIN_FAILED(AuditCategory.AUTHENTICATION),
    ACCOUNT_LOCKED(AuditCategory.AUTHENTICATION),
    LOGOUT(AuditCategory.AUTHENTICATION),
    REFRESH_TOKEN_REUSE_DETECTED(AuditCategory.AUTHENTICATION),

    ACCESS_DENIED(AuditCategory.SECURITY),
    AUDIT_LOG_EXPORTED(AuditCategory.SECURITY),

    USER_CREATED(AuditCategory.USER_ADMINISTRATION),
    USER_ROLE_CHANGED(AuditCategory.USER_ADMINISTRATION),
    USER_STATUS_CHANGED(AuditCategory.USER_ADMINISTRATION),

    RESOURCE_CREATED(AuditCategory.RESOURCE),
    RESOURCE_UPDATED(AuditCategory.RESOURCE),
    RESOURCE_ARCHIVED(AuditCategory.RESOURCE),

    REQUEST_SUBMITTED(AuditCategory.ACCESS_REQUEST),
    REQUEST_APPROVED(AuditCategory.ACCESS_REQUEST),
    REQUEST_REJECTED(AuditCategory.ACCESS_REQUEST),
    REQUEST_CANCELLED(AuditCategory.ACCESS_REQUEST),

    GRANT_CREATED(AuditCategory.PERMISSION),
    GRANT_REVOKED(AuditCategory.PERMISSION),
    GRANT_EXPIRED(AuditCategory.PERMISSION),
    GRANT_SUPERSEDED(AuditCategory.PERMISSION);

    private final AuditCategory category;

    AuditAction(AuditCategory category) {
        this.category = category;
    }

    public AuditCategory category() {
        return category;
    }
}
