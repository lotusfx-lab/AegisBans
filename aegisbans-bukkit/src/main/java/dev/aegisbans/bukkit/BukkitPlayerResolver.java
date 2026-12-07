package dev.aegisbans.bukkit;

import dev.aegisbans.core.IdentityService;
import dev.aegisbans.core.NetUtil;
import dev.aegisbans.api.PlayerIdentity;
import dev.aegisbans.core.PlayerResolver;
import dev.aegisbans.core.storage.PunishmentStorage;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;

public final class BukkitPlayerResolver implements PlayerResolver {

    private final IdentityService identities;

    public BukkitPlayerResolver(PunishmentStorage storage, IdentityService identities) {
        this.identities = identities;
    }

    @Override
    public Optional<PlayerIdentity> resolve(String input) {
        if (NetUtil.isIp(input)) {
            return Optional.of(new PlayerIdentity(input, null, input));
        }

        Player online = Bukkit.getPlayerExact(input);
        if (online == null) {
            try {
                online = Bukkit.getPlayer(UUID.fromString(input));
            } catch (IllegalArgumentException ignored) {
                // not a UUID
            }
        }
        if (online != null) {
            // No write here: the join listener persists identities off the main thread.
            return Optional.of(fromPlayer(online));
        }

        Optional<PlayerIdentity> known = identities.byName(input);
        if (known.isPresent()) {
            return known;
        }

        UUID uuid;
        try {
            uuid = UUID.fromString(input);
        } catch (IllegalArgumentException ignored) {
            uuid = offlineUuid(input);
        }
        return Optional.of(new PlayerIdentity(input, uuid, identities.lastIp(uuid).orElse(null)));
    }

    @Override
    public Optional<PlayerIdentity> online(UUID uuid) {
        Player player = Bukkit.getPlayer(uuid);
        return player == null ? Optional.empty() : Optional.of(fromPlayer(player));
    }

    public static PlayerIdentity fromPlayer(Player player) {
        String ip = player.getAddress() == null || player.getAddress().getAddress() == null
                ? null : player.getAddress().getAddress().getHostAddress();
        ip = dev.aegisbans.core.GeyserSupport.current().correctRemoteAddress(player.getUniqueId(), ip);
        return new PlayerIdentity(player.getName(), player.getUniqueId(), ip);
    }

    public static UUID offlineUuid(String name) {
        // Minecraft's offline-mode UUID derivation is case-sensitive.
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
    }
}
