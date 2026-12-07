package dev.aegisbans.core.storage;

import dev.aegisbans.api.Punishment;
import dev.aegisbans.api.PunishmentType;
import dev.aegisbans.api.PlayerIdentity;
import dev.aegisbans.api.TargetType;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** Storage contract shared by the in-memory and SQL backends. */
public interface PunishmentStorage extends AutoCloseable {

    void add(Punishment punishment);

    boolean deactivate(UUID id);

    /** A single punishment by id, whether active or not. */
    Optional<Punishment> findById(UUID id);

    int deactivate(PunishmentType type, TargetType targetType, String target);

    List<Punishment> active(TargetType targetType, String target, PunishmentType type);

    List<Punishment> activeByType(PunishmentType type, int limit, int offset);

    /** Single query returning all active rows of the given types, newest first. */
    List<Punishment> activeByTypes(Collection<PunishmentType> types, int limit);

    List<Punishment> history(TargetType targetType, String target);

    List<Punishment> byOperatorName(String operatorName);

    void recordIdentity(UUID uuid, String name, String ip);

    Optional<PlayerIdentity> identityByName(String name);

    Optional<PlayerIdentity> identityByUuid(UUID uuid);

    Optional<String> lastIp(UUID uuid);

    List<PlayerIdentity> alts(String ip);

    /** Marks expired punishments inactive. Returns rows affected. */
    int purgeExpired();

    void setLanguage(UUID uuid, String language);

    Optional<String> language(UUID uuid);

    @Override
    void close();
}
