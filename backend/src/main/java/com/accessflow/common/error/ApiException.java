package com.accessflow.common.error;

/**
 * A domain or application failure that maps to a specific HTTP status and error code.
 * The message is safe to show to API clients; it must never contain secrets or internals.
 */
public class ApiException extends RuntimeException {

    private final ErrorCode code;

    public ApiException(ErrorCode code, String message) {
        super(message);
        this.code = code;
    }

    public ErrorCode code() {
        return code;
    }

    public static ApiException notFound(String entity, Object id) {
        return new ApiException(ErrorCode.NOT_FOUND, entity + " " + id + " was not found");
    }

    public static ApiException forbidden(String message) {
        return new ApiException(ErrorCode.ACCESS_DENIED, message);
    }

    public static ApiException policy(String message) {
        return new ApiException(ErrorCode.POLICY_VIOLATION, message);
    }

    public static ApiException conflict(ErrorCode code, String message) {
        return new ApiException(code, message);
    }

    public static ApiException concurrentModification(String entity) {
        return new ApiException(ErrorCode.CONCURRENT_MODIFICATION,
                entity + " was modified by someone else. Reload and try again.");
    }
}
