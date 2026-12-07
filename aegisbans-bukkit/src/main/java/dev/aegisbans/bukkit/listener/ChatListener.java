package dev.aegisbans.bukkit.listener;

import dev.aegisbans.bukkit.AegisBansBukkit;
import dev.aegisbans.bukkit.BukkitPlayerResolver;
import dev.aegisbans.core.DurationParser;
import dev.aegisbans.api.PlayerIdentity;
import dev.aegisbans.api.Punishment;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;

import java.time.Instant;

public final class ChatListener implements Listener {

    private final AegisBansBukkit plugin;

    public ChatListener(AegisBansBukkit plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onChat(AsyncPlayerChatEvent event) {
        if (event.isCancelled()) {
            return;
        }
        PlayerIdentity identity = BukkitPlayerResolver.fromPlayer(event.getPlayer());
        java.util.UUID playerUuid = event.getPlayer().getUniqueId(); // captured on event thread
        String clientLocale = event.getPlayer().getLocale();
        Punishment mute = plugin.core().service().activeMute(identity, Instant.now()).orElse(null);
        if (mute == null) {
            return;
        }
        event.setCancelled(true);

        String locale = plugin.core().language().localeFor(playerUuid, clientLocale);
        Component message = plugin.core().placeholderResolver().resolve(playerUuid,
                plugin.core().messages().fmtLocalized(locale, "mute.blocked",
                        "reason", mute.reason(),
                        "duration", dev.aegisbans.core.TimeUtil.formatRemaining(
                                mute.expiresAt(), Instant.now())));
        // AsyncPlayerChatEvent can run async or sync; send on the player's thread, if online.
        plugin.tasks().runFor(event.getPlayer(), () -> {
            if (event.getPlayer().isOnline()) {
                event.getPlayer().sendMessage(message);
            }
        });
    }
}
