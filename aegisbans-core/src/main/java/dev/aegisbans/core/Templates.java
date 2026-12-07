package dev.aegisbans.core;

import dev.aegisbans.api.PunishmentType;
import org.yaml.snakeyaml.Yaml;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Named punishment presets from {@code templates.yml}. Use them as
 * {@code /ban <player> #griefing} - the template supplies type, duration and reason.
 */
public final class Templates {

    private final Map<String, Template> templates;

    public Templates(Path file) throws IOException {
        InputStream defaultStream = Templates.class.getResourceAsStream("/templates.yml");
        if (defaultStream == null) {
            throw new IOException("Bundled templates.yml is missing");
        }
        byte[] defaults = readAll(defaultStream);
        if (!Files.exists(file)) {
            Path parent = file.toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.write(file, defaults);
        }
        Map<String, Template> merged = new LinkedHashMap<>(parse(defaults));
        merged.putAll(parse(Files.readAllBytes(file)));
        this.templates = Collections.unmodifiableMap(merged);
    }

    public Optional<Template> find(String name) {
        if (name == null) {
            return Optional.empty();
        }
        String key = name.startsWith("#") ? name.substring(1) : name;
        return Optional.ofNullable(templates.get(key.toLowerCase(Locale.ROOT)));
    }

    public List<String> names() {
        return List.copyOf(templates.keySet());
    }

    public Map<String, Template> all() {
        return templates;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Template> parse(byte[] bytes) {
        Object loaded = new Yaml().load(new InputStreamReader(
                new ByteArrayInputStream(bytes), StandardCharsets.UTF_8));
        if (!(loaded instanceof Map<?, ?> root)) {
            return Map.of();
        }
        Object section = root.get("templates");
        if (!(section instanceof Map<?, ?> entries)) {
            return Map.of();
        }
        Map<String, Template> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : entries.entrySet()) {
            if (!(entry.getValue() instanceof Map<?, ?> values)) {
                throw new IllegalArgumentException("Template '" + entry.getKey() + "' is not a mapping");
            }
            String name = String.valueOf(entry.getKey()).toLowerCase(Locale.ROOT);
            result.put(name, template(name, values));
        }
        return result;
    }

    private static Template template(String name, Map<?, ?> values) {
        Object typeRaw = values.get("type");
        PunishmentType type = null;
        if (typeRaw != null) { // omitted type means "reuse the command's type"
            type = PunishmentType.fromId(String.valueOf(typeRaw))
                    .orElseThrow(() -> new IllegalArgumentException(
                            "Template '" + name + "' has unknown type: " + typeRaw));
        }

        Object durationRaw = values.get("duration");
        if (durationRaw == null || String.valueOf(durationRaw).isBlank()) {
            throw new IllegalArgumentException("Template '" + name + "' is missing a duration");
        }
        String rawDuration = String.valueOf(durationRaw).trim();
        Duration duration; // null = explicitly permanent
        if (rawDuration.equalsIgnoreCase("perm") || rawDuration.equalsIgnoreCase("permanent")
                || rawDuration.equalsIgnoreCase("forever") || rawDuration.equalsIgnoreCase("never")
                || rawDuration.equalsIgnoreCase("infinite")) {
            duration = null;
        } else {
            duration = DurationParser.parse(rawDuration); // throws IllegalArgumentException
            if (duration != null && (duration.isZero() || duration.isNegative())) {
                throw new IllegalArgumentException("Template '" + name + "' duration must be positive");
            }
        }

        String reason = string(values.get("reason"));
        return new Template(name, type, duration, reason == null || reason.isBlank() ? name : reason);
    }

    private static String string(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static byte[] readAll(InputStream stream) throws IOException {
        try (InputStream in = stream) {
            return in.readAllBytes();
        }
    }

    /** A preset. {@code type} may be null, meaning "whatever command was used". */
    public record Template(String name, PunishmentType type, Duration duration, String reason) {
    }
}
