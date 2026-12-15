package com.accessflow.user;

import com.accessflow.security.Role;

import java.time.Instant;
import java.util.UUID;

/** Public view of a user. Never includes the password hash or lockout internals. */
public record UserResponse(
        UUID id,
        String email,
        String fullName,
        Role role,
        String department,
        String jobTitle,
        boolean enabled,
        boolean locked,
        Instant lastLoginAt,
        Instant createdAt,
        Long version) {

    public static UserResponse from(User user, Instant now) {
        return new UserResponse(user.getId(), user.getEmail(), user.getFullName(), user.getRole(), user.getDepartment(),
                user.getJobTitle(), user.isEnabled(), user.isLocked(now), user.getLastLoginAt(), user.getCreatedAt(),
                user.getVersion());
    }
}
