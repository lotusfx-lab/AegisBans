package dev.aegisbans.core;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;

/**
 * Minecraft offline-mode UUIDs.
 *
 * <p>When a server isn't authenticating against Mojang it assigns
 * {@code UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(UTF_8))}.
 * Names are case-sensitive; a known joined identity is always preferred over
 * guessing which capitalisation a player uses.
 */
public final class OfflineUuidSupport {

    /** The Minecraft prefix used before name bytes are MD5/nameUUID hashed. */
    public static final String PREFIX = "OfflinePlayer:";

    private static volatile UuidMode mode = UuidMode.AUTO;

    private OfflineUuidSupport() {
    }

    public static void configureMode(UuidMode uuidMode) {
        mode = uuidMode == null ? UuidMode.AUTO : uuidMode;
    }

    public static UuidMode currentMode() {
        return mode;
    }

    /** Derives a vanilla offline-mode UUID from a player name. */
    public static UUID derive(String name) {
        if (name == null) {
            throw new IllegalArgumentException("name must not be null");
        }
        return UUID.nameUUIDFromBytes((PREFIX + name).getBytes(StandardCharsets.UTF_8));
    }

    /** {@link #derive(String)} but returning the canonical string key. */
    public static String deriveKey(String name) {
        return derive(name).toString();
    }

    /** Parses a UUID, empty when invalid. */
    public static Optional<UUID> parseUuid(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(value.trim()));
        } catch (IllegalArgumentException ignored) {
            return Optional.empty();
        }
    }
}
