package dev.aegisbans.velocity;

import com.velocitypowered.api.proxy.Player;
import dev.aegisbans.core.PlatformHook;
import net.kyori.adventure.text.Component;

import java.util.UUID;

public final class VelocityPlatformHook implements PlatformHook {

    private final AegisBansVelocity plugin;

    public VelocityPlatformHook(AegisBansVelocity plugin) {
        this.plugin = plugin;
    }

    @Override
    public void kick(UUID playerUuid, Component reason) {
        plugin.server().getPlayer(playerUuid).ifPresent(player -> player.disconnect(reason));
    }

    @Override
    public void kickIp(String ip, Component reason) {
        String normalized = dev.aegisbans.core.NetUtil.normalizeIp(ip);
        for (Player player : plugin.server().getAllPlayers()) {
            if (player.getRemoteAddress() != null && player.getRemoteAddress().getAddress() != null
                    && normalized.equals(dev.aegisbans.core.NetUtil.normalizeIp(
                            player.getRemoteAddress().getAddress().getHostAddress()))) {
                player.disconnect(reason);
            }
        }
    }

    @Override
    public void message(UUID playerUuid, Component message) {
        plugin.server().getPlayer(playerUuid).ifPresent(player -> player.sendMessage(message));
    }

    @Override
    public void broadcast(Component message) {
        plugin.server().sendMessage(message);
    }

    @Override
    public boolean hasPermission(UUID playerUuid, String permission) {
        return plugin.server().getPlayer(playerUuid)
                .map(player -> player.hasPermission(permission))
                .orElse(false);
    }

    @Override
    public String locale(UUID playerUuid) {
        if (plugin.core() == null) {
            return null;
        }
        return plugin.server().getPlayer(playerUuid)
                .map(player -> plugin.core().language()
                        .localeFor(playerUuid, VelocityActor.clientLocale(player)))
                .orElse(null);
    }
}
