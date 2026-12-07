package dev.aegisbans.core;

import dev.aegisbans.core.storage.PunishmentStorage;

import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import dev.aegisbans.api.PunishmentType;
import dev.aegisbans.api.TargetType;
import dev.aegisbans.api.Punishment;
import dev.aegisbans.api.PlayerIdentity;

/**
 * Lock-free read cache of active punishments. Every join, chat message and
 * placeholder request reads this instead of the database.
 *
 * <p>Entries are stored in a compact form (primitive epoch seconds, no
 * {@link Instant}/{@link Duration} objects per row) to keep the heap footprint
 * small. Full {@link Punishment} objects are only built when a lookup hits, and
 * expired entries are evicted on access.
 *
 * <p>Writes update the cache immediately; a background refresh reconciles changes
 * made by other proxy/backend instances.
 */
public final class PunishmentCache implements AutoCloseable {

    private static final Collection<PunishmentType> CACHED_TYPES = List.of(
            PunishmentType.BAN, PunishmentType.IPBAN, PunishmentType.MUTE,
            PunishmentType.IPMUTE, PunishmentType.WARN, PunishmentType.IPWARN);

    private final PunishmentStorage storage;
    private final boolean enforceIpBans;
    private final boolean enforceIpMutes;
    private final int maxEntries;
    private final Object writeLock = new Object();
    private final ScheduledExecutorService refresher;

    private volatile Snapshot snapshot = Snapshot.empty();

