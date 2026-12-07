package dev.aegisbans.api;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Public entry point for other plugins.
 *
 * <p>Obtain an instance with {@link AegisApiProvider#require()} on Bukkit/Paper
 * (also available through the services manager) or on Velocity.
 *
 * <p>All methods are thread-safe. Database work happens synchronously on the
 * calling thread, so avoid calling from the main server thread when you can.
 */
public interface AegisApi {

    /** The running AegisBans version, e.g. {@code 1.0.0}. */
    String version();

    /** Applies a punishment and returns the stored record. */
    Punishment punish(PunishmentRequest request);

    /** Revokes a specific punishment by id. Returns false when it was already inactive. */
    boolean undo(UUID id);

    /** Revokes every active punishment of one type for a target. Returns the number revoked. */
    int undo(PunishmentType type, TargetType targetType, String target);

    /** The newest active ban affecting this player or their IP, if any. */
    default Optional<Punishment> activeBan(PlayerIdentity identity) {
        return activeBan(identity, Instant.now());
    }

    Optional<Punishment> activeBan(PlayerIdentity identity, Instant now);

    /** The newest active mute affecting this player or their IP, if any. */
    default Optional<Punishment> activeMute(PlayerIdentity identity) {
        return activeMute(identity, Instant.now());
    }

    Optional<Punishment> activeMute(PlayerIdentity identity, Instant now);

    /** Number of active, non-expired warnings for this player. */
    default int activeWarnCount(PlayerIdentity identity) {
        return activeWarnCount(identity, Instant.now());
    }

    int activeWarnCount(PlayerIdentity identity, Instant now);

    /** Punishment history for a player UUID or IP, newest first. */
    List<Punishment> history(TargetType targetType, String target);

    /** Known accounts sharing an IP address. */
    List<PlayerIdentity> alts(String ip);

    /** A player's saved language preference, if any. */
    Optional<String> language(UUID playerUuid);

    /** Saves a language preference such as {@code es} or {@code pt_BR}. */
    void setLanguage(UUID playerUuid, String locale);

    /** Listens for API events. Close the returned subscription to stop listening. */
    <T extends AegisEvent> AegisSubscription subscribe(Class<T> eventType, Consumer<T> listener);
}
