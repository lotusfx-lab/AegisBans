package dev.aegisbans.core;

import dev.aegisbans.core.text.Gradients;
import dev.aegisbans.core.text.TextFeatures;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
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
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Loads legacy {@code &}-coded templates from YAML and builds Adventure Components.
 *
 * <p>{@link LegacyComponentSerializer} has existed since Adventure 4.0, which is what
 * Paper bundles from Minecraft 1.16.5 upwards. Values are injected as literal
 * Components through sentinel tokens, so player-supplied text can never inject
 * colour codes.
 *
 * <p>Messages are grouped per locale ({@code messages.yml} for English,
 * {@code messages_<locale>.yml} for everything else). Only the default locale is
 * read at startup; every other language is parsed the first time someone uses it.
 * Custom {@code messages_<code>.yml} files in the data folder are discovered too.
 * Lookups fall back from a full locale such as {@code es_mx} to its language
 * {@code es}, then to the configured default, then to English; partial files and
 * missing keys keep working.
 */
public final class Messages {

    /** Languages shipped with the plugin. Admins can add more files at runtime. */
    public static final List<String> BUNDLED = List.of(
            "en", "es", "de", "fr", "pt_BR", "ru", "nl", "zh_CN", "zh_TW",
            "it", "pl", "ja", "ko", "tr", "uk", "hi", "id", "vi",
            "th", "ar", "sv", "da", "no", "fi", "cs", "el", "hu", "ro");

    /** {@code hexColors()} enables {@code &#rrggbb} in templates. */
    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character('&').hexColors().build();
    private static final char SENTINEL = '\u0000';

    /** Locale file on disk; only names are kept until a locale is actually used. */
    private final Map<String, LocaleFile> files;
    /** Parsed templates, populated lazily on first use. */
    private final ConcurrentHashMap<String, Map<String, String>> loaded = new ConcurrentHashMap<>();
    private final String defaultLocale;
    /** Optional platform-supplied base templates (weakest precedence). */
    private final byte[] externalDefaults;
    /** False on Minecraft 1.8-1.16: gradients become the nearest legacy colour. */
    private volatile boolean rgbSupported = true;

    public Messages(Path directory, String defaultLocale) throws IOException {
        this(directory, defaultLocale, null);
    }

    public Messages(Path directory, String defaultLocale, InputStream defaultStream) throws IOException {
        Map<String, LocaleFile> discovered = new TreeMap<>();
        for (String locale : BUNDLED) {
            String resourceName = fileName(locale);
            InputStream bundled = Messages.class.getResourceAsStream("/" + resourceName);
            if (bundled == null) {
                continue;
            }
            byte[] defaults = readAll(bundled);
            Path target = directory.resolve(resourceName);
            if (!Files.exists(target)) {
                Files.createDirectories(directory);
                Files.write(target, defaults);
            }
            discovered.put(normalize(locale),
                    new LocaleFile(target, resourceName, directory, true));
        }
        // Discover custom admin-added messages_<code>.yml files.
        if (Files.isDirectory(directory)) {
            try (var listing = Files.list(directory)) {
                for (Path path : listing.toList()) {
                    String name = path.getFileName().toString();
                    if (name.equals("messages.yml") || !name.startsWith("messages_") || !name.endsWith(".yml")) {
                        continue;
                    }
                    String code = name.substring("messages_".length(), name.length() - ".yml".length());
                    String key = normalize(code);
                    if (key.isEmpty() || discovered.containsKey(key)) {
                        continue;
                    }
                    discovered.put(key, new LocaleFile(path, name, directory, false));
                }
            } catch (IOException ignored) {
                // Bundled languages still work.
            }
        }
        this.externalDefaults = defaultStream == null ? null : readAll(defaultStream);
        this.files = Collections.unmodifiableMap(discovered);
        this.defaultLocale = resolveDefault(normalize(defaultLocale));
        load(this.defaultLocale);
    }

    /** The locale used when nothing else matches. */
    public String defaultLocale() {
        return defaultLocale;
    }

    /** Enables RGB gradients; set false for Minecraft 1.8-1.16. */
    public void setRgbSupported(boolean rgbSupported) {
        this.rgbSupported = rgbSupported;
    }

    public boolean rgbSupported() {
        return rgbSupported;
    }

    /** Locale codes that have a message file, sorted. */
    public List<String> availableLocales() {
        return List.copyOf(files.keySet());
    }

    /** True when the locale (or its language) has a message file. */
    public boolean supports(String locale) {
        return match(normalize(locale)) != null;
    }

    public Component get(String key) {
        return getLocalized(defaultLocale, key);
    }

    public Component getLocalized(String locale, String key) {
        return LEGACY.deserialize(template(key, locale));
    }

    /** Pairs of (placeholder name without braces, value). Values are inserted literally. */
    public Component fmt(String key, Object... pairs) {
        return fmtLocalized(defaultLocale, key, pairs);
    }

