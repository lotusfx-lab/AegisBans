package dev.aegisbans.velocity;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.util.UuidUtils;
import dev.aegisbans.api.PlayerIdentity;
import dev.aegisbans.core.IdentityService;
import dev.aegisbans.core.NetUtil;
import dev.aegisbans.core.PlayerResolver;
import dev.aegisbans.core.storage.PunishmentStorage;

import java.util.Optional;
import java.util.UUID;

public final class VelocityPlayerResolver implements PlayerResolver {

    private final ProxyServer server;
    private final IdentityService identities;

    public VelocityPlayerResolver(ProxyServer server, PunishmentStorage storage, IdentityService identities) {
        this.server = server;
        this.identities = identities;
    }

    @Override
    public Optional<PlayerIdentity> resolve(String input) {
        if (NetUtil.isIp(input)) {
            return Optional.of(new PlayerIdentity(input, null, input));
        }

        Optional<Player> online = server.getPlayer(input);
        if (online.isEmpty()) {
            try {
                online = server.getPlayer(UUID.fromString(input));
            } catch (IllegalArgumentException ignored) {
                // not a UUID
            }
        }
        if (online.isPresent()) {
            // The join listener persists identities on a background task.
            return Optional.of(fromPlayer(online.get()));
        }

        Optional<PlayerIdentity> known = identities.byName(input);
        if (known.isPresent()) {
            return known;
        }

        UUID parsedUuid = tryParseUuid(input);
        if (parsedUuid != null) {
            Optional<PlayerIdentity> knownUuid = identities.byUuid(parsedUuid);
            if (knownUuid.isPresent()) {
                return knownUuid;
            }
        }

        UUID uuid = parsedUuid != null ? parsedUuid : offlineUuid(input);
        return Optional.of(new PlayerIdentity(input, uuid, identities.lastIp(uuid).orElse(null)));
    }

    @Override
    public Optional<PlayerIdentity> online(UUID uuid) {
        return server.getPlayer(uuid).map(VelocityPlayerResolver::fromPlayer);
    }

    public static PlayerIdentity fromPlayer(Player player) {
        String ip = player.getRemoteAddress() == null || player.getRemoteAddress().getAddress() == null
                ? null : player.getRemoteAddress().getAddress().getHostAddress();
        ip = dev.aegisbans.core.GeyserSupport.current().correctRemoteAddress(player.getUniqueId(), ip);
        return new PlayerIdentity(player.getUsername(), player.getUniqueId(), ip);
    }

    public static UUID offlineUuid(String name) {
        return UuidUtils.generateOfflinePlayerUuid(name);
    }

    private static UUID tryParseUuid(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
