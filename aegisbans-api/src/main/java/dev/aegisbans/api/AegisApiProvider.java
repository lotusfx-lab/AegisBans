package dev.aegisbans.api;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Process-wide holder for the running API instance, so plugins never need a
 * hard dependency on the AegisBans plugin class.
 *
 * <p>On Bukkit/Paper the API is also registered in the services manager:
 * {@code Bukkit.getServicesManager().load(AegisApi.class)}.
 */
public final class AegisApiProvider {

    private static final AtomicReference<AegisApi> INSTANCE = new AtomicReference<>();

    private AegisApiProvider() {
    }

    /** The API if AegisBans is enabled, otherwise empty. */
    public static Optional<AegisApi> api() {
        return Optional.ofNullable(INSTANCE.get());
    }

    /** The API, or an exception when AegisBans is not installed or not enabled. */
    public static AegisApi require() {
        AegisApi api = INSTANCE.get();
        if (api == null) {
            throw new IllegalStateException("AegisBans is not installed or not enabled");
        }
        return api;
    }

    /** Internal: called by the platform plugin when it enables. */
    public static void register(AegisApi api) {
        java.util.Objects.requireNonNull(api, "api");
        INSTANCE.set(api);
    }

    /** Internal: called by the platform plugin when it disables. */
    public static void unregister(AegisApi api) {
        INSTANCE.compareAndSet(api, null);
    }
}