    public Component fmtLocalized(String locale, String key, Object... pairs) {
        String template = rawTemplate(key, locale);
        List<Component> values = new ArrayList<>(Math.max(0, pairs.length / 2));
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            String name = String.valueOf(pairs[i]);
            Object raw = pairs[i + 1];
            Component value = raw instanceof Component component
                    ? component : Component.text(String.valueOf(raw));
            int index = values.size();
            values.add(value);
            template = template.replace("{" + name + "}", SENTINEL + Integer.toString(index) + SENTINEL);
        }
        Component parsed = LEGACY.deserialize(render(template));
        return values.isEmpty() ? parsed : inject(parsed, values);
    }

    private String resolveDefault(String requested) {
        String matched = match(requested);
        if (matched != null) {
            return matched;
        }
        return files.containsKey("en") ? "en" : files.keySet().stream().findFirst().orElse("en");
    }

    /** Resolves {@code es_mx} to {@code es_mx}, then {@code es}, then the default. */
    private String resolve(String locale) {
        String matched = match(normalize(locale));
        return matched != null ? matched : defaultLocale;
    }

    /** Exact or language-level match, without falling back to the default locale. */
    private String match(String locale) {
        String candidate = locale;
        while (!candidate.isEmpty()) {
            if (files.containsKey(candidate)) {
                return candidate;
            }
            int separator = Math.max(candidate.lastIndexOf('_'), candidate.lastIndexOf('-'));
            if (separator < 0) {
                break;
            }
            candidate = candidate.substring(0, separator);
        }
        return null;
    }

    private String template(String key, String locale) {
        return render(rawTemplate(key, locale));
    }

    /** Unrendered template text with fallback chain resolved-locale -> default -> English. */
    private String rawTemplate(String key, String locale) {
        String resolved = resolve(locale);
        String value = load(resolved).get(key);
        if (value == null && !resolved.equals(defaultLocale)) {
            value = load(defaultLocale).get(key);
        }
        if (value == null && !"en".equals(resolved) && !"en".equals(defaultLocale)) {
            value = load("en").get(key); // final English fallback
        }
        return value != null ? value : "Missing message: " + key;
    }

    private String render(String template) {
        String expanded = Gradients.expand(template);
        return rgbSupported ? expanded : TextFeatures.downgrade(expanded);
    }

    /** Parses a locale file on first use, merging the bundled defaults underneath. */
    private Map<String, String> load(String locale) {
        return loaded.computeIfAbsent(locale, key -> {
            LocaleFile file = files.get(key);
            if (file == null) {
                return Map.of();
            }
            Map<String, String> merged = new HashMap<>();
            try {
                if (externalDefaults != null) {
                    merged.putAll(parse(externalDefaults));
                }
                if (file.bundledResource && file.resourceName != null) {
                    InputStream bundled = Messages.class.getResourceAsStream("/" + file.resourceName);
                    if (bundled != null) {
                        merged.putAll(parse(readAll(bundled)));
                    }
                }
                merged.putAll(parse(Files.readAllBytes(file.diskPath)));
            } catch (IOException exception) {
                return merged.isEmpty() ? Map.of() : Collections.unmodifiableMap(merged);
            }
            return Collections.unmodifiableMap(merged);
        });
    }

    /** Replaces sentinel tokens in the parsed tree with literal value Components. */
    private static Component inject(Component component, List<Component> values) {
        if (component instanceof TextComponent text) {
            TextComponent.Builder builder = Component.text().style(text.style());
            String content = text.content();
            int cursor = 0;
            while (cursor < content.length()) {
                int start = content.indexOf(SENTINEL, cursor);
                if (start < 0) {
                    builder.append(Component.text(content.substring(cursor)).style(text.style()));
                    break;
                }
                int end = content.indexOf(SENTINEL, start + 1);
                if (end < 0) {
                    builder.append(Component.text(content.substring(cursor)).style(text.style()));
                    break;
                }
                if (start > cursor) {
                    builder.append(Component.text(content.substring(cursor, start)).style(text.style()));
                }
                Component value = values.get(Integer.parseInt(content.substring(start + 1, end)));
                // Injected styles win; template styles fill in anything unset.
                builder.append(value.style(text.style().merge(value.style())));
                cursor = end + 1;
            }
            for (Component child : text.children()) {
                builder.append(inject(child, values));
            }
            return builder.build();
        }
        List<Component> children = new ArrayList<>(component.children().size());
        for (Component child : component.children()) {
            children.add(inject(child, values));
        }
        return component.children(children);
    }

    /** Visible for the lazy-loading test. */
    int loadedLocales() {
        return loaded.size();
    }

    private static String fileName(String locale) {
        return locale.equalsIgnoreCase("en") ? "messages.yml" : "messages_" + locale + ".yml";
    }

    public static String normalize(String locale) {
        if (locale == null || locale.isBlank()) {
            return "en";
        }
        return locale.trim().toLowerCase(Locale.ROOT).replace('-', '_');
    }

    private static Map<String, String> parse(byte[] bytes) {
        Yaml yaml = new Yaml();
        Object loaded = yaml.load(new InputStreamReader(new ByteArrayInputStream(bytes), StandardCharsets.UTF_8));
        Map<String, String> result = new HashMap<>();
        if (loaded instanceof Map<?, ?> map) {
            map.forEach((key, value) -> {
                if (value == null) {
                    return; // blank/null keys fall back to lower-precedence values
                }
                result.put(String.valueOf(key), String.valueOf(value));
            });
        }
        return result;
    }

    private static byte[] readAll(InputStream stream) throws IOException {
        try (InputStream in = stream) {
            return in.readAllBytes();
        }
    }

    private record LocaleFile(Path diskPath, String resourceName, Path directory, boolean bundledResource) {
    }
}
