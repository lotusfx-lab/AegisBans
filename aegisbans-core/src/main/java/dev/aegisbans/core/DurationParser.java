package dev.aegisbans.core;

import java.time.Duration;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Parses Minecraft-friendly durations such as {@code 30d}, {@code 1h30m} or {@code perm}. */
public final class DurationParser {

    private static final Pattern PART = Pattern.compile("(\\d+)([smhdwy])");
    private static final Pattern BARE = Pattern.compile("\\d+");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    private DurationParser() {
    }

    /**
     * @return null when the input denotes a permanent punishment
     * @throws IllegalArgumentException if the input cannot be understood,
     *         is not positive, or overflows
     */
    public static Duration parse(String input) {
        if (input == null || input.isBlank()) {
            throw new IllegalArgumentException("Empty duration");
        }
        String value = WHITESPACE.matcher(input.toLowerCase(Locale.ROOT)).replaceAll("");
        if (value.equals("perm") || value.equals("permanent") || value.equals("forever")
                || value.equals("never") || value.equals("infinite")) {
            return null;
        }
        if (BARE.matcher(value).matches()) {
            return checkedSeconds(parsePositiveLong(value, input), input);
        }

        Matcher matcher = PART.matcher(value);
        long seconds = 0;
        int matched = 0;
        int lastEnd = 0;
        while (matcher.find()) {
            if (matcher.start() != lastEnd) {
                throw new IllegalArgumentException("Invalid duration: " + input);
            }
            long amount = parsePositiveLong(matcher.group(1), input);
            try {
                seconds = Math.addExact(seconds, Math.multiplyExact(amount, unitSeconds(matcher.group(2))));
            } catch (ArithmeticException exception) {
                throw new IllegalArgumentException("Duration too large: " + input, exception);
            }
            matched++;
            lastEnd = matcher.end();
        }
        if (matched == 0 || lastEnd != value.length()) {
            throw new IllegalArgumentException("Invalid duration: " + input);
        }
        return checkedSeconds(seconds, input);
    }

    private static long parsePositiveLong(String digits, String input) {
        try {
            return Long.parseLong(digits);
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("Duration too large: " + input, exception);
        }
    }

    private static Duration checkedSeconds(long seconds, String input) {
        if (seconds <= 0) {
            throw new IllegalArgumentException("Duration must be positive: " + input);
        }
        try {
            return Duration.ofSeconds(seconds);
        } catch (ArithmeticException exception) {
            throw new IllegalArgumentException("Duration too large: " + input, exception);
        }
    }

    private static long unitSeconds(String unit) {
        return switch (unit) {
            case "s" -> 1L;
            case "m" -> 60L;
            case "h" -> 3600L;
            case "d" -> 86400L;
            case "w" -> 604800L;
            case "y" -> 31536000L;
            default -> throw new IllegalArgumentException("Unknown unit: " + unit);
        };
    }

    /** True for tokens that explicitly request a permanent punishment. */
    public static boolean isPermanentToken(String value) {
        if (value == null) {
            return false;
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        return normalized.equals("perm") || normalized.equals("permanent") || normalized.equals("forever")
                || normalized.equals("never") || normalized.equals("infinite");
    }

    /** Compact form used in messages. */
    public static String format(Duration duration) {
        if (duration == null) {
            return "permanent";
        }
        long total = duration.getSeconds();
        boolean negative = total < 0;
        long magnitude = Math.abs(total);
        if (total == 0 && duration.getNano() != 0) {
            return negative ? "-0s" : "0s"; // sub-second input renders as zero-second
        }
        if (total == 0) {
            return "0s";
        }
        StringBuilder out = new StringBuilder();
        long years = magnitude / 31536000L; magnitude %= 31536000L;
        long weeks = magnitude / 604800L; magnitude %= 604800L;
        long days = magnitude / 86400L; magnitude %= 86400L;
        long hours = magnitude / 3600L; magnitude %= 3600L;
        long minutes = magnitude / 60L;
        long seconds = magnitude % 60L;
        append(out, years, "y");
        append(out, weeks, "w");
        append(out, days, "d");
        append(out, hours, "h");
        append(out, minutes, "m");
        append(out, seconds, "s");
        return negative ? "-" + out : out.toString();
    }

    private static void append(StringBuilder out, long amount, String unit) {
        if (amount > 0) {
            out.append(amount).append(unit);
        }
    }
}
