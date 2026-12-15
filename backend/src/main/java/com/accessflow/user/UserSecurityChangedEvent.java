package com.accessflow.user;

import java.util.UUID;

/**
 * Published when a user's role or enabled status changes. The auth module reacts by revoking
 * the user's refresh tokens. Using an event keeps the user module independent of auth.
 */
public record UserSecurityChangedEvent(UUID userId, String reason) {
}
