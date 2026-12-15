package com.accessflow.security;

/**
 * Platform roles, ordered by privilege. The role hierarchy (ADMIN &gt; APPROVER &gt; EMPLOYEE) is
 * registered with Spring Security so a higher role inherits every lower role's permissions.
 */
public enum Role {
    /** Can browse resources, request access and manage their own requests and grants. */
    EMPLOYEE,
    /** Additionally reviews requests for the resources they own and can revoke those grants. */
    APPROVER,
    /** Full administration: resources, users, every request and grant, and the audit log. */
    ADMIN;

    public String authority() {
        return "ROLE_" + name();
    }

    public boolean atLeast(Role other) {
        return compareTo(other) >= 0;
    }
}
