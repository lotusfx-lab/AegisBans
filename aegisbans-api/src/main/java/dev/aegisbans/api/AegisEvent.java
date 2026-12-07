package dev.aegisbans.api;

import java.time.Instant;

/** Marker for events published through {@link AegisApi#subscribe}. */
public interface AegisEvent {

    Instant timestamp();
}
