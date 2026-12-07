package dev.aegisbans.velocity;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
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
            return Optional.of(new PlayerIdentity(input, parsedUuid,
                    identities.lastIp(parsedUuid).orElse(null)));
        }

        // No recorded identity. Vanilla offline-mode uses a name-derived UUID.
        UUID uuid = offlineUuid(input);
        Optional<PlayerIdentity> offlineKnown = identities.byUuid(uuid); // match a previously joined offline name
        if (offlineKnown.isPresent()) {
            return offlineKnown;
        }

        dev.aegisbans.core.UuidMode mode = dev.aegisbans.core.OfflineUuidSupport.currentMode();
        if (mode == dev.aegisbans.core.UuidMode.ONLINE) {
            return Optional.empty(); // authenticated servers: don't guess unknown UUIDs
        }
        if (mode == dev.aegisbans.core.UuidMode.OFFLINE
                || (mode == dev.aegisbans.core.UuidMode.AUTO && !serverOnlineMode())) {
            return Optional.of(new PlayerIdentity(input, uuid, identities.lastIp(uuid).orElse(null)));
        }
        return Optional.empty(); // authenticated AUTO: no recorded identity, can't verify a UUID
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

    private boolean serverOnlineMode() {
        try {
            return server.getConfiguration().isOnlineMode();
        } catch (RuntimeException ignored) {
            return true; // assume authenticated; don't invent offline UUIDs
        }
    }

    public static UUID offlineUuid(String name) {
        return dev.aegisbans.core.OfflineUuidSupport.derive(name);
    }

    private static UUID tryParseUuid(String value) {
        try {
            return UUID.fromString(value);
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }
}
