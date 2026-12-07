package dev.aegisbans.core;

import dev.aegisbans.api.PlayerIdentity;
import dev.aegisbans.api.Punishment;
import dev.aegisbans.api.PunishmentType;
import dev.aegisbans.api.TargetType;
import dev.aegisbans.core.storage.MemoryPunishmentStorage;
import dev.aegisbans.core.web.WebServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Exercises the web dashboard and JSON API over a real loopback HTTP server. */
class WebServerTest {

    @TempDir
    Path tempDir;

    @Test
    void servesDashboardApiAndThemesWithTokenAuth() throws Exception {
        String yaml = """
                storage:
                  type: MEMORY
                web:
                  enabled: true
                  host: 127.0.0.1
                  port: 0
                  token: 'secret'
                  theme: light
                """;
        Path file = tempDir.resolve("config.yml");
        Files.writeString(file, yaml);
        PluginConfig config = new PluginConfig(file,
                new java.io.ByteArrayInputStream(yaml.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        MemoryPunishmentStorage storage = new MemoryPunishmentStorage();
        IdentityService identities = new IdentityService(storage);
        Messages messages = new Messages(tempDir.resolve("messages"), "en");

        UUID uuid = UUID.randomUUID();
        storage.recordIdentity(uuid, "Notch", "1.2.3.4");
        storage.add(new Punishment(UUID.randomUUID(), TargetType.PLAYER, uuid.toString(),
                PunishmentType.BAN, "griefing", "Admin", null, Instant.now(), null, true, "test"));

        try (WebServer web = new WebServer(config, storage, identities, messages)) {
            HttpClient client = HttpClient.newHttpClient();
            URI base = URI.create("http://127.0.0.1:" + web.port());

            assertEquals(401, get(client, base.resolve("/api/status")).statusCode());

            HttpResponse<String> status = get(client, base.resolve("/api/status?token=secret"));
            assertEquals(200, status.statusCode());
            assertTrue(status.body().contains("\"plugin\":\"AegisBans\""));
            assertTrue(status.body().contains("\"theme\":\"light\""));

            HttpResponse<String> bearer = get(client, base.resolve("/api/status"), "Bearer secret");
            assertEquals(200, bearer.statusCode());

            HttpResponse<String> active = get(client, base.resolve("/api/active?type=ban&token=secret"));
            assertEquals(200, active.statusCode());
            assertTrue(active.body().contains("griefing"));
            assertTrue(active.body().contains(uuid.toString()));

            HttpResponse<String> history = get(client, base.resolve("/api/history?target=Notch&token=secret"));
            assertEquals(200, history.statusCode());
            assertTrue(history.body().contains("griefing"), history.body());

            HttpResponse<String> css = get(client, base.resolve("/theme.css?token=secret"));
            assertEquals(200, css.statusCode());
            assertTrue(css.body().contains("--bg"));
            assertTrue(css.body().contains("#f5f6f8"), "light theme");

            HttpResponse<String> index = get(client, base.resolve("/?token=secret"));
            assertEquals(200, index.statusCode());
            assertTrue(index.body().contains("<title>AegisBans</title>"));
            assertTrue(index.body().contains("griefing"));
        }
    }

    @Test
    void contrastAndDarkThemesDiffer() {
        assertNotEquals(dev.aegisbans.core.web.WebThemes.css("dark"),
                dev.aegisbans.core.web.WebThemes.css("contrast"));
        assertEquals(dev.aegisbans.core.web.WebThemes.css("dark"),
                dev.aegisbans.core.web.WebThemes.css("unknown-theme"));
    }

    private static HttpResponse<String> get(HttpClient client, URI uri, String... authorization)
            throws Exception {
        HttpRequest.Builder request = HttpRequest.newBuilder(uri).GET();
        if (authorization.length > 0) {
            request.header("Authorization", authorization[0]);
        }
        return client.send(request.build(), HttpResponse.BodyHandlers.ofString());
    }
}
