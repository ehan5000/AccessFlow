package com.accessflow.user;

import java.util.UUID;

/** Compact user reference embedded in other resources' responses. */
public record UserRef(UUID id, String fullName, String email, String department) {

    public static UserRef from(User user) {
        return user == null ? null : new UserRef(user.getId(), user.getFullName(), user.getEmail(), user.getDepartment());
    }
}
