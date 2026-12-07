package dev.aegisbans.api;

import java.time.Instant;
import java.util.UUID;

/**
 * Fired after punishments were revoked. {@code id} is set for single revocations;
 * bulk revocations fill {@code type}, {@code targetType} and {@code target} instead.
 */
public record PunishmentRevokedEvent(UUID id, PunishmentType type, TargetType targetType,
                                     String target, Instant timestamp) implements AegisEvent {

    public PunishmentRevokedEvent(UUID id) {
        this(id, null, null, null, Instant.now());
    }

    /** Details known about a revoked punishment. */
    public static PunishmentRevokedEvent revoked(Punishment punishment) {
        return new PunishmentRevokedEvent(punishment.id(), punishment.type(), punishment.targetType(),
                punishment.target(), Instant.now());
    }

    public PunishmentRevokedEvent(PunishmentType type, TargetType targetType, String target) {
        this(null, type, targetType, target, Instant.now());
    }
}
