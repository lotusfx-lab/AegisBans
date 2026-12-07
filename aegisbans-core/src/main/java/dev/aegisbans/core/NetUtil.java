package dev.aegisbans.core;

import java.net.InetAddress;
import java.net.UnknownHostException;

/** Small IP-literal helpers. Deliberately conservative: only used to decide target mode. */
public final class NetUtil {

    private static final String OCTET = "(?:25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)";
    private static final java.util.regex.Pattern IPV4 = java.util.regex.Pattern.compile(
            "^" + OCTET + "\\." + OCTET + "\\." + OCTET + "\\." + OCTET + "$");

    private NetUtil() {
    }

    public static boolean isIp(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        String trimmed = value.trim();
        return IPV4.matcher(trimmed).matches() || isValidIpv6(trimmed);
    }

    /** Valid IPv6 literal check; the character pre-filter guarantees no DNS lookup. */
    private static boolean isValidIpv6(String value) {
        if (!value.contains(":")) {
            return false;
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (!hex && c != ':' && c != '.') {
                return false;
            }
        }
        try {
            InetAddress.getByName(value); // value contains ':' -> cannot trigger a DNS lookup
            return true;
        } catch (UnknownHostException | SecurityException ignored) {
            return false;
        }
    }

    /**
     * Canonical form for matching addresses. Valid IP literals are expanded
     * (e.g. {@code ::1} -> {@code 0:0:0:0:0:0:0:1}); anything else is returned unchanged.
     */
    public static String normalizeIp(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        if (!isIp(trimmed)) {
            return trimmed;
        }
        try {
            return InetAddress.getByName(trimmed).getHostAddress();
        } catch (UnknownHostException | SecurityException ignored) {
            return trimmed;
        }
    }
}
