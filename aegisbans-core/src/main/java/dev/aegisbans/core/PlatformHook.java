package dev.aegisbans.core;

import net.kyori.adventure.text.Component;

import java.util.UUID;

/** Platform operations the shared command logic needs to carry out. */
public interface PlatformHook {

    void kick(UUID playerUuid, Component reason);

    void kickIp(String ip, Component reason);

    void message(UUID playerUuid, Component message);

    void broadcast(Component message);

    /** False when the player is not online. */
    boolean hasPermission(UUID playerUuid, String permission);

    /** The player's language, or null when they are offline. */
    default String locale(UUID playerUuid) {
        return null;
    }
}
