package dev.aegisbans.api;

import java.time.Duration;
import java.util.UUID;

/** Parameters for creating a punishment. Null duration means permanent. */
public record PunishmentRequest(
        PunishmentType type,
        TargetType targetType,
        String target,
        String reason,
        Duration duration,
        String operatorName,
        UUID operatorUuid,
        String origin) {
}
