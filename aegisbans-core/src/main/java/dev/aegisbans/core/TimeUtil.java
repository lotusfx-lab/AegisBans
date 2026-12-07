package dev.aegisbans.core;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

public final class TimeUtil {

    private static final DateTimeFormatter FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss 'UTC'").withZone(ZoneOffset.UTC);

    private TimeUtil() {
    }

    public static String format(Instant instant) {
        return FORMAT.format(instant);
    }

    /** Time left until {@code expiresAt}; {@code permanent} when null, clamped at zero. */
    public static String formatRemaining(Instant expiresAt, Instant now) {
        if (expiresAt == null) {
            return "permanent";
        }
        Duration remaining = Duration.between(now, expiresAt);
        if (remaining.isNegative()) {
            remaining = Duration.ZERO;
        }
        Duration wholeSeconds = Duration.ofSeconds(remaining.getSeconds());
        return DurationParser.format(wholeSeconds); // prints 0s at expiry
    }
}
