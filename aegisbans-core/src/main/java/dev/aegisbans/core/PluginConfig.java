package dev.aegisbans.core;

import org.yaml.snakeyaml.Yaml;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Tiny YAML-backed config with dotted-path lookups and defaults merged in. */
public final class PluginConfig {

    private final Map<String, Object> values;

    public PluginConfig(Path file, InputStream defaultStream) throws IOException {
        byte[] defaultsBytes = readAll(defaultStream);
        if (!Files.exists(file)) {
            Files.createDirectories(file.getParent());
            Files.write(file, defaultsBytes);
        }
        Map<String, Object> defaults = parse(defaultsBytes);
        Map<String, Object> user = parse(Files.readAllBytes(file));
        this.values = Collections.unmodifiableMap(deepMerge(defaults, user));
    }

    public String getString(String path, String fallback) {
        Object value = get(path);
        return value == null ? fallback : String.valueOf(value);
    }

    public int getInt(String path, int fallback) {
        Object value = get(path);
        if (value instanceof Number number) {
            return number.intValue();
        }
        try {
            return value == null ? fallback : Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    public boolean getBoolean(String path, boolean fallback) {
        Object value = get(path);
        return value instanceof Boolean bool ? bool : fallback;
    }

    /** A YAML mapping at the given path, or an empty map. */
    public Map<String, Object> getSection(String path) {
        Object value = get(path);
        if (!(value instanceof Map<?, ?> map)) {
            return Map.of();
        }
        Map<String, Object> result = new java.util.LinkedHashMap<>();
        map.forEach((key, entry) -> result.put(String.valueOf(key), entry));
        return result;
    }

    public List<String> getStringList(String path, List<String> fallback) {
        Object value = get(path);
        if (!(value instanceof List<?> list)) {
            return fallback;
        }
        List<String> result = new ArrayList<>();
        for (Object entry : list) {
            result.add(String.valueOf(entry));
        }
        return result;
    }

    /** Recursive merge: user keys override, but unset nested defaults are kept. */
    @SuppressWarnings("unchecked")
    private static Map<String, Object> deepMerge(Map<String, Object> base, Map<String, Object> overlay) {
        Map<String, Object> result = new HashMap<>(base);
        for (Map.Entry<String, Object> entry : overlay.entrySet()) {
            Object key = entry.getKey();
            Object value = entry.getValue();
            if (value == null) {
                continue; // YAML `key:` falls back to defaults instead of overwriting with null
            }
            Object existing = result.get(key);
            if (existing instanceof Map<?, ?> existingMap && value instanceof Map<?, ?> valueMap) {
                result.put(String.valueOf(key), deepMerge(
                        (Map<String, Object>) existingMap, (Map<String, Object>) valueMap));
            } else {
                result.put(String.valueOf(key), value);
            }
        }
        return result;
    }

    /** Dotted-path lookup without regex splitting (this runs on many hot paths). */
    private Object get(String path) {
        Object current = values;
        int from = 0;
        while (true) {
            int dot = path.indexOf('.', from);
            String part = dot < 0 ? path.substring(from) : path.substring(from, dot);
            if (!(current instanceof Map<?, ?> map)) {
                return null;
            }
            current = map.get(part);
            if (dot < 0) {
                return current;
            }
            from = dot + 1;
        }
    }

    private static Map<String, Object> parse(byte[] bytes) {
        Yaml yaml = new Yaml();
        Object loaded = yaml.load(new InputStreamReader(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8));
        if (loaded instanceof Map<?, ?> map) {
            Map<String, Object> result = new HashMap<>();
            map.forEach((key, value) -> result.put(String.valueOf(key), value));
            return result;
        }
        return Map.of();
    }

    private static byte[] readAll(InputStream stream) throws IOException {
        try (InputStream in = stream) {
            return in.readAllBytes();
        }
    }
}
