package dev.aegisbans.bukkit.placeholder;

import dev.aegisbans.core.text.PlaceholderResolver;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.Plugin;

import java.util.UUID;

/**
 * Expands PlaceholderAPI tokens in Adventure components. Components are round-tripped
 * through the legacy serializer (available since Adventure 4.0 / Paper 1.16.5) because
 * PlaceholderAPI only understands strings. Falls back to the original component when
 * PlaceholderAPI is absent or errors.
 */
public final class BukkitPlaceholderResolver implements PlaceholderResolver {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();

    /** Resolved once at construction: no plugin-manager lookup per message line. */
    private final boolean available;

    public BukkitPlaceholderResolver() {
        this.available = isAvailable();
    }

    @Override
    public Component resolve(UUID playerUuid, Component input) {
        if (input == null || !available) {
            return input;
        }
        try {
            String serialized = LEGACY.serialize(input);
            if (!serialized.contains("%")) {
                return input; // no PlaceholderAPI tokens: skip the round-trip
            }
            OfflinePlayer player = playerUuid == null ? null : Bukkit.getOfflinePlayer(playerUuid);
            String replaced = PapiSupport.setPlaceholders(player, serialized); // null = console scope
            if (replaced == null) {
                return input;
            }
            return LEGACY.deserialize(replaced);
        } catch (RuntimeException | LinkageError ignored) {
            return input;
        }
    }

    /** True when a PlaceholderAPI plugin is present and enabled. */
    public static boolean isAvailable() {
        Plugin placeholderApi = Bukkit.getPluginManager().getPlugin("PlaceholderAPI");
        return placeholderApi != null && placeholderApi.isEnabled();
    }
}
