package dev.aegisbans.api;

import java.time.Instant;

/** Fired after a punishment has been stored. */
public record PunishmentCreatedEvent(Punishment punishment, Instant timestamp) implements AegisEvent {

    public PunishmentCreatedEvent(Punishment punishment) {
        this(punishment, Instant.now());
    }
}
