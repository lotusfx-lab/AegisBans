package dev.aegisbans.core;

/** How name -> UUID resolution should treat unknown players. */
public enum UuidMode {

    /** Use offline UUIDs only when the server isn't authenticating online (or Floodgate says so). */
    AUTO,
    /** Unknown players are not guessed; only recorded identities / explicit UUIDs resolve. */
    ONLINE,
    /** Derive vanilla offline-mode UUIDs for unknown names, regardless of server online-mode. */
    OFFLINE;

    public static UuidMode from(String value) {
        if (value == null || value.isBlank()) {
            return AUTO;
        }
        try {
            return UuidMode.valueOf(value.trim().toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return AUTO;
        }
    }
}
