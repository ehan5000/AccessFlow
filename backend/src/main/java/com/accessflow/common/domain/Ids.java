package com.accessflow.common.domain;

import java.security.SecureRandom;
import java.util.UUID;

/**
 * Generates time-ordered UUIDv7 identifiers (RFC 9562).
 *
 * <p>Random UUIDv4 keys scatter inserts across the whole B-tree index; v7 keys start with a
 * millisecond timestamp so new rows land at the right-hand edge of the index, which keeps
 * primary-key indexes compact while remaining globally unique and non-guessable.
 */
public final class Ids {

    private static final SecureRandom RANDOM = new SecureRandom();

    private Ids() {
    }

    public static UUID newId() {
        long timestamp = System.currentTimeMillis() & 0xFFFF_FFFF_FFFFL;
        long randA = RANDOM.nextInt() & 0x0FFFL;
        long randB = RANDOM.nextLong() & 0x3FFF_FFFF_FFFF_FFFFL;
        long mostSignificant = (timestamp << 16) | 0x7000L | randA;
        long leastSignificant = 0x8000_0000_0000_0000L | randB;
        return new UUID(mostSignificant, leastSignificant);
    }
}
