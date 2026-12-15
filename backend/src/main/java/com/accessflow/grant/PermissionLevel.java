package com.accessflow.grant;

/** Access levels, ordered: a higher level includes every capability of the lower ones. */
public enum PermissionLevel {
    READ,
    WRITE,
    ADMIN;

    public boolean covers(PermissionLevel other) {
        return compareTo(other) >= 0;
    }
}
