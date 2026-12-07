package dev.aegisbans.core;

import dev.aegisbans.api.PlayerIdentity;
import dev.aegisbans.api.Punishment;
import dev.aegisbans.api.PunishmentCreatedEvent;
import dev.aegisbans.api.PunishmentRequest;
import dev.aegisbans.api.PunishmentRevokedEvent;
import dev.aegisbans.api.PunishmentType;
import dev.aegisbans.api.TargetType;
import dev.aegisbans.core.api.EventBus;
import dev.aegisbans.core.storage.PunishmentStorage;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** Shared business logic: creation, lookup and removal of punishments. */
public final class PunishmentService {

    private final PunishmentStorage storage;
    private final PunishmentCache cache;
    private final EventBus events;
    private final Map<PunishmentType, Duration> defaultDurations = new EnumMap<>(PunishmentType.class);

    public PunishmentService(PunishmentStorage storage, PluginConfig config, PunishmentCache cache,
                             EventBus events) {
        this.storage = storage;
        this.cache = cache;
        this.events = events;
        for (PunishmentType type : PunishmentType.values()) {
            if (!type.isKick()) {
                defaultDurations.put(type, parseDefault(config, type));
            }
        }
    }

    public PunishmentStorage storage() {
        return storage;
    }

    public Punishment punish(PunishmentRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("request must not be null");
        }
        PunishmentType type = request.type();
        TargetType targetType = request.targetType();
        if (type == null) {
            throw new IllegalArgumentException("type must not be null");
        }
        if (targetType == null) {
            throw new IllegalArgumentException("targetType must not be null");
        }
        boolean ipExpected = type.isIp();
        TargetType requiredType = ipExpected ? TargetType.IP : TargetType.PLAYER;
        if (targetType != requiredType) {
            throw new IllegalArgumentException(type + " requires " + requiredType + " target, got " + targetType);
        }

        String target = request.target();
        if (target == null || target.isBlank()) {
            throw new IllegalArgumentException("target must not be blank");
        }
        target = target.trim();
        if (targetType == TargetType.IP) {
            if (!NetUtil.isIp(target)) {
                throw new IllegalArgumentException("Invalid IP target: " + target);
            }
            target = NetUtil.normalizeIp(target);
        }

        Duration duration = request.duration();
        if (duration != null) {
            if (duration.isNegative() || duration.isZero()) {
                throw new IllegalArgumentException("duration must be positive or permanent (null)");
            }
            // Storage keeps whole-second precision; truncate rather than silently misread.
            duration = Duration.ofSeconds(duration.getSeconds());
            if (duration.isZero()) {
                throw new IllegalArgumentException("duration must be at least one second or permanent");
            }
        }

        Instant issuedAt = Instant.ofEpochSecond(Instant.now().getEpochSecond());
        if (duration != null) {
            try {
                issuedAt.plus(duration); // overflow check
            } catch (ArithmeticException | java.time.DateTimeException exception) {
                throw new IllegalArgumentException("duration too large", exception);
            }
        }

        String reason = request.reason();
        if (reason == null || reason.isBlank()) {
            reason = "No reason given";
        } else if (reason.length() > 512) {
            reason = reason.substring(0, 512); // bound to DB column width
        }

        Punishment punishment = new Punishment(
                UUID.randomUUID(),
                targetType,
                target,
                type,
                reason,
                truncate(request.operatorName(), 64),
                request.operatorUuid(),
                issuedAt,
                duration,
                true,
                truncate(request.origin(), 64));
        try {
            storage.add(punishment);
        } catch (RuntimeException exception) {
            throw exception;
        }
        try {
            cache.onPunish(punishment);
        } catch (RuntimeException exception) {
            // Never leave an active DB row the cache/expiry path can't read.
            try {
                storage.deactivate(punishment.id());
            } catch (RuntimeException ignored) { /* original failure wins */ }
            throw exception;
        }
        events.publish(new PunishmentCreatedEvent(punishment));
        return punishment;
    }

    private static String truncate(String value, int max) {
        if (value == null || value.length() <= max) {
            return value;
        }
        return value.substring(0, max);
    }

    /** Lock-free cache lookup: no database round-trip on join, chat or placeholder requests. */
    public Optional<Punishment> activeBan(PlayerIdentity identity, Instant now) {
        return cache.activeBan(identity, now);
    }

    public Optional<Punishment> activeMute(PlayerIdentity identity, Instant now) {
        return cache.activeMute(identity, now);
    }

    public int activeWarnCount(PlayerIdentity identity, Instant now) {
        return cache.activeWarnCount(identity, now);
    }

    public List<Punishment> history(TargetType targetType, String target) {
        if (targetType == null || target == null) {
            return List.of();
        }
        String key = target.trim();
        if (targetType == TargetType.IP) {
            key = NetUtil.normalizeIp(key);
        }
        return storage.history(targetType, key);
    }

    public boolean undo(UUID id) {
        java.util.Optional<Punishment> existing = storage.findById(id);
        boolean removed = storage.deactivate(id);
        if (removed) {
            cache.onUndo(id);
            if (existing.isPresent()) {
                events.publish(PunishmentRevokedEvent.revoked(existing.get()));
            } else {
                events.publish(new PunishmentRevokedEvent(id));
            }
        }
        return removed;
    }

    public int undo(PunishmentType type, TargetType targetType, String target) {
        if (target == null) {
            return 0;
        }
        String key = target.trim();
        if (targetType == TargetType.IP) {
            key = NetUtil.normalizeIp(key);
        }
        int removed = storage.deactivate(type, targetType, key);
        if (removed > 0) {
            cache.onUndo(type, targetType, key);
            events.publish(new PunishmentRevokedEvent(type, targetType, key));
        }
        return removed;
    }

    /** Parsed once at startup instead of on every command invocation. */
    public Duration defaultDuration(PunishmentType type) {
        return defaultDurations.getOrDefault(type, null);
    }

    private static Duration parseDefault(PluginConfig config, PunishmentType type) {
        String path = "settings.default-" + type.id() + "-duration";
        String raw = config.getString(path, type.isWarn() ? "30d" : "perm");
        try {
            return DurationParser.parse(raw);
        } catch (IllegalArgumentException ignored) {
            return type.isWarn() ? Duration.ofDays(30) : null;
        }
    }
}
