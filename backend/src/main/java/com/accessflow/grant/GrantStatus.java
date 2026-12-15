package com.accessflow.grant;

/**
 * Lifecycle of a grant. ACTIVE is the only non-terminal state; a grant ends exactly once.
 * <pre>
 *            ┌──▶ REVOKED     (an approver or administrator removed it)
 *   ACTIVE ──┼──▶ EXPIRED     (its time limit passed)
 *            └──▶ SUPERSEDED  (replaced by a higher permission level)
 * </pre>
 */
public enum GrantStatus {
    ACTIVE,
    REVOKED,
    EXPIRED,
    SUPERSEDED;

    public boolean canTransitionTo(GrantStatus target) {
        return this == ACTIVE && target != ACTIVE;
    }
}
