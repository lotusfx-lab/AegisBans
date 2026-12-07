package dev.aegisbans.core;

import dev.aegisbans.core.storage.PunishmentStorage;
import dev.aegisbans.core.util.TtlCache;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import dev.aegisbans.api.PlayerIdentity;

/** Cached name/UUID/IP lookups. Written on join, read on every command and check. */
public final class IdentityService {

    private final PunishmentStorage storage;
    private final int maxEntries;
    private final Object evictionLock = new Object();
    private final ConcurrentHashMap<UUID, PlayerIdentity> byUuid = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, UUID> nameToUuid = new ConcurrentHashMap<>();
    /** Short-lived negative caches: unknown names/IPs do not re-query the DB every time. */
    private final TtlCache<String, Optional<PlayerIdentity>> nameLookups = new TtlCache<>(30_000, 1000);
    private final TtlCache<UUID, Optional<String>> ipLookups = new TtlCache<>(30_000, 1000);
    /** Language preferences re-check the database periodically (multi-instance). */
    private final TtlCache<UUID, Optional<String>> languages = new TtlCache<>(30_000, 1000);

    public IdentityService(PunishmentStorage storage) {
        this(storage, 5000);
    }

    public IdentityService(PunishmentStorage storage, int maxEntries) {
        this.storage = storage;
        this.maxEntries = Math.max(100, maxEntries);
    }

    public void record(UUID uuid, String name, String ip) {
        if (uuid == null || name == null) {
            return;
        }
        PlayerIdentity existing = byUuid.get(uuid);
        String effectiveIp = ip;
        if (effectiveIp == null && existing != null) {
            effectiveIp = existing.ip(); // a fresh session must not erase a known address
        }
        if (effectiveIp != null) {
            effectiveIp = NetUtil.normalizeIp(effectiveIp);
        }
        PlayerIdentity identity = new PlayerIdentity(name, uuid, effectiveIp);
        // Persistence first; only update in-memory caches once the DB accepted it.
        storage.recordIdentity(uuid, name, effectiveIp);
        byUuid.put(uuid, identity);
        String nameKey = normalize(name);
        // Drop stale aliases when a player renames or frees an old name.
        if (existing != null && existing.name() != null) {
            String oldNameKey = normalize(existing.name());
            if (!oldNameKey.equals(nameKey)) {
                nameToUuid.remove(oldNameKey, uuid);
                nameLookups.invalidate(oldNameKey);
            }
        }
        nameToUuid.put(nameKey, uuid);
        nameLookups.invalidate(nameKey);
        ipLookups.invalidate(uuid);
        evictIfNeeded();
    }

    public Optional<PlayerIdentity> byName(String name) {
        if (name == null) {
            return Optional.empty();
        }
        UUID uuid = nameToUuid.get(normalize(name));
        if (uuid != null) {
            PlayerIdentity cached = byUuid.get(uuid);
            if (cached != null) {
                return Optional.of(cached);
            }
        }
        return nameLookups.get(normalize(name), key -> {
            Optional<PlayerIdentity> found = storage.identityByName(name);
            found.ifPresent(this::cache);
            return found;
        });
    }

    public Optional<PlayerIdentity> byUuid(UUID uuid) {
        if (uuid == null) {
            return Optional.empty();
        }
        PlayerIdentity cached = byUuid.get(uuid);
        if (cached != null) {
            return Optional.of(cached);
        }
        Optional<PlayerIdentity> stored = storage.identityByUuid(uuid);
        stored.ifPresent(this::cache);
        return stored;
    }

    public Optional<String> lastIp(UUID uuid) {
        if (uuid == null) {
            return Optional.empty();
        }
        PlayerIdentity cached = byUuid.get(uuid);
        if (cached != null && cached.ip() != null) {
            return Optional.of(cached.ip());
        }
        return ipLookups.get(uuid, key -> {
            Optional<String> ip = storage.lastIp(key);
            ip.ifPresent(value -> {
                PlayerIdentity identity = cached == null
                        ? new PlayerIdentity(null, key, value) : cached.withIp(value);
                byUuid.put(key, identity);
            });
            return ip;
        });
    }

    public List<PlayerIdentity> alts(String ip) {
        return storage.alts(ip == null ? null : NetUtil.normalizeIp(ip));
    }

    public Optional<String> language(UUID uuid) {
        if (uuid == null) {
            return Optional.empty();
        }
        return languages.get(uuid, key -> storage.language(key));
    }

    public void setLanguage(UUID uuid, String locale) {
        if (uuid == null) {
            return;
        }
        storage.setLanguage(uuid, locale);
        languages.invalidate(uuid); // next read reloads what was persisted
    }

    private void cache(PlayerIdentity identity) {
        byUuid.put(identity.uuid(), identity);
        nameToUuid.put(normalize(identity.name()), identity.uuid());
        evictIfNeeded();
    }

    /** Hard heap cap: drops half of the oldest-arbitrary entries when the limit is hit. */
    private void evictIfNeeded() {
        if (byUuid.size() <= maxEntries) {
            return;
        }
        synchronized (evictionLock) {
            int toRemove = Math.max(1, byUuid.size() / 2);
            var iterator = byUuid.entrySet().iterator();
            while (iterator.hasNext() && toRemove-- > 0) {
                var entry = iterator.next();
                iterator.remove();
                PlayerIdentity identity = entry.getValue();
                if (identity.name() != null) {
                    nameToUuid.remove(normalize(identity.name()), entry.getKey());
                }
                languages.invalidate(entry.getKey());
            }
        }
    }

    private static String normalize(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    /** Visible for the memory-cap test. */
    int cachedIdentities() {
        return byUuid.size();
    }
}
