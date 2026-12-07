package dev.aegisbans.core.storage;

import dev.aegisbans.api.Punishment;
import dev.aegisbans.api.PunishmentType;
import dev.aegisbans.api.PlayerIdentity;
import dev.aegisbans.api.TargetType;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Thread-safe, non-persistent backend used for tests and quick demos. */
public final class MemoryPunishmentStorage implements PunishmentStorage {

    private final Map<UUID, Punishment> punishments = new ConcurrentHashMap<>();
    private final Map<UUID, PlayerIdentity> identitiesByUuid = new ConcurrentHashMap<>();
    private final Map<String, PlayerIdentity> identitiesByName = new ConcurrentHashMap<>();
    private final Map<UUID, String> languages = new ConcurrentHashMap<>();

    @Override
    public void add(Punishment punishment) {
        punishments.put(punishment.id(), punishment);
    }

    @Override
    public Optional<Punishment> findById(UUID id) {
        return Optional.ofNullable(punishments.get(id));
    }

    @Override
    public boolean deactivate(UUID id) {
        Punishment current = punishments.get(id);
        if (current == null || !current.active()) {
            return false;
        }
        punishments.put(id, current.deactivated());
        return true;
    }

    @Override
    public int deactivate(PunishmentType type, TargetType targetType, String target) {
        int count = 0;
        for (Punishment punishment : punishments.values()) {
            if (punishment.active() && punishment.type() == type
                    && punishment.targetType() == targetType && punishment.target().equals(target)) {
                punishments.put(punishment.id(), punishment.deactivated());
                count++;
            }
        }
        return count;
    }

    @Override
    public List<Punishment> active(TargetType targetType, String target, PunishmentType type) {
        return punishments.values().stream()
                .filter(Punishment::active)
                .filter(p -> p.targetType() == targetType && p.target().equals(target) && p.type() == type)
                .sorted(Comparator.comparing(Punishment::issuedAt).reversed())
                .toList();
    }

    @Override
    public List<Punishment> activeByType(PunishmentType type, int limit, int offset) {
        return punishments.values().stream()
                .filter(Punishment::active)
                .filter(p -> p.type() == type)
                .sorted(Comparator.comparing(Punishment::issuedAt).reversed())
                .skip(offset)
                .limit(limit)
                .toList();
    }

    @Override
    public List<Punishment> activeByTypes(Collection<PunishmentType> types, int limit) {
        return punishments.values().stream()
                .filter(Punishment::active)
                .filter(punishment -> types.contains(punishment.type()))
                .sorted(Comparator.comparing(Punishment::issuedAt).reversed())
                .limit(limit)
                .toList();
    }

    @Override
    public List<Punishment> history(TargetType targetType, String target) {
        return punishments.values().stream()
                .filter(p -> p.targetType() == targetType && p.target().equals(target))
                .sorted(Comparator.comparing(Punishment::issuedAt).reversed())
                .toList();
    }

    @Override
    public List<Punishment> byOperatorName(String operatorName) {
        return punishments.values().stream()
                .filter(p -> p.operatorName().equalsIgnoreCase(operatorName))
                .sorted(Comparator.comparing(Punishment::issuedAt).reversed())
                .toList();
    }

    @Override
    public void recordIdentity(UUID uuid, String name, String ip) {
        PlayerIdentity previous = identitiesByUuid.get(uuid);
        String effectiveIp = ip == null && previous != null ? previous.ip() : ip;
        PlayerIdentity identity = new PlayerIdentity(name, uuid, effectiveIp);
        identitiesByUuid.put(uuid, identity);
        String nameKey = name.toLowerCase(Locale.ROOT);
        if (previous != null && previous.name() != null) {
            String oldNameKey = previous.name().toLowerCase(Locale.ROOT);
            if (!oldNameKey.equals(nameKey)) {
                identitiesByName.remove(oldNameKey);
            }
        }
        identitiesByName.put(nameKey, identity);
    }

    @Override
    public Optional<PlayerIdentity> identityByName(String name) {
        return Optional.ofNullable(identitiesByName.get(name.toLowerCase(Locale.ROOT)));
    }

    @Override
    public Optional<PlayerIdentity> identityByUuid(UUID uuid) {
        return Optional.ofNullable(identitiesByUuid.get(uuid));
    }

    @Override
    public Optional<String> lastIp(UUID uuid) {
        PlayerIdentity identity = identitiesByUuid.get(uuid);
        return identity == null ? Optional.empty() : Optional.ofNullable(identity.ip());
    }

    @Override
    public List<PlayerIdentity> alts(String ip) {
        if (ip == null) {
            return List.of();
        }
        return new ArrayList<>(identitiesByUuid.values()).stream()
                .filter(identity -> ip.equals(identity.ip()))
                .sorted(Comparator.comparing(PlayerIdentity::name))
                .toList();
    }

    @Override
    public int purgeExpired() {
        Instant now = Instant.now();
        int removed = 0;
        for (Punishment punishment : punishments.values()) {
            if (punishment.active() && punishment.isExpired(now)) {
                punishments.put(punishment.id(), punishment.deactivated());
                removed++;
            }
        }
        return removed;
    }

    @Override
    public void setLanguage(UUID uuid, String language) {
        languages.put(uuid, language);
    }

    @Override
    public Optional<String> language(UUID uuid) {
        return Optional.ofNullable(languages.get(uuid));
    }

    @Override
    public void close() {
        // nothing to release
    }
}
