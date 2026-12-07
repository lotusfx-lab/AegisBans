package dev.aegisbans.core;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies legacy-coded Adventure templates and that player input cannot inject codes. */
class MessagesTest {

    private static Messages messages() throws Exception {
        Path directory = Path.of(System.getProperty("java.io.tmpdir"),
                "aegisbans-messages-" + UUID.randomUUID());
        return new Messages(directory, "en");
    }

    @Test
    void localesResolveWithLanguageFallback() throws Exception {
        Messages messages = messages();
        assertTrue(messages.supports("es"), "Spanish is bundled");
        assertTrue(messages.supports("es_MX"), "regional locales fall back to their language");
        assertFalse(messages.supports("xx"), "unknown locales are rejected");

        String english = plain(messages.getLocalized("en", "error.no-permission"));
        String spanish = plain(messages.getLocalized("es", "error.no-permission"));
        String mexican = plain(messages.getLocalized("es_mx", "error.no-permission"));
        assertNotEquals(english, spanish);
        assertEquals(spanish, mexican, "es_mx falls back to es");
        assertEquals(english, plain(messages.getLocalized("xx", "error.no-permission")),
                "unknown locales fall back to the default");
    }

    @Test
    void producesRealAdventureStyles() throws Exception {
        Component error = messages().get("error.no-permission");
        assertEquals(NamedTextColor.RED, error.style().color(),
                "message colours must be real Adventure styles");
    }

    @Test
    void bundledTranslationsHaveNoUnknownKeys() throws Exception {
        // Missing keys are allowed: they fall back to English at runtime.
        java.util.Set<String> english = keys("/messages.yml");
        for (String locale : Messages.BUNDLED) {
            String file = locale.equals("en") ? "/messages.yml" : "/messages_" + locale + ".yml";
            java.util.Set<String> extra = new java.util.TreeSet<>(keys(file));
            extra.removeAll(english);
            assertTrue(extra.isEmpty(), file + " has unknown keys: " + extra);
        }
    }

    @Test
    void everyKeyResolvesInEveryBundledLocale() throws Exception {
        java.util.Set<String> english = keys("/messages.yml");
        for (String locale : Messages.BUNDLED) {
            Messages messages = messages(); // shared English; per-locale check below
            String rendered = plain(messages.getLocalized(locale, english.iterator().next()));
            assertNotNull(rendered);
            // Render every key; none may report missing.
            for (String key : english) {
                assertFalse(plain(messages.getLocalized(locale, key)).startsWith("Missing message"),
                        locale + " cannot render " + key);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static java.util.Set<String> keys(String resource) throws Exception {
        try (java.io.InputStream in = MessagesTest.class.getResourceAsStream(resource)) {
            assertNotNull(in, "missing resource " + resource);
            Object loaded = new org.yaml.snakeyaml.Yaml().load(in);
            return ((java.util.Map<String, Object>) loaded).keySet();
        }
    }

    @Test
    void localesAreLoadedLazily() throws Exception {
        Messages messages = messages();
        assertEquals(1, messages.loadedLocales(), "only the default locale at startup");
        messages.getLocalized("es", "error.no-permission");
        assertEquals(2, messages.loadedLocales(), "a locale loads on first use");
        messages.getLocalized("es", "error.no-permission");
        assertEquals(2, messages.loadedLocales(), "and is then reused");
    }

    @Test
    void insertedValuesAreLiteralText() throws Exception {
        Component message = messages().fmt("punish.success",
                "type", "ban",
                "target", "&cNotch",
                "duration", "perm",
                "reason", "<bold>griefing");

        String plain = plain(message);
        assertTrue(plain.contains("&cNotch"), "colour codes in player text must stay literal");
        assertTrue(plain.contains("<bold>griefing"), "tag-like player text must stay literal");

        // The injected value must not paint the message red.
        Component value = find(message, "&cNotch");
        assertNotNull(value);
        assertNotEquals(NamedTextColor.RED, value.style().color());
    }

    @Test
    void multiLineTemplatesKeepTheirLines() throws Exception {
        Component kick = messages().fmt("kick.ban",
                "reason", "griefing", "duration", "perm", "id", "abc");
        String plain = plain(kick);
        assertTrue(plain.contains("You are banned"));
        assertTrue(plain.contains("Reason: griefing"));
        assertTrue(plain.contains("Duration: perm"));
    }

    private static Component find(Component component, String content) {
        if (component instanceof TextComponent text && text.content().equals(content)) {
            return component;
        }
        for (Component child : component.children()) {
            Component found = find(child, content);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private static String plain(Component component) {
        StringBuilder out = new StringBuilder();
        append(component, out);
        return out.toString();
    }

    private static void append(Component component, StringBuilder out) {
        if (component instanceof TextComponent text) {
            out.append(text.content());
        }
        for (Component child : component.children()) {
            append(child, out);
        }
    }
}
