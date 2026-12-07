package dev.aegisbans.api;

import java.util.UUID;

/** A resolved player: name, UUID and (if known) last-seen IP address. */
public record PlayerIdentity(String name, UUID uuid, String ip) {

    public PlayerIdentity withIp(String newIp) {
        return new PlayerIdentity(name, uuid, newIp);
    }

    /** Stable key used as the punishment target for this identity. */
    public String targetKey() {
        return uuid == null ? name : uuid.toString();
    }
}
