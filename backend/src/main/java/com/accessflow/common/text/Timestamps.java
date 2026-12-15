package com.accessflow.common.text;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/** Human-readable timestamps for audit summaries ("2027-02-12 08:15 UTC"). */
public final class Timestamps {

    private static final DateTimeFormatter READABLE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm 'UTC'")
            .withZone(ZoneOffset.UTC);

    private Timestamps() {
    }

    public static String readable(Instant instant) {
        return instant == null ? "" : READABLE.format(instant);
    }
}
