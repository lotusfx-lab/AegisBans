package dev.aegisbans.api;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** An immutable punishment record. A null duration means permanent. */
public final class Punishment {

    private final UUID id;
    private final TargetType targetType;
    private final String target;
    private final PunishmentType type;
    private final String reason;
    private final String operatorName;
    private final UUID operatorUuid;
    private final Instant issuedAt;
    private final Duration duration;
    private final boolean active;
    private final String origin;

    public Punishment(UUID id, TargetType targetType, String target, PunishmentType type,
                      String reason, String operatorName, UUID operatorUuid, Instant issuedAt,
                      Duration duration, boolean active, String origin) {
        this.id = Objects.requireNonNull(id, "id");
        this.targetType = Objects.requireNonNull(targetType, "targetType");
        this.target = Objects.requireNonNull(target, "target");
        this.type = Objects.requireNonNull(type, "type");
        this.reason = reason == null ? "No reason given" : reason;
        this.operatorName = operatorName == null ? "CONSOLE" : operatorName;
        this.operatorUuid = operatorUuid;
        this.issuedAt = Objects.requireNonNull(issuedAt, "issuedAt");
        this.duration = duration;
        this.active = active;
        this.origin = origin == null ? "unknown" : origin;
    }

    public UUID id() {
        return id;
    }

    public TargetType targetType() {
        return targetType;
    }

    public String target() {
        return target;
    }

    public PunishmentType type() {
        return type;
    }

    public String reason() {
        return reason;
    }

    public String operatorName() {
        return operatorName;
    }

    public UUID operatorUuid() {
        return operatorUuid;
    }

    public Instant issuedAt() {
        return issuedAt;
    }

    public Duration duration() {
        return duration;
    }

    public boolean active() {
        return active;
    }

    public String origin() {
        return origin;
    }

    public boolean isPermanent() {
        // Kicks are instantaneous, not permanent; permanence only applies to punishments.
        return !type.isKick() && duration == null;
    }

    public Instant expiresAt() {
        return isPermanent() ? null : issuedAt.plus(duration);
    }

    public boolean isExpired(Instant now) {
        Instant expires = expiresAt();
        return expires != null && !expires.isAfter(now);
    }

    public Punishment deactivated() {
        return new Punishment(id, targetType, target, type, reason, operatorName, operatorUuid,
                issuedAt, duration, false, origin);
    }
}
