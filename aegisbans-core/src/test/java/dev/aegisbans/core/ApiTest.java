package dev.aegisbans.core;

import dev.aegisbans.api.AegisApi;
import dev.aegisbans.api.AegisApiProvider;
import dev.aegisbans.api.AegisSubscription;
import dev.aegisbans.api.PlayerIdentity;
import dev.aegisbans.api.Punishment;
import dev.aegisbans.api.PunishmentCreatedEvent;
import dev.aegisbans.api.PunishmentRequest;
import dev.aegisbans.api.PunishmentRevokedEvent;
import dev.aegisbans.api.PunishmentType;
import dev.aegisbans.api.TargetType;
import dev.aegisbans.core.api.AegisApiImpl;
import dev.aegisbans.core.api.EventBus;
import dev.aegisbans.core.storage.MemoryPunishmentStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** Verifies the public developer API: queries, mutations, events and the provider. */
class ApiTest {

    @TempDir
    Path tempDir;

    private static PluginConfig config(Path directory) throws Exception {
        String yaml = """
                storage:
                  type: MEMORY
                settings:
                  cache-refresh-seconds: 0
                  default-warn-duration: 30d
                """;
        Path file = directory.resolve("config.yml");
        java.nio.file.Files.writeString(file, yaml);
        return new PluginConfig(file, new java.io.ByteArrayInputStream(
                yaml.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    private AegisApi api() throws Exception {
        PluginConfig config = config(tempDir);
        MemoryPunishmentStorage storage = new MemoryPunishmentStorage();
        IdentityService identities = new IdentityService(storage);
        PunishmentCache cache = new PunishmentCache(storage, config);
        EventBus events = new EventBus();
        PunishmentService service = new PunishmentService(storage, config, cache, events);
        LanguageService language = new LanguageService(identities, config);
        return new AegisApiImpl(service, identities, language, events, "test");
    }

    @Test
    void developersCanPunishQueryAndUndo() throws Exception {
        AegisApi api = api();
        PlayerIdentity target = new PlayerIdentity("ApiPlayer", UUID.randomUUID(), "10.9.9.9");

        Punishment punishment = api.punish(new PunishmentRequest(PunishmentType.BAN, TargetType.PLAYER,
                target.uuid().toString(), "api test", null, "Developer", null, "test"));

        assertTrue(api.activeBan(target).isPresent());
        assertEquals("api test", api.activeBan(target).orElseThrow().reason());
        assertEquals(1, api.history(TargetType.PLAYER, target.uuid().toString()).size());

        assertTrue(api.undo(punishment.id()));
        assertTrue(api.activeBan(target).isEmpty());
        assertFalse(api.undo(punishment.id()), "already revoked");
    }

    @Test
    void eventsReachSubscribersUntilUnsubscribed() throws Exception {
        AegisApi api = api();
        PlayerIdentity target = new PlayerIdentity("EventPlayer", UUID.randomUUID(), "10.9.9.8");
        List<PunishmentCreatedEvent> created = new ArrayList<>();
        List<PunishmentRevokedEvent> revoked = new ArrayList<>();

        AegisSubscription createdSub = api.subscribe(PunishmentCreatedEvent.class, created::add);
        AegisSubscription revokedSub = api.subscribe(PunishmentRevokedEvent.class, revoked::add);
        try {
            Punishment punishment = api.punish(new PunishmentRequest(PunishmentType.MUTE, TargetType.PLAYER,
                    target.uuid().toString(), "spam", null, "Developer", null, "test"));
            assertEquals(1, created.size());
            assertEquals(punishment.id(), created.get(0).punishment().id());

            api.undo(PunishmentType.MUTE, TargetType.PLAYER, target.uuid().toString());
            assertEquals(1, revoked.size());
            assertEquals(PunishmentType.MUTE, revoked.get(0).type());
        } finally {
            createdSub.unsubscribe();
            revokedSub.unsubscribe();
        }

        api.punish(new PunishmentRequest(PunishmentType.WARN, TargetType.PLAYER,
                target.uuid().toString(), "after unsubscribe", null, "Developer", null, "test"));
        assertEquals(1, created.size(), "no events after unsubscribing");
    }

    @Test
    void providerExposesTheRunningInstance() throws Exception {
        AegisApi api = api();
        assertTrue(AegisApiProvider.api().isEmpty());
        AegisApiProvider.register(api);
        assertSame(api, AegisApiProvider.require());
        AegisApiProvider.unregister(api);
        assertTrue(AegisApiProvider.api().isEmpty());
        assertThrows(IllegalStateException.class, AegisApiProvider::require);
    }

    @Test
    void savedLanguageIsExposed() throws Exception {
        AegisApi api = api();
        UUID player = UUID.randomUUID();
        api.setLanguage(player, "pt_BR");
        // Stored normalized; lookups normalize the requested tag the same way.
        assertEquals("pt_br", api.language(player).orElseThrow());
    }

    @Test
    void brokenSubscribersDoNotBreakPunishments() throws Exception {
        AegisApi api = api();
        api.subscribe(PunishmentCreatedEvent.class, event -> {
            throw new IllegalStateException("boom");
        });
        PlayerIdentity target = new PlayerIdentity("Resilient", UUID.randomUUID(), "10.9.9.7");
        assertDoesNotThrow(() -> api.punish(new PunishmentRequest(PunishmentType.WARN, TargetType.PLAYER,
                target.uuid().toString(), "still works", null, "Developer", null, "test")));
        assertTrue(api.activeBan(target).isEmpty());
        assertEquals(1, api.activeWarnCount(target));
    }
}
