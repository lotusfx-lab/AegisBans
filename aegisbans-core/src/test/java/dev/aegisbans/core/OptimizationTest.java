package dev.aegisbans.core;

import dev.aegisbans.core.api.EventBus;
import dev.aegisbans.core.storage.MemoryPunishmentStorage;
import dev.aegisbans.core.storage.PunishmentStorage;
import dev.aegisbans.core.storage.SqlPunishmentStorage;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import dev.aegisbans.api.PunishmentType;
import dev.aegisbans.api.TargetType;
import dev.aegisbans.api.Punishment;
import dev.aegisbans.api.PlayerIdentity;
import dev.aegisbans.api.PunishmentRequest;

/** Verifies the optimisations: cache hits, refresh reconciliation and cached identity misses. */
class OptimizationTest {

    private static PluginConfig config() throws Exception {
        String yaml = """
                storage:
                  type: MEMORY
                settings:
                  cache-refresh-seconds: 0
                  cache-max-entries: 5000
                  default-ban-duration: perm
                  default-warn-duration: 30d
                """;
        Path file = Path.of(System.getProperty("java.io.tmpdir"),
                "aegisbans-opt-" + UUID.randomUUID(), "config.yml");
        Files.createDirectories(file.getParent());
        Files.writeString(file, yaml);
        return new PluginConfig(file, new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void joinsAndChatsNeverQueryTheDatabase() throws Exception {
        CountingStorage storage = new CountingStorage();
        PluginConfig config = config();
        PunishmentCache cache = new PunishmentCache(storage, config);
        PunishmentService service = new PunishmentService(storage, config, cache, new EventBus());
        PlayerIdentity target = new PlayerIdentity("Player", UUID.randomUUID(), "10.0.0.9");

        service.punish(new PunishmentRequest(PunishmentType.BAN, TargetType.PLAYER,
                target.uuid().toString(), "griefing", null, "Admin", null, "test"));
        service.punish(new PunishmentRequest(PunishmentType.MUTE, TargetType.PLAYER,
                target.uuid().toString(), "spam", Duration.ofHours(1), "Admin", null, "test"));
        service.punish(new PunishmentRequest(PunishmentType.WARN, TargetType.PLAYER,
                target.uuid().toString(), "first warning", Duration.ofDays(30), "Admin", null, "test"));
        storage.activeCalls = 0;
        storage.historyCalls = 0;

        for (int i = 0; i < 1_000; i++) {
            assertTrue(service.activeBan(target, Instant.now()).isPresent());
            assertTrue(service.activeMute(target, Instant.now()).isPresent());
            assertEquals(1, service.activeWarnCount(target, Instant.now()));
        }
        assertEquals(0, storage.activeCalls, "punishment checks must be cache reads");
        assertEquals(0, storage.historyCalls, "warn count must be a cache read");
        cache.close();
    }

    @Test
    void backgroundRefreshSeesWritesFromOtherInstances() throws Exception {
        String url = "jdbc:h2:mem:shared-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1";
        PluginConfig config = config();
        PunishmentStorage local = new SqlPunishmentStorage(url, "sa", "");
        PunishmentStorage remote = new SqlPunishmentStorage(url, "sa", "");
        PunishmentCache cache = new PunishmentCache(local, config);
        PlayerIdentity target = new PlayerIdentity("Alt", UUID.randomUUID(), "10.0.0.10");

        remote.add(new Punishment(UUID.randomUUID(), TargetType.PLAYER, target.uuid().toString(),
                PunishmentType.BAN, "from other proxy", "Admin", null,
                Instant.now(), null, true, "remote"));
        PunishmentService service = new PunishmentService(local, config, cache, new EventBus());

        assertTrue(service.activeBan(target, Instant.now()).isEmpty(), "not yet refreshed");
        cache.refresh();
        assertTrue(service.activeBan(target, Instant.now()).isPresent(), "visible after refresh");

        remote.close();
        cache.close();
        local.close();
    }

    @Test
    void h2IdentityUpsertAndNormalizedLookupWork() throws Exception {
        PunishmentStorage storage = new SqlPunishmentStorage(
                "jdbc:h2:mem:identity-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", "");
        UUID uuid = UUID.randomUUID();

        storage.recordIdentity(uuid, "Alice", "1.2.3.4");
        storage.recordIdentity(uuid, "Alice", "5.6.7.8"); // update path

        assertEquals("5.6.7.8", storage.lastIp(uuid).orElseThrow());
        assertEquals(uuid, storage.identityByName("alice").orElseThrow().uuid());
        storage.close();
    }

    @Test
    void identityCacheRespectsItsMemoryCap() {
        IdentityService identities = new IdentityService(new MemoryPunishmentStorage(), 100);
        for (int i = 0; i < 1_000; i++) {
            identities.record(UUID.randomUUID(), "Player" + i, "10.0.0." + (i % 255));
        }
        assertTrue(identities.cachedIdentities() <= 100,
                "cache must stay bounded, was " + identities.cachedIdentities());
    }

    @Test
    void negativeIdentityLookupsAreCached() throws Exception {
        CountingStorage storage = new CountingStorage();
        IdentityService identities = new IdentityService(storage);
        String missing = "Nobody-" + UUID.randomUUID();

        assertTrue(identities.byName(missing).isEmpty());
        assertTrue(identities.byName(missing).isEmpty());
        assertTrue(identities.byName(missing).isEmpty());
        assertEquals(1, storage.identityNameCalls, "only the first miss should hit the database");

        UUID uuid = UUID.randomUUID();
        assertTrue(identities.lastIp(uuid).isEmpty());
        assertTrue(identities.lastIp(uuid).isEmpty());
        assertEquals(1, storage.lastIpCalls, "only the first miss should hit the database");
    }

    /** Delegating storage that counts the expensive reads. */
    private static final class CountingStorage implements PunishmentStorage {
        private final PunishmentStorage delegate = new MemoryPunishmentStorage();
        int activeCalls;
        int historyCalls;
        int identityNameCalls;
        int lastIpCalls;

        @Override public void add(Punishment punishment) { delegate.add(punishment); }
        @Override public boolean deactivate(UUID id) { return delegate.deactivate(id); }
        @Override public Optional<Punishment> findById(UUID id) { return delegate.findById(id); }
        @Override public int deactivate(PunishmentType type, TargetType targetType, String target) {
            return delegate.deactivate(type, targetType, target);
        }
        @Override public List<Punishment> active(TargetType targetType, String target, PunishmentType type) {
            activeCalls++;
            return delegate.active(targetType, target, type);
        }
        @Override public List<Punishment> activeByType(PunishmentType type, int limit, int offset) {
            return delegate.activeByType(type, limit, offset);
        }
        @Override public List<Punishment> activeByTypes(Collection<PunishmentType> types, int limit) {
            return delegate.activeByTypes(types, limit);
        }
        @Override public List<Punishment> history(TargetType targetType, String target) {
            historyCalls++;
            return delegate.history(targetType, target);
        }
        @Override public List<Punishment> byOperatorName(String operatorName) {
            return delegate.byOperatorName(operatorName);
        }
        @Override public void recordIdentity(UUID uuid, String name, String ip) {
            delegate.recordIdentity(uuid, name, ip);
        }
        @Override public Optional<PlayerIdentity> identityByName(String name) {
            identityNameCalls++;
            return delegate.identityByName(name);
        }
        @Override public Optional<PlayerIdentity> identityByUuid(UUID uuid) { return delegate.identityByUuid(uuid); }
        @Override public Optional<String> lastIp(UUID uuid) {
            lastIpCalls++;
            return delegate.lastIp(uuid);
        }
        @Override public List<PlayerIdentity> alts(String ip) { return delegate.alts(ip); }
        @Override public int purgeExpired() { return delegate.purgeExpired(); }
        @Override public void setLanguage(UUID uuid, String language) { delegate.setLanguage(uuid, language); }
        @Override public Optional<String> language(UUID uuid) { return delegate.language(uuid); }
        @Override public void close() { delegate.close(); }
    }
}
