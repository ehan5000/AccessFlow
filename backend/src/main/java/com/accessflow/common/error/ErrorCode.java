package com.accessflow.common.error;

import org.springframework.http.HttpStatus;

/**
 * Stable, machine-readable error codes returned in the {@code code} property of every
 * RFC 9457 problem response. Clients branch on these, never on human-readable messages.
 */
public enum ErrorCode {
    VALIDATION_FAILED(HttpStatus.BAD_REQUEST, "Validation failed"),
    BAD_REQUEST(HttpStatus.BAD_REQUEST, "Bad request"),
    AUTHENTICATION_REQUIRED(HttpStatus.UNAUTHORIZED, "Authentication required"),
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "Invalid credentials"),
    ACCOUNT_LOCKED(HttpStatus.LOCKED, "Account locked"),
    INVALID_REFRESH_TOKEN(HttpStatus.UNAUTHORIZED, "Invalid refresh token"),
    ACCESS_DENIED(HttpStatus.FORBIDDEN, "Access denied"),
    SELF_APPROVAL_FORBIDDEN(HttpStatus.FORBIDDEN, "Self-approval is not permitted"),
    NOT_RESOURCE_APPROVER(HttpStatus.FORBIDDEN, "Not an approver for this resource"),
    NOT_FOUND(HttpStatus.NOT_FOUND, "Not found"),
    INVALID_STATE_TRANSITION(HttpStatus.CONFLICT, "Invalid state transition"),
    DUPLICATE_PENDING_REQUEST(HttpStatus.CONFLICT, "Duplicate pending request"),
    DUPLICATE_GRANT(HttpStatus.CONFLICT, "Access already granted"),
    CONCURRENT_MODIFICATION(HttpStatus.CONFLICT, "Concurrent modification"),
    EMAIL_TAKEN(HttpStatus.CONFLICT, "Email already registered"),
    RESOURCE_NAME_TAKEN(HttpStatus.CONFLICT, "Resource name already in use"),
    RESOURCE_ARCHIVED(HttpStatus.CONFLICT, "Resource is archived"),
    POLICY_VIOLATION(HttpStatus.UNPROCESSABLE_CONTENT, "Access policy violation"),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "Internal server error");

    private final HttpStatus status;
    private final String title;

    ErrorCode(HttpStatus status, String title) {
        this.status = status;
        this.title = title;
    }

    public HttpStatus status() {
        return status;
    }

    public String title() {
        return title;
    }
}
