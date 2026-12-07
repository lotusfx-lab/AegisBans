package dev.aegisbans.bukkit.listener;

import dev.aegisbans.bukkit.AegisBansBukkit;
import dev.aegisbans.bukkit.BukkitPlayerResolver;
import dev.aegisbans.core.DurationParser;
import dev.aegisbans.api.PlayerIdentity;
import dev.aegisbans.api.Punishment;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.time.Instant;

public final class JoinListener implements Listener {

    private final AegisBansBukkit plugin;

    public JoinListener(AegisBansBukkit plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        PlayerIdentity identity = BukkitPlayerResolver.fromPlayer(player);
        java.util.UUID playerUuid = player.getUniqueId(); // captured on event thread
        String clientLocale = player.getLocale();

        // Identity write is off the main thread; the ban decision itself is a cache read.
        plugin.tasks().runAsync(() -> {
          try {
            plugin.core().identities().record(identity.uuid(), identity.name(), identity.ip());
          } catch (RuntimeException exception) {
            plugin.getLogger().warning("Could not persist login identity for "
                    + identity.uuid() + ": " + exception.getMessage());
          }
          try {
            Punishment ban = plugin.core().service().activeBan(identity, Instant.now()).orElse(null);
            if (ban == null) {
                return;
            }
            String locale = plugin.core().language().localeFor(playerUuid, clientLocale);
            Component kickMessage = plugin.core().placeholderResolver().resolve(playerUuid,
                    plugin.core().messages().fmtLocalized(locale, "kick.ban",
                            "reason", ban.reason(),
                            "duration", dev.aegisbans.core.TimeUtil.formatRemaining(
                                    ban.expiresAt(), Instant.now()),
                            "id", ban.id()));
            plugin.tasks().runFor(player, () -> {
                if (player.isOnline()) {
                    player.kick(kickMessage);
                }
            });
          } catch (RuntimeException exception) {
            plugin.getLogger().warning("Could not check ban for "
                    + identity.uuid() + ": " + exception.getMessage());
          }
        });
    }
}
