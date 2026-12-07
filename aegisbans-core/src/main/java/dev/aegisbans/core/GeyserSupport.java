package dev.aegisbans.core;

import java.util.UUID;

/**
 * Optional Geyser/Floodgate support.
 *
 * <p>When {@code geyser.enabled} is false (the default) nothing changes. When
 * enabled, Bedrock players are recognised (Floodgate name prefix, Floodgate
 * UUIDs, or the Floodgate API when it is on the classpath) and IP-ban/IP-mute
 * enforcement against them can be controlled separately, because connections
 * through Geyser often share the proxy's address unless Floodgate can recover
 * the real Bedrock address.
 */
public final class GeyserSupport {

    private static volatile GeyserSupport instance = disabled();

    private final boolean enabled;
    private final String usernamePrefix;
    private final boolean useFloodgateApi;
    private final boolean enforceIpBans;
    private final boolean enforceIpMutes;

    private GeyserSupport(boolean enabled, String usernamePrefix, boolean useFloodgateApi,
                          boolean enforceIpBans, boolean enforceIpMutes) {
        this.enabled = enabled;
        this.usernamePrefix = usernamePrefix == null ? "" : usernamePrefix;
        this.useFloodgateApi = useFloodgateApi;
        this.enforceIpBans = enforceIpBans;
        this.enforceIpMutes = enforceIpMutes;
    }

    public static GeyserSupport disabled() {
        return new GeyserSupport(false, ".", false, false, false);
    }

    public static GeyserSupport from(PluginConfig config) {
        boolean enabled = config.getBoolean("geyser.enabled", false);
        return new GeyserSupport(
                enabled,
                config.getString("geyser.username-prefix", "."),
                config.getBoolean("geyser.use-floodgate-api", true),
                config.getBoolean("geyser.enforce-ip-bans", false),
                config.getBoolean("geyser.enforce-ip-mutes", false));
    }

    /** Reloads process-wide settings from configuration. */
    public static void configure(PluginConfig config) {
        instance = from(config);
    }

    public static void reset() {
        instance = disabled();
    }

    public static GeyserSupport current() {
        return instance;
    }

    public boolean enabled() {
        return enabled;
    }

    public boolean enforceIpBans() {
        return enforceIpBans;
    }

    public boolean enforceIpMutes() {
        return enforceIpMutes;
    }

    public boolean useFloodgateApi() {
        return useFloodgateApi;
    }

    public String usernamePrefix() {
        return usernamePrefix;
    }

    /** Bedrock player according to name prefix, UUID shape, or Floodgate. */
    public boolean isBedrock(dev.aegisbans.api.PlayerIdentity identity) {
        if (!enabled || identity == null) {
            return false;
        }
        return isBedrockName(identity.name()) || isBedrockUuid(identity.uuid());
    }

    public boolean isBedrockName(String name) {
        return !usernamePrefix.isEmpty() && name != null && name.startsWith(usernamePrefix);
    }

    public boolean isBedrockUuid(UUID uuid) {
        if (uuid == null) {
            return false;
        }
        if (uuid.getMostSignificantBits() == 0) {
            return true; // Floodgate allocates XUID-backed UUIDs with the high bits clear
        }
        return enabled && useFloodgateApi && FloodgateBridge.isFloodgatePlayer(uuid);
    }

    /** Real Bedrock address if Floodgate can recover it; otherwise {@code fallbackIp}. */
    public String correctRemoteAddress(UUID uuid, String fallbackIp) {
        if (!enabled || !useFloodgateApi || uuid == null) {
            return fallbackIp;
        }
        return FloodgateBridge.correctRemoteAddress(uuid, fallbackIp);
    }
}
