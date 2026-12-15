package com.accessflow.audit;

import java.util.Arrays;
import java.util.List;

public enum AuditCategory {
    AUTHENTICATION,
    SECURITY,
    USER_ADMINISTRATION,
    RESOURCE,
    ACCESS_REQUEST,
    PERMISSION;

    public List<AuditAction> actions() {
        return Arrays.stream(AuditAction.values()).filter(a -> a.category() == this).toList();
    }
}
