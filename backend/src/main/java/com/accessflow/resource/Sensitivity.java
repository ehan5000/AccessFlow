package com.accessflow.resource;

/**
 * Data-classification tier of a resource. HIGH and CRITICAL resources must define a maximum
 * grant duration, so access to them is always time-bound (enforced by a DB check constraint too).
 */
public enum Sensitivity {
    LOW,
    MEDIUM,
    HIGH,
    CRITICAL;

    public boolean requiresTimeBoundAccess() {
        return this == HIGH || this == CRITICAL;
    }
}
