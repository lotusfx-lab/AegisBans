package dev.aegisbans.bukkit;

import dev.aegisbans.core.IdentityService;
import dev.aegisbans.core.NetUtil;
import dev.aegisbans.api.PlayerIdentity;
import dev.aegisbans.core.PlayerResolver;
import dev.aegisbans.core.storage.PunishmentStorage;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.Optional;
import java.util.UUID;

public final class BukkitPlayerResolver implements PlayerResolver {

    private final IdentityService identities;
    private final java.util.function.BooleanSupplier onlineMode;

    public BukkitPlayerResolver(PunishmentStorage storage, IdentityService identities) {
        this(storage, identities, Bukkit::getOnlineMode);
    }

    public BukkitPlayerResolver(PunishmentStorage storage, IdentityService identities,
                                java.util.function.BooleanSupplier onlineMode) {
        this.identities = identities;
        this.onlineMode = onlineMode;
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

        Optional<UUID> parsedUuid = dev.aegisbans.core.OfflineUuidSupport.parseUuid(input);
        if (parsedUuid.isPresent()) {
            Optional<PlayerIdentity> knownUuid = identities.byUuid(parsedUuid.get());
            if (knownUuid.isPresent()) {
                return knownUuid;
            }
            return Optional.of(new PlayerIdentity(input, parsedUuid.get(),
                    identities.lastIp(parsedUuid.get()).orElse(null)));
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

    private boolean serverOnlineMode() {
        try {
            return onlineMode == null || onlineMode.getAsBoolean();
        } catch (RuntimeException ignored) {
            return true; // assume authenticated; don't invent offline UUIDs
        }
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
        return dev.aegisbans.core.OfflineUuidSupport.derive(name);
    }
}
