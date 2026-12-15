package com.accessflow.support;

import com.accessflow.grant.AccessGrant;
import com.accessflow.grant.PermissionLevel;
import com.accessflow.request.AccessRequest;
import com.accessflow.resource.ProtectedResource;
import com.accessflow.resource.ResourceType;
import com.accessflow.resource.Sensitivity;
import com.accessflow.security.AuthenticatedUser;
import com.accessflow.security.Role;
import com.accessflow.user.User;

import java.time.Instant;
import java.util.UUID;

/** Builders for domain objects in unit tests (no database). */
public final class TestEntities {

    public static final Instant NOW = Instant.parse("2026-06-01T12:00:00Z");

    private TestEntities() {
    }

    public static User user(Role role) {
        String handle = role.name().toLowerCase() + "-" + UUID.randomUUID().toString().substring(0, 8);
        return new User(handle + "@test.local", "Test " + handle, "{noop}x", role, "Engineering", "Engineer", NOW);
    }

    public static AuthenticatedUser principal(User user) {
        return new AuthenticatedUser(user.getId(), user.getEmail(), user.getFullName(), user.getRole());
    }

    public static ProtectedResource resource(User owner, Sensitivity sensitivity, Integer maxGrantDays) {
        return new ProtectedResource("Resource " + UUID.randomUUID().toString().substring(0, 8), ResourceType.DATABASE,
                "A protected test resource", sensitivity, owner, maxGrantDays, NOW);
    }

    public static AccessRequest pendingRequest(User requester, ProtectedResource resource, PermissionLevel level) {
        return new AccessRequest(requester, resource, level, "Needed for incident INC-1234 investigation work.", null, NOW);
    }

    public static AccessGrant activeGrant(User user, ProtectedResource resource, PermissionLevel level, Instant expiresAt) {
        return new AccessGrant(user, resource, level, UUID.randomUUID(), resource.getOwner(), NOW.minusSeconds(3600), expiresAt);
    }
}