    public PunishmentCache(PunishmentStorage storage, PluginConfig config) {
        this.storage = storage;
        this.enforceIpBans = config.getBoolean("settings.enforce-ip-bans", true);
        this.enforceIpMutes = config.getBoolean("settings.enforce-ip-mutes", true);
        this.maxEntries = Math.max(100, config.getInt("settings.cache-max-entries", 10000));
        ScheduledExecutorService createdExecutor = null;
        try {
            refresh();

            int seconds = Math.max(0, config.getInt("settings.cache-refresh-seconds", 5));
            if (seconds == 0) {
                this.refresher = null;
                return;
            }
            createdExecutor = Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "AegisBans-cache-refresh");
                thread.setDaemon(true);
                return thread;
            });
            createdExecutor.scheduleWithFixedDelay(this::refreshQuietly, seconds, seconds, TimeUnit.SECONDS);
            this.refresher = createdExecutor;
        } catch (RuntimeException exception) {
            if (createdExecutor != null) {
                createdExecutor.shutdownNow();
            }
            throw exception;
        }
    }

    /** Reloads every active punishment in one query. */
    public void refresh() {
        // Serialize with onPunish/onUndo; otherwise a stale read can erase newer cache writes.
        synchronized (writeLock) {
            try {
                storage.purgeExpired();
            } catch (RuntimeException ignored) { /* filtering still applies */ }
            List<Punishment> rows = storage.activeByTypes(CACHED_TYPES, maxEntries);
            snapshot = Snapshot.from(rows, Instant.now().getEpochSecond());
        }
    }

    private void refreshQuietly() {
        try {
            refresh();
        } catch (RuntimeException | LinkageError ignored) {
            // Keep serving the last good snapshot; the next tick will retry.
        }
    }

    public Optional<Punishment> activeBan(PlayerIdentity identity, Instant now) {
        Snapshot current = snapshot;
        long epoch = now.getEpochSecond();
        Optional<CachedPunishment> player = get(current.playerBans, identity.targetKey(), epoch);
        boolean ipAllowed = enforceIpBans && ipPunishmentsApply(identity, GeyserSupport.current().enforceIpBans());
        Optional<CachedPunishment> ip = ipAllowed && identity.ip() != null
                ? get(current.ipBans, identity.ip(), epoch) : Optional.empty();
        return newest(player, ip).map(CachedPunishment::toPunishment);
    }

    public Optional<Punishment> activeMute(PlayerIdentity identity, Instant now) {
        Snapshot current = snapshot;
        long epoch = now.getEpochSecond();
        Optional<CachedPunishment> player = get(current.playerMutes, identity.targetKey(), epoch);
        boolean ipAllowed = enforceIpMutes && ipPunishmentsApply(identity, GeyserSupport.current().enforceIpMutes());
        Optional<CachedPunishment> ip = ipAllowed && identity.ip() != null
                ? get(current.ipMutes, identity.ip(), epoch) : Optional.empty();
        return newest(player, ip).map(CachedPunishment::toPunishment);
    }

    public int activeWarnCount(PlayerIdentity identity, Instant now) {
        ConcurrentHashMap<UUID, Long> warns = snapshot.warns.get(identity.targetKey());
        if (warns == null) {
            return 0;
        }
        long epoch = now.getEpochSecond();
        int count = 0;
        for (var entry : warns.entrySet()) {
            if (entry.getValue() <= epoch) {
                warns.remove(entry.getKey(), entry.getValue());
            } else {
                count++;
            }
        }
        return count;
    }

    public void onPunish(Punishment punishment) {
        if (!punishment.active() || punishment.isExpired(Instant.now())) {
            return;
        }
        CachedPunishment compact = CachedPunishment.from(punishment);
        synchronized (writeLock) {
            Snapshot current = snapshot;
            switch (punishment.type()) {
                case BAN -> putNewest(current.playerBans, compact);
                case IPBAN -> putNewest(current.ipBans, compact);
                case MUTE -> putNewest(current.playerMutes, compact);
                case IPMUTE -> putNewest(current.ipMutes, compact);
                case WARN, IPWARN -> {
                    if (punishment.targetType() == TargetType.PLAYER) {
                        current.warns.computeIfAbsent(punishment.target(),
                                ignored -> new ConcurrentHashMap<>())
                                .put(punishment.id(), compact.expiresAtEpochSecond());
                    }
                }
                default -> { /* kicks are history only */ }
            }
        }
    }

    public void onUndo(UUID id) {
        synchronized (writeLock) {
            Snapshot current = snapshot;
            removeById(current.playerBans, id);
            removeById(current.ipBans, id);
            removeById(current.playerMutes, id);
            removeById(current.ipMutes, id);
            for (ConcurrentHashMap<UUID, Long> warns : current.warns.values()) {
                warns.remove(id);
            }
        }
    }

    public void onUndo(PunishmentType type, TargetType targetType, String target) {
        synchronized (writeLock) {
            Snapshot current = snapshot;
            switch (type) {
                case BAN -> current.playerBans.remove(target);
                case IPBAN -> current.ipBans.remove(target);
                case MUTE -> current.playerMutes.remove(target);
                case IPMUTE -> current.ipMutes.remove(target);
                case WARN, IPWARN -> {
                    if (targetType == TargetType.PLAYER) {
                        current.warns.remove(target);
                    }
                }
                default -> { /* no-op */ }
            }
        }
    }

    @Override
    public void close() {
        if (refresher != null) {
            refresher.shutdownNow();
        }
    }

    /** When Geyser support is on, Bedrock IP punishments need explicit per-type opt-in. */
    private static boolean ipPunishmentsApply(dev.aegisbans.api.PlayerIdentity identity, boolean geyserAllows) {
        GeyserSupport geyser = GeyserSupport.current();
        if (!geyser.enabled()) {
            return true;
        }
        return !geyser.isBedrock(identity) || geyserAllows;
    }

    private static Optional<CachedPunishment> get(ConcurrentHashMap<String, CachedPunishment> map,
                                                  String key, long epoch) {
        CachedPunishment punishment = map.get(key);
        if (punishment == null) {
            return Optional.empty();
        }
        if (punishment.expired(epoch)) {
            map.remove(key, punishment);
            return Optional.empty();
        }
        return Optional.of(punishment);
    }

    private static void putNewest(ConcurrentHashMap<String, CachedPunishment> map, CachedPunishment punishment) {
        map.merge(punishment.target(), punishment, (previous, incoming) ->
                previous.issuedAt() > incoming.issuedAt() ? previous : incoming);
    }

    private static void removeById(ConcurrentHashMap<String, CachedPunishment> map, UUID id) {
        map.entrySet().removeIf(entry -> entry.getValue().id().equals(id));
    }

    private static Optional<CachedPunishment> newest(Optional<CachedPunishment> first,
                                                     Optional<CachedPunishment> second) {
        if (first.isEmpty()) {
            return second;
        }
        if (second.isEmpty()) {
            return first;
        }
        return first.get().issuedAt() > second.get().issuedAt() ? first : second;
    }

    /**
     * Minimal per-entry representation: a UUID, an enum reference, a target
     * string and primitive longs instead of Instant/Duration objects.
     */
    private record CachedPunishment(UUID id, PunishmentType type, TargetType targetType, String target,
                                    long issuedAt, long durationSeconds, String reason,
                                    String operatorName, UUID operatorUuid, String origin) {

        static CachedPunishment from(Punishment punishment) {
            return new CachedPunishment(
                    punishment.id(),
                    punishment.type(),
                    punishment.targetType(),
                    punishment.target(),
                    punishment.issuedAt().getEpochSecond(),
                    punishment.isPermanent() ? -1 : punishment.duration().getSeconds(),
                    punishment.reason(),
                    punishment.operatorName(),
                    punishment.operatorUuid(),
                    punishment.origin());
        }

        boolean expired(long epoch) {
            return durationSeconds >= 0 && issuedAt + durationSeconds <= epoch;
        }

        long expiresAtEpochSecond() {
            return durationSeconds < 0 ? Long.MAX_VALUE : issuedAt + durationSeconds;
        }

        Punishment toPunishment() {
            return new Punishment(id, targetType, target, type, reason, operatorName, operatorUuid,
                    Instant.ofEpochSecond(issuedAt),
                    durationSeconds < 0 ? null : Duration.ofSeconds(durationSeconds),
                    true, origin);
        }
    }

    private static final class Snapshot {
        final ConcurrentHashMap<String, CachedPunishment> playerBans = new ConcurrentHashMap<>();
        final ConcurrentHashMap<String, CachedPunishment> ipBans = new ConcurrentHashMap<>();
        final ConcurrentHashMap<String, CachedPunishment> playerMutes = new ConcurrentHashMap<>();
        final ConcurrentHashMap<String, CachedPunishment> ipMutes = new ConcurrentHashMap<>();
        final ConcurrentHashMap<String, ConcurrentHashMap<UUID, Long>> warns = new ConcurrentHashMap<>();

        static Snapshot empty() {
            return new Snapshot();
        }

        static Snapshot from(List<Punishment> rows, long epoch) {
            Snapshot snapshot = new Snapshot();
            Instant now = Instant.ofEpochSecond(epoch);
            for (Punishment punishment : rows) {
                if (!punishment.active() || punishment.isExpired(now)) {
                    continue;
                }
                CachedPunishment compact = CachedPunishment.from(punishment);
                switch (punishment.type()) {
                    case BAN -> putNewest(snapshot.playerBans, compact);
                    case IPBAN -> putNewest(snapshot.ipBans, compact);
                    case MUTE -> putNewest(snapshot.playerMutes, compact);
                    case IPMUTE -> putNewest(snapshot.ipMutes, compact);
                    case WARN, IPWARN -> {
                        if (punishment.targetType() == TargetType.PLAYER) {
                            snapshot.warns.computeIfAbsent(punishment.target(),
                                    ignored -> new ConcurrentHashMap<>())
                                    .put(punishment.id(), compact.expiresAtEpochSecond());
                        }
                    }
                    default -> { /* kicks are history only */ }
                }
            }
            return snapshot;
        }
    }
}
