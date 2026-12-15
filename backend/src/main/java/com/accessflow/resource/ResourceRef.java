package com.accessflow.resource;

import com.accessflow.user.UserRef;

import java.util.UUID;

/** Compact resource reference embedded in grant and request responses. */
public record ResourceRef(UUID id, String name, ResourceType type, Sensitivity sensitivity, Integer maxGrantDays,
                          UserRef owner) {

    public static ResourceRef from(ProtectedResource resource) {
        return new ResourceRef(resource.getId(), resource.getName(), resource.getType(), resource.getSensitivity(),
                resource.getMaxGrantDays(), UserRef.from(resource.getOwner()));
    }
}
