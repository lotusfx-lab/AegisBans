package dev.aegisbans.core;

import dev.aegisbans.api.PunishmentType;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/**
 * Automatic extra punishment when a player reaches a warning count.
 * Configured in {@code config.yml}:
 *
 * <pre>
 * warn-escalation:
 *   3: 'mute 1d Repeated warnings'
 *   5: 'ban perm Repeated warnings'
 * </pre>
 */
public final class WarnEscalation {

    private final Map<Integer, Action> actions;

    public WarnEscalation(Map<String, Object> section) {
        Map<Integer, Action> parsed = new TreeMap<>();
        if (section != null) {
            for (Map.Entry<String, Object> entry : section.entrySet()) {
                String countKey = String.valueOf(entry.getKey()).trim();
                String actionSource;
                try {
                    int count = Integer.parseInt(countKey);
                    if (count <= 0) {
                        throw new IllegalArgumentException(
                                "warn-escalation count must be positive: " + countKey);
                    }
                    if (entry.getValue() == null || String.valueOf(entry.getValue()).isBlank()) {
                        throw new IllegalArgumentException(
                                "warn-escalation '" + countKey + "' has no action");
                    }
                    actionSource = String.valueOf(entry.getValue());
                    Action action = parseAction(actionSource, countKey);
                    parsed.put(count, action);
                } catch (NumberFormatException exception) {
                    throw new IllegalArgumentException(
                            "warn-escalation key must be a number, got: " + countKey, exception);
                }
            }
        }
        this.actions = Map.copyOf(parsed);
    }

    public Optional<Action> actionFor(int warnCount) {
        return Optional.ofNullable(actions.get(warnCount));
    }

    public Map<Integer, Action> actions() {
        return actions;
    }

    /** Valid punishment types an escalation may apply. */
    private static final java.util.Set<PunishmentType> ESCALATABLE = java.util.Set.of(
            PunishmentType.BAN, PunishmentType.IPBAN, PunishmentType.MUTE,
            PunishmentType.IPMUTE, PunishmentType.WARN, PunishmentType.IPWARN);

    /** Parses {@code "<type> <duration> <reason>"} or throws a descriptive error. */
    private static Action parseAction(String raw, String countKey) {
        String[] parts = raw.trim().split("\\s+", 3);
        if (parts.length < 2) {
            throw new IllegalArgumentException(
                    "warn-escalation '" + countKey + "' action needs type + duration");
        }
        Optional<PunishmentType> type = PunishmentType.fromId(parts[0]);
        if (type.isEmpty() || !ESCALATABLE.contains(type.get())) {
            throw new IllegalArgumentException(
                    "warn-escalation '" + countKey + "' unknown/unsupported type: " + parts[0]);
        }
        Duration duration;
        if (parts[1].equalsIgnoreCase("perm") || parts[1].equalsIgnoreCase("permanent")) {
            duration = null;
        } else {
            duration = DurationParser.parse(parts[1]); // throws IllegalArgumentException
            if (duration != null && (duration.isZero() || duration.isNegative())) {
                throw new IllegalArgumentException(
                        "warn-escalation '" + countKey + "' duration must be positive");
            }
        }
        String reason = parts.length > 2 ? parts[2] : "Repeated warnings";
        return new Action(type.get(), duration, reason);
    }

    public record Action(PunishmentType type, Duration duration, String reason) {
    }
}
