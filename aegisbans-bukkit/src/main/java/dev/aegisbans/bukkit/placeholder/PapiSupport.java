package dev.aegisbans.bukkit.placeholder;

import dev.aegisbans.api.PunishmentCreatedEvent;
import dev.aegisbans.api.PunishmentRevokedEvent;
import dev.aegisbans.bukkit.AegisBansBukkit;
import dev.aegisbans.core.text.PlaceholderResolver;
import me.clip.placeholderapi.PlaceholderAPI;
import org.bukkit.OfflinePlayer;

/**
 * Single entry point for every class that references PlaceholderAPI directly.
 * This class (and the classes it touches) is only loaded when PlaceholderAPI is
 * actually installed, so AegisBans never throws NoClassDefFoundError without it.
 */
public final class PapiSupport {

    private PapiSupport() {
    }

    public static boolean registerExpansion(AegisBansBukkit plugin) {
        AegisBansExpansion expansion = new AegisBansExpansion(plugin);
        boolean registered = expansion.register();
        if (registered && plugin.core() != null) {
            plugin.core().events().subscribe(PunishmentCreatedEvent.class, event -> expansion.clearHistory());
            plugin.core().events().subscribe(PunishmentRevokedEvent.class, event -> expansion.clearHistory());
        }
        return registered;
    }

    public static PlaceholderResolver resolver() {
        return new BukkitPlaceholderResolver();
    }

    public static String setPlaceholders(OfflinePlayer player, String input) {
        return PlaceholderAPI.setPlaceholders(player, input);
    }
}
