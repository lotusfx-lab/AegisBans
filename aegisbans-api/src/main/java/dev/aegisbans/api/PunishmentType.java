package dev.aegisbans.api;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** The kinds of discipline AegisBans can apply. */
public enum PunishmentType {
    BAN("ban"),
    IPBAN("ipban"),
    MUTE("mute"),
    IPMUTE("ipmute"),
    WARN("warn"),
    IPWARN("ipwarn"),
    KICK("kick"),
    IPKICK("ipkick");

    private static final Map<String, PunishmentType> BY_KEY;

    static {
        Map<String, PunishmentType> lookup = new HashMap<>();
        for (PunishmentType type : values()) {
            lookup.put(type.id, type);
            lookup.put(type.name().toLowerCase(Locale.ROOT), type);
        }
        BY_KEY = Map.copyOf(lookup);
    }

    private final String id;

    PunishmentType(String id) {
        this.id = id;
    }

    /** Command/permission identifier, e.g. {@code ipban}. */
    public String id() {
        return id;
    }

    public boolean isIp() {
        return name().startsWith("IP");
    }

    public boolean isBan() {
        return this == BAN || this == IPBAN;
    }

    public boolean isMute() {
        return this == MUTE || this == IPMUTE;
    }

    public boolean isWarn() {
        return this == WARN || this == IPWARN;
    }

    public boolean isKick() {
        return this == KICK || this == IPKICK;
    }

    public static Optional<PunishmentType> fromId(String value) {
        if (value == null) {
            return Optional.empty();
        }
        String normalized = value.toLowerCase(Locale.ROOT).replace("-", "").replace("_", "");
        return Optional.ofNullable(BY_KEY.get(normalized));
    }
}
