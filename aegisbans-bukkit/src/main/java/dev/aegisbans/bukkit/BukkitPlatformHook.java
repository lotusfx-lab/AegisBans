package dev.aegisbans.bukkit;

import dev.aegisbans.core.PlatformHook;
import dev.aegisbans.core.text.PlaceholderResolver;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.UUID;

/** Sends Adventure components through Paper's native API; no legacy serializers. */
public final class BukkitPlatformHook implements PlatformHook {

    private final AegisBansBukkit plugin;

    public BukkitPlatformHook(AegisBansBukkit plugin) {
        this.plugin = plugin;
    }

    @Override
    public void kick(UUID playerUuid, Component reason) {
        Player player = Bukkit.getPlayer(playerUuid);
        if (player != null && player.isOnline()) {
            plugin.tasks().runFor(player, () -> {
                if (player.isOnline()) {
                    player.kick(resolve(playerUuid, reason));
                }
            });
        }
    }

    @Override
    public void kickIp(String ip, Component reason) {
        String normalized = dev.aegisbans.core.NetUtil.normalizeIp(ip);
        for (Player player : Bukkit.getOnlinePlayers()) {
            // Everything touching a player runs on that player's thread; checks happen inside.
            plugin.tasks().runFor(player, () -> {
                if (!player.isOnline() || player.hasPermission("aegisbans.exempt")) {
                    return; // exemption applies to every actual recipient, not just the named target
                }
                if (player.getAddress() != null && player.getAddress().getAddress() != null
                        && normalized.equals(dev.aegisbans.core.NetUtil.normalizeIp(
                                player.getAddress().getAddress().getHostAddress()))) {
                    player.kick(resolve(player.getUniqueId(), reason));
                }
            });
        }
    }

    @Override
    public void message(UUID playerUuid, Component message) {
        Player player = Bukkit.getPlayer(playerUuid);
        if (player != null && player.isOnline()) {
            plugin.tasks().runFor(player, () -> {
                if (player.isOnline()) {
                    player.sendMessage(resolve(playerUuid, message));
                }
            });
        }
    }

    @Override
    public void broadcast(Component message) {
        plugin.tasks().runGlobal(() -> Bukkit.getConsoleSender().sendMessage(resolve(null, message)));
        for (Player player : Bukkit.getOnlinePlayers()) {
            // Expanded per recipient so placeholders such as %player_name% stay personal.
            plugin.tasks().runFor(player, () -> {
                if (player.isOnline()) {
                    player.sendMessage(resolve(player.getUniqueId(), message));
                }
            });
        }
    }

    @Override
    public boolean hasPermission(UUID playerUuid, String permission) {
        Player player = Bukkit.getPlayer(playerUuid);
        return player != null && player.hasPermission(permission);
    }

    @Override
    public String locale(UUID playerUuid) {
        Player player = Bukkit.getPlayer(playerUuid);
        if (player == null || plugin.core() == null) {
            return null;
        }
        return plugin.core().language().localeFor(playerUuid, player.getLocale());
    }

    private Component resolve(UUID playerUuid, Component message) {
        PlaceholderResolver resolver = plugin.core() == null
                ? PlaceholderResolver.noop() : plugin.core().placeholderResolver();
        return resolver.resolve(playerUuid, message);
    }
}
