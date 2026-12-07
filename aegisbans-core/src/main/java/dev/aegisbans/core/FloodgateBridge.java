package dev.aegisbans.core;

import java.lang.reflect.Method;
import java.util.UUID;

/**
 * Reflective, no-hard-dependency bridge to Floodgate's API.
 *
 * <p>Floodgate ships under {@code org.geysermc.floodgate}; when it isn't on the
 * classpath every call simply returns the fallback. Only loaded on demand.
 */
public final class FloodgateBridge {

    private static final String API_CLASS = "org.geysermc.floodgate.api.FloodgateApi";

    private FloodgateBridge() {
    }

    public static boolean available() {
        try {
            Class.forName(API_CLASS);
            return true;
        } catch (ClassNotFoundException | LinkageError ignored) {
            return false;
        }
    }

    public static boolean isFloodgatePlayer(UUID uuid) {
        try {
            Object api = api();
            if (api == null) {
                return false;
            }
            Method method = api.getClass().getMethod("isFloodgatePlayer", UUID.class);
            Object result = method.invoke(api, uuid);
            return result instanceof Boolean bool && bool;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return false;
        }
    }

    /** Real Bedrock address when Floodgate knows it. */
    public static String correctRemoteAddress(UUID uuid, String fallbackIp) {
        try {
            Object player = player(uuid);
            if (player == null) {
                return fallbackIp;
            }
            // Floodgate exposes getCorrectRemoteAddress(); fall back gracefully.
            Method correct = findMethod(player.getClass(), "getCorrectRemoteAddress");
            if (correct == null) {
                return fallbackIp;
            }
            Object address = correct.invoke(player);
            if (address == null) {
                return fallbackIp;
            }
            // May be an InetSocketAddress, an InetAddress, or a String depending on version.
            Class<?> addressClass = address.getClass();
            try {
                Method getAddress = addressClass.getMethod("getAddress");
                Object inet = getAddress.invoke(address);
                if (inet != null) {
                    Method getHostAddress = inet.getClass().getMethod("getHostAddress");
                    Object host = getHostAddress.invoke(inet);
                    if (host instanceof String hostString && !hostString.isBlank()) {
                        return hostString;
                    }
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) { /* try simpler */ }
            try {
                Method getHostAddress = addressClass.getMethod("getHostAddress");
                Object host = getHostAddress.invoke(address);
                if (host instanceof String hostString && !hostString.isBlank()) {
                    return hostString;
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) { /* fall back */ }
            if (address instanceof String addressString && !addressString.isBlank()) {
                return addressString;
            }
            return fallbackIp;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return fallbackIp;
        }
    }

    /** Bedrock username Floodgate knows, or null. */
    public static String bedrockUsername(UUID uuid) {
        try {
            Object player = player(uuid);
            if (player == null) {
                return null;
            }
            Method name = findMethod(player.getClass(), "getUsername");
            Object value = name == null ? null : name.invoke(player);
            return value instanceof String string ? string : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    /** Bedrock XUID Floodgate knows, or null. */
    public static String xuid(UUID uuid) {
        try {
            Object player = player(uuid);
            if (player == null) {
                return null;
            }
            Method method = findMethod(player.getClass(), "getXuid");
            Object value = method == null ? null : method.invoke(player);
            return value instanceof String string ? string : null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
            return null;
        }
    }

    private static Object player(UUID uuid) throws ReflectiveOperationException {
        Object api = api();
        if (api == null) {
            return null;
        }
        Method getPlayer = api.getClass().getMethod("getPlayer", UUID.class);
        return getPlayer.invoke(api, uuid);
    }

    private static Object api() throws ReflectiveOperationException {
        Class<?> apiClass = Class.forName(API_CLASS);
        Method getInstance = apiClass.getMethod("getInstance");
        return getInstance.invoke(null);
    }

    private static Method findMethod(Class<?> type, String name) {
        for (Class<?> cursor = type; cursor != null; cursor = cursor.getSuperclass()) {
            try {
                return cursor.getMethod(name);
            } catch (NoSuchMethodException ignored) { /* interface scan */ }
            for (Class<?> iface : type.getInterfaces()) {
                try {
                    return iface.getMethod(name);
                } catch (NoSuchMethodException ignored) { /* keep looking */ }
            }
        }
        try {
            return type.getMethod(name);
        } catch (NoSuchMethodException ignored) {
            return null;
        }
    }
}
