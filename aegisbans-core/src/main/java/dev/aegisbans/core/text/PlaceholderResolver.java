package dev.aegisbans.core.text;

import net.kyori.adventure.text.Component;

import java.util.UUID;

/**
 * Expands external placeholders (for example PlaceholderAPI's {@code %player_name%})
 * in messages before they are sent to a player.
 *
 * <p>The core has no dependency on any placeholder library. Platform adapters supply
 * their own implementation; when none is installed the no-op implementation is used.
 */
@FunctionalInterface
public interface PlaceholderResolver {

    Component resolve(UUID playerUuid, Component input);

    static PlaceholderResolver noop() {
        return (uuid, input) -> input;
    }
}
