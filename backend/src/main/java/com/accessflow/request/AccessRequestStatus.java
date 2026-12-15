package com.accessflow.request;

import java.util.EnumSet;
import java.util.Set;

/**
 * Request lifecycle. Every transition goes through {@link #canTransitionTo}; terminal states
 * have no outgoing transitions, so a decided request can never be re-decided.
 * <pre>
 *             ┌──▶ APPROVED   (grant created)
 *   PENDING ──┼──▶ REJECTED   (reviewer comment required)
 *             └──▶ CANCELLED  (by the requester, or because the resource was archived)
 * </pre>
 */
public enum AccessRequestStatus {
    PENDING,
    APPROVED,
    REJECTED,
    CANCELLED;

    public Set<AccessRequestStatus> allowedTransitions() {
        return switch (this) {
            case PENDING -> EnumSet.of(APPROVED, REJECTED, CANCELLED);
            case APPROVED, REJECTED, CANCELLED -> EnumSet.noneOf(AccessRequestStatus.class);
        };
    }

    public boolean canTransitionTo(AccessRequestStatus target) {
        return allowedTransitions().contains(target);
    }

    public boolean isTerminal() {
        return allowedTransitions().isEmpty();
    }
}
