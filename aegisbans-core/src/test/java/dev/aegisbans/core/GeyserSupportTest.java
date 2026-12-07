package dev.aegisbans.core;

import dev.aegisbans.api.PlayerIdentity;
import dev.aegisbans.api.Punishment;
import dev.aegisbans.api.PunishmentType;
import dev.aegisbans.api.TargetType;
import dev.aegisbans.core.storage.MemoryPunishmentStorage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class GeyserSupportTest {

    @TempDir
    Path tempDir;

    @AfterEach
    void reset() {
        GeyserSupport.reset();
    }

    @Test
    void disabledByDefault() throws Exception {
        PluginConfig config = config("""
                storage:
                  type: MEMORY
                """);
        GeyserSupport.configure(config);
        GeyserSupport geyser = GeyserSupport.current();
        assertFalse(geyser.enabled());
        assertFalse(geyser.isBedrock(new PlayerIdentity(".Notch", new UUID(0, 1), "1.2.3.4")));
    }

    @Test
    void bedrockNamePrefixAndFloodgateUuid() throws Exception {
        PluginConfig config = config("""
                storage:
                  type: MEMORY
                geyser:
                  enabled: true
                  username-prefix: "."
                  use-floodgate-api: false
                """);
        GeyserSupport.configure(config);
        GeyserSupport geyser = GeyserSupport.current();
        assertTrue(geyser.isBedrock(new PlayerIdentity(".Notch", UUID.randomUUID(), "1.2.3.4")));
        assertTrue(geyser.isBedrockName(".Steve"));
        assertFalse(geyser.isBedrockName("Steve"));
        assertTrue(geyser.isBedrockUuid(new UUID(0, 12345L)), "Floodgate XUID UUID has clear high bits");
        assertFalse(geyser.isBedrock(new PlayerIdentity("Steve", UUID.randomUUID(), "1.2.3.4")));
    }

    @Test
    void ipPunishmentsSkippedForBedrockUnlessOptedIn() throws Exception {
        PlayerIdentity bedrock = new PlayerIdentity(".Bedrock", new UUID(0, 42L), "203.0.113.9");
        PlayerIdentity javaPlayer = new PlayerIdentity("Steve", UUID.randomUUID(), "203.0.113.9");

        // geyser enabled, IP checks off for Bedrock
        PluginConfig off = config("""
                storage:
                  type: MEMORY
                settings:
                  cache-refresh-seconds: 0
                geyser:
                  enabled: true
                  use-floodgate-api: false
                  enforce-ip-bans: false
                """);
        GeyserSupport.configure(off);
        PunishmentCache cache = new PunishmentCache(new MemoryPunishmentStorage(), off);
        ipBan(cache, "203.0.113.9");
        assertFalse(cache.activeBan(bedrock, Instant.now()).isPresent(), "Bedrock IP match skipped");
        assertTrue(cache.activeBan(javaPlayer, Instant.now()).isPresent(), "Java players still match");
        cache.close();

        // opt in
        PluginConfig on = config("""
                storage:
                  type: MEMORY
                settings:
                  cache-refresh-seconds: 0
                geyser:
                  enabled: true
                  use-floodgate-api: false
                  enforce-ip-bans: true
                """);
        GeyserSupport.configure(on);
        PunishmentCache cache2 = new PunishmentCache(new MemoryPunishmentStorage(), on);
        ipBan(cache2, "203.0.113.9");
        assertTrue(cache2.activeBan(bedrock, Instant.now()).isPresent(), "opt-in re-enables IP matching");
        cache2.close();
    }

    @Test
    void realIpRecoveryFallsBackWithoutFloodgate() throws Exception {
        PluginConfig config = config("""
                storage:
                  type: MEMORY
                geyser:
                  enabled: true
                """);
        GeyserSupport.configure(config);
        assertEquals("203.0.113.9",
                GeyserSupport.current().correctRemoteAddress(UUID.randomUUID(), "203.0.113.9"));
    }

    private static void ipBan(PunishmentCache cache, String ip) {
        cache.onPunish(new Punishment(UUID.randomUUID(), TargetType.IP, ip,
                PunishmentType.IPBAN, "test", "Admin", null, Instant.now(), null, true, "test"));
    }

    private PluginConfig config(String yaml) throws Exception {
        Path file = tempDir.resolve(UUID.randomUUID() + "-config.yml");
        Files.writeString(file, yaml);
        return new PluginConfig(file, new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
    }
}
