package com.accessflow.common.domain;

import com.accessflow.common.error.ApiException;

import java.util.Objects;

/**
 * Compares the version a client last saw with the current one. Combined with JPA's
 * {@code @Version} check at flush time this gives end-to-end optimistic concurrency: an approver
 * cannot act on a request that changed after they loaded it ("lost update" protection).
 */
public final class Versions {

    private Versions() {
    }

    public static void requireMatch(BaseEntity entity, Long expectedVersion, String entityName) {
        if (expectedVersion != null && !Objects.equals(entity.getVersion(), expectedVersion)) {
            throw ApiException.concurrentModification(entityName);
        }
    }
}
