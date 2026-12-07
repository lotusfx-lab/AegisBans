package dev.aegisbans.core;

import net.kyori.adventure.text.Component;

import java.util.UUID;

/** Minimal view of a command sender, implemented by each platform. */
public interface Actor {

    String name();

    /** Null for console or other non-player sources. */
    UUID uuid();

    boolean hasPermission(String permission);

    /** Sends an Adventure component through the platform's native Audience. */
    void sendMessage(Component message);

    /** Language tag such as {@code en_us}; platforms override with the player's locale. */
    default String locale() {
        return "en";
    }
}
