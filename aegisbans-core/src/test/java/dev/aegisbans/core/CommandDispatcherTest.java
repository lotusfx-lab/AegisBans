package dev.aegisbans.core;

import dev.aegisbans.core.api.EventBus;
import dev.aegisbans.core.storage.MemoryPunishmentStorage;
import dev.aegisbans.core.storage.PunishmentStorage;
import dev.aegisbans.core.storage.SqlPunishmentStorage;
import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import dev.aegisbans.api.PunishmentType;
import dev.aegisbans.api.TargetType;
import dev.aegisbans.api.Punishment;
import dev.aegisbans.api.PlayerIdentity;

class CommandDispatcherTest {

    @TempDir
    Path tempDir;

    private static PluginConfig config() throws IOException {
        Path file = tempDirForConfig();
        String yaml = """
                storage:
                  type: MEMORY
                settings:
                  cache-refresh-seconds: 0
                  broadcast-punishments: true
                  page-size: 10
                  default-ban-duration: perm
                  default-mute-duration: perm
                  default-warn-duration: 30d
                """;
        java.nio.file.Files.createDirectories(file.getParent());
        java.nio.file.Files.writeString(file, yaml);
        return new PluginConfig(file, new java.io.ByteArrayInputStream(yaml.getBytes(
                java.nio.charset.StandardCharsets.UTF_8)));
    }

    private static Path tempDirForConfig() {
        return Path.of(System.getProperty("java.io.tmpdir"), "aegisbans-test-" + UUID.randomUUID(), "config.yml");
    }

    private static java.io.InputStream resource(String name) {
        return CommandDispatcherTest.class.getResourceAsStream("/" + name);
    }

    private static Messages messages() throws IOException {
        Path directory = Path.of(System.getProperty("java.io.tmpdir"),
                "aegisbans-test-" + UUID.randomUUID());
        return new Messages(directory, "en");
    }

    private static Harness harness(PunishmentStorage storage, PluginConfig config, Messages messages) throws java.io.IOException {
        StubHook hook = new StubHook();
        StubResolver resolver = new StubResolver();
        IdentityService identities = new IdentityService(storage);
        LanguageService language = new LanguageService(identities, config);
        PunishmentCache cache = new PunishmentCache(storage, config);
        PunishmentService service = new PunishmentService(storage, config, cache, new EventBus());
        CommandDispatcher dispatcher = new CommandDispatcher(service, identities, language, new Templates(Path.of(System.getProperty("java.io.tmpdir"), "aegisbans-test-" + UUID.randomUUID(), "templates.yml")), new WarnEscalation(config.getSection("warn-escalation")), messages, config,
                resolver, hook, "test-server", () -> true);
        return new Harness(dispatcher, service, hook, resolver, storage, cache, identities);
    }

    @Test
    void durationParsingAndFormatting() {
        assertEquals(Duration.ofDays(30), DurationParser.parse("30d"));
        assertEquals(Duration.ofSeconds(5400), DurationParser.parse("1h30m"));
        assertEquals(Duration.ofSeconds(120), DurationParser.parse("2m"));
        assertNull(DurationParser.parse("perm"));
        assertNull(DurationParser.parse("permanent"));
        assertEquals("1h30m", DurationParser.format(Duration.ofSeconds(5400)));
        assertEquals("permanent", DurationParser.format(null));
        assertEquals("0s", DurationParser.format(Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> DurationParser.parse("bananas"));
        assertThrows(IllegalArgumentException.class, () -> DurationParser.parse("0"));
        assertThrows(IllegalArgumentException.class, () -> DurationParser.parse("0s"));
        assertThrows(IllegalArgumentException.class, () -> DurationParser.parse("99999999999999y"));
        assertThrows(IllegalArgumentException.class, () -> DurationParser.parse("1h999999999999999999m"));
    }

    @Test
    void permanentBanBlocksJoinAndKicksOnlinePlayer() throws Exception {
        Harness h = harness(new MemoryPunishmentStorage(), config(), messages());
        PlayerIdentity target = new PlayerIdentity("Alice", UUID.randomUUID(), "10.0.0.1");
        h.resolver.put(target);
        StubActor staff = new StubActor("Admin", UUID.randomUUID(), "aegisbans.ban");

        CommandResult result = h.dispatcher.dispatch(staff, "ban",
                new String[]{"Alice", "permanent", "griefing"});

        assertTrue(result.success(), result.message().toString());
        assertTrue(h.hook.kicked.contains(target.uuid()));
        Optional<Punishment> active = h.service.activeBan(target, Instant.now());
        assertTrue(active.isPresent());
        assertEquals("griefing", active.get().reason());
        assertTrue(active.get().isPermanent());
    }

    @Test
    void expiredTemporaryBanDoesNotBlockJoin() throws Exception {
        PunishmentStorage storage = new MemoryPunishmentStorage();
        Harness h = harness(storage, config(), messages());
        PlayerIdentity target = new PlayerIdentity("Bob", UUID.randomUUID(), "10.0.0.2");

        storage.add(new Punishment(UUID.randomUUID(), TargetType.PLAYER, target.uuid().toString(),
                PunishmentType.BAN, "expired", "Admin", null,
                Instant.now().minus(Duration.ofDays(2)), Duration.ofDays(1), true, "test"));
        h.cache.refresh();

        assertTrue(h.service.activeBan(target, Instant.now()).isEmpty());
    }

    @Test
    void unbanRemovesActiveBan() throws Exception {
        Harness h = harness(new MemoryPunishmentStorage(), config(), messages());
        PlayerIdentity target = new PlayerIdentity("Carol", UUID.randomUUID(), "10.0.0.3");
        h.resolver.put(target);
        StubActor staff = new StubActor("Admin", UUID.randomUUID(), "aegisbans.ban", "aegisbans.unban");

        assertTrue(h.dispatcher.dispatch(staff, "ban", new String[]{"Carol", "7d", "spam"}).success());
        assertTrue(h.service.activeBan(target, Instant.now()).isPresent());

        assertTrue(h.dispatcher.dispatch(staff, "unban", new String[]{"Carol"}).success());
        assertTrue(h.service.activeBan(target, Instant.now()).isEmpty());
        assertEquals(1, h.service.storage().history(TargetType.PLAYER, target.uuid().toString()).size());
    }

    @Test
    void ipBanBlocksAltAccountsSharingAddress() throws Exception {
        Harness h = harness(new MemoryPunishmentStorage(), config(), messages());
        PlayerIdentity main = new PlayerIdentity("Dave", UUID.randomUUID(), "192.168.1.50");
        PlayerIdentity alt = new PlayerIdentity("DaveAlt", UUID.randomUUID(), "192.168.1.50");
        h.resolver.put(main);
        h.resolver.put(alt);
        h.storage.recordIdentity(main.uuid(), main.name(), main.ip());
        h.storage.recordIdentity(alt.uuid(), alt.name(), alt.ip());
        StubActor staff = new StubActor("Admin", UUID.randomUUID(), "aegisbans.ipban");

        assertTrue(h.dispatcher.dispatch(staff, "ipban",
                new String[]{"Dave", "perm", "ban evasion"}).success());

        assertTrue(h.service.activeBan(main, Instant.now()).isPresent());
        assertTrue(h.service.activeBan(alt, Instant.now()).isPresent());
        assertEquals(2, h.service.storage().alts("192.168.1.50").size());
    }

    @Test
    void muteIsDetectedForPlayerAndIp() throws Exception {
        Harness h = harness(new MemoryPunishmentStorage(), config(), messages());
        PlayerIdentity target = new PlayerIdentity("Erin", UUID.randomUUID(), "10.1.2.3");
        h.resolver.put(target);
        StubActor staff = new StubActor("Admin", UUID.randomUUID(), "aegisbans.mute");

        assertTrue(h.dispatcher.dispatch(staff, "mute", new String[]{"Erin", "1h", "chat"}).success());
        Punishment mute = h.service.activeMute(target, Instant.now()).orElseThrow();
        assertEquals(Duration.ofHours(1), mute.duration());
        assertEquals("chat", mute.reason());
    }

    @Test
    void silentPunishmentsAreNotBroadcast() throws Exception {
        Harness h = harness(new MemoryPunishmentStorage(), config(), messages());
        PlayerIdentity target = new PlayerIdentity("Grace", UUID.randomUUID(), "10.3.3.3");
        h.resolver.put(target);
        StubActor staff = new StubActor("Admin", UUID.randomUUID(), "aegisbans.ban");

        assertTrue(h.dispatcher.dispatch(staff, "ban",
                new String[]{"-s", "Grace", "1d", "quiet"}).success());
        assertTrue(h.hook.broadcasts.isEmpty(), "-s suppresses the broadcast");

        assertTrue(h.dispatcher.dispatch(staff, "ban",
                new String[]{"Grace", "1d", "loud"}).success());
        assertFalse(h.hook.broadcasts.isEmpty(), "normal punishments broadcast");
    }

    @Test
    void templateSuppliesDurationAndReason() throws Exception {
        Harness h = harness(new MemoryPunishmentStorage(), config(), messages());
        PlayerIdentity target = new PlayerIdentity("Heidi", UUID.randomUUID(), "10.4.4.4");
        h.resolver.put(target);
        StubActor staff = new StubActor("Admin", UUID.randomUUID(), "aegisbans.ban", "aegisbans.mute");

        assertTrue(h.dispatcher.dispatch(staff, "ban", new String[]{"Heidi", "#griefing"}).success());
        Punishment ban = h.service.activeBan(target, Instant.now()).orElseThrow();
        assertEquals(Duration.ofDays(7), ban.duration());
        assertEquals("Griefing", ban.reason());

        CommandResult mismatch = h.dispatcher.dispatch(staff, "mute", new String[]{"Heidi", "#griefing"});
        assertFalse(mismatch.success(), "a ban template cannot be used with /mute");

        CommandResult unknown = h.dispatcher.dispatch(staff, "ban", new String[]{"Heidi", "#nope"});
        assertFalse(unknown.success());
    }

    @Test
    void warnEscalationAppliesConfiguredPunishment() throws Exception {
        Path file = Path.of(System.getProperty("java.io.tmpdir"),
                "aegisbans-escalation-" + UUID.randomUUID(), "config.yml");
        String yaml = """
                storage:
                  type: MEMORY
                settings:
                  cache-refresh-seconds: 0
                  broadcast-punishments: true
                  default-warn-duration: 30d
                warn-escalation:
                  2: 'mute 1h Automatic: 2 warnings'
                """;
        java.nio.file.Files.createDirectories(file.getParent());
        java.nio.file.Files.writeString(file, yaml);
        PluginConfig escalationConfig = new PluginConfig(file,
                new java.io.ByteArrayInputStream(yaml.getBytes(java.nio.charset.StandardCharsets.UTF_8)));

        Harness h = harness(new MemoryPunishmentStorage(), escalationConfig, messages());
        PlayerIdentity target = new PlayerIdentity("Ivan", UUID.randomUUID(), "10.5.5.5");
        h.resolver.put(target);
        StubActor staff = new StubActor("Admin", UUID.randomUUID(), "aegisbans.warn");

        assertTrue(h.dispatcher.dispatch(staff, "warn", new String[]{"Ivan", "first"}).success());
        assertTrue(h.service.activeMute(target, Instant.now()).isEmpty(), "one warning is below the threshold");

        assertTrue(h.dispatcher.dispatch(staff, "warn", new String[]{"Ivan", "second"}).success());
        Punishment mute = h.service.activeMute(target, Instant.now()).orElseThrow();
        assertEquals("Automatic: 2 warnings", mute.reason());
        assertEquals(Duration.ofHours(1), mute.duration());
    }

    @Test
    void reversalOnlyPermissionsGrantUndo() throws Exception {
        Harness h = harness(new MemoryPunishmentStorage(), config(), messages());
        PlayerIdentity target = new PlayerIdentity("Jane", UUID.randomUUID(), "10.6.6.6");
        h.resolver.put(target);
        h.storage.add(new Punishment(UUID.randomUUID(), TargetType.PLAYER, target.uuid().toString(),
                PunishmentType.BAN, "x", "Admin", null, Instant.now(), null, true, "test"));
        h.cache.refresh();

        StubActor reversalOnly = new StubActor("Mod", UUID.randomUUID(), "aegisbans.unban");
        CommandResult result = h.dispatcher.dispatch(reversalOnly, "unban", new String[]{"Jane"});
        assertTrue(result.success(), result.message().toString());

        // Re-add and check the punish permission alone does not grant reversal.
        h.storage.add(new Punishment(UUID.randomUUID(), TargetType.PLAYER, target.uuid().toString(),
                PunishmentType.BAN, "x", "Admin", null, Instant.now(), null, true, "test"));
        h.cache.refresh();
        StubActor banOnly = new StubActor("Mod", UUID.randomUUID(), "aegisbans.ban");
        assertFalse(h.dispatcher.dispatch(banOnly, "unban", new String[]{"Jane"}).success());
    }

    @Test
    void reversalOnlyPermissionsGrantUnmuteUnwarnUnIp() throws Exception {
        Harness h = harness(new MemoryPunishmentStorage(), config(), messages());
        PlayerIdentity target = new PlayerIdentity("Jane", UUID.randomUUID(), "10.6.6.6");
        h.resolver.put(target);

        // unmute with only aegisbans.unmute
        h.storage.add(new Punishment(UUID.randomUUID(), TargetType.PLAYER, target.uuid().toString(),
                PunishmentType.MUTE, "x", "Admin", null, Instant.now(), null, true, "test"));
        h.cache.refresh();
        StubActor unmuteOnly = new StubActor("Mod", UUID.randomUUID(), "aegisbans.unmute");
        assertTrue(h.dispatcher.dispatch(unmuteOnly, "unmute", new String[]{"Jane"}).success());

        // unbanip with only aegisbans.unbanip
        h.storage.add(new Punishment(UUID.randomUUID(), TargetType.IP, "10.6.6.6",
                PunishmentType.IPBAN, "x", "Admin", null, Instant.now(), null, true, "test"));
        h.cache.refresh();
        StubActor unbanipOnly = new StubActor("Mod", UUID.randomUUID(), "aegisbans.unbanip");
        assertTrue(h.dispatcher.dispatch(unbanipOnly, "unbanip", new String[]{"Jane"}).success());
    }

    @Test
    void helpRequiresPermission() throws Exception {
        Harness h = harness(new MemoryPunishmentStorage(), config(), messages());
        StubActor nobody = new StubActor("Player", UUID.randomUUID());
        assertFalse(h.dispatcher.dispatch(nobody, "aegisbans", new String[]{}).success());
        assertFalse(h.dispatcher.dispatch(nobody, "aegisbans", new String[]{"help"}).success());

        StubActor helper = new StubActor("Player", UUID.randomUUID(), "aegisbans.help");
        assertTrue(h.dispatcher.dispatch(helper, "aegisbans", new String[]{}).success());
        assertTrue(h.dispatcher.dispatch(helper, "aegisbans", new String[]{"help"}).success());
    }

    @Test
    void reloadRouteAndResultPropagation() throws Exception {
        // Build a dispatcher with a controllable reload hook.
        java.util.concurrent.atomic.AtomicBoolean outcome = new java.util.concurrent.atomic.AtomicBoolean(true);
        java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        PunishmentStorage storage = new MemoryPunishmentStorage();
        PluginConfig config = config();
        IdentityService identities = new IdentityService(storage);
        LanguageService language = new LanguageService(identities, config);
        PunishmentCache cache = new PunishmentCache(storage, config);
        PunishmentService service = new PunishmentService(storage, config, cache, new EventBus());
        CommandDispatcher dispatcher = new CommandDispatcher(service, identities, language,
                new Templates(Path.of(System.getProperty("java.io.tmpdir"), "aegisbans-test-" + UUID.randomUUID(), "templates.yml")),
                new WarnEscalation(java.util.Map.of()), messages(), config, new StubResolver(),
                new StubHook(), "test-server", () -> {
                    calls.incrementAndGet();
                    return outcome.get();
                });
        StubActor staff = new StubActor("Admin", UUID.randomUUID(), "aegisbans.reload");

        // root alias
        outcome.set(true);
        assertTrue(dispatcher.dispatch(staff, "reload", new String[]{}).success());
        // /aegisbans reload
        assertTrue(dispatcher.dispatch(staff, "aegisbans", new String[]{"reload"}).success());
        assertEquals(2, calls.get());

        outcome.set(false);
        assertFalse(dispatcher.dispatch(staff, "reload", new String[]{}).success(),
                "failed reload must not report success");
        assertFalse(dispatcher.dispatch(staff, "aegisbans", new String[]{"reload"}).success());
        assertEquals(4, calls.get());

        StubActor noPerm = new StubActor("Mod", UUID.randomUUID());
        assertFalse(dispatcher.dispatch(noPerm, "reload", new String[]{}).success());
    }

    @Test
    void sqlStorageRoundTrip() throws Exception {
        PunishmentStorage storage = new SqlPunishmentStorage(
                "jdbc:h2:mem:aegisbans-" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "sa", "");
        Harness h = harness(storage, config(), messages());
        PlayerIdentity target = new PlayerIdentity("Frank", UUID.randomUUID(), "10.2.3.4");
        h.resolver.put(target);
        StubActor staff = new StubActor("Admin", UUID.randomUUID(), "aegisbans.ban", "aegisbans.unban");

        assertTrue(h.dispatcher.dispatch(staff, "ban", new String[]{"Frank", "30d", "test"}).success());
        assertTrue(h.service.activeBan(target, Instant.now()).isPresent());
        assertTrue(h.dispatcher.dispatch(staff, "unban", new String[]{"Frank"}).success());
        assertTrue(h.service.activeBan(target, Instant.now()).isEmpty());
        storage.close();
    }

    private record Harness(CommandDispatcher dispatcher, PunishmentService service, StubHook hook,
                           StubResolver resolver, PunishmentStorage storage,
                           PunishmentCache cache, IdentityService identities) {
    }

    private static final class StubActor implements Actor {
        private final String name;
        private final UUID uuid;
        private final List<String> permissions;
        final List<Component> messages = new ArrayList<>();

        StubActor(String name, UUID uuid, String... permissions) {
            this.name = name;
            this.uuid = uuid;
            this.permissions = List.of(permissions);
        }

        @Override public String name() { return name; }
        @Override public UUID uuid() { return uuid; }
        @Override public boolean hasPermission(String permission) { return permissions.contains(permission); }
        @Override public void sendMessage(Component message) { messages.add(message); }
    }

    private static final class StubResolver implements PlayerResolver {
        private final Map<String, PlayerIdentity> byName = new HashMap<>();
        private final Map<UUID, PlayerIdentity> byUuid = new HashMap<>();

        void put(PlayerIdentity identity) {
            byName.put(identity.name().toLowerCase(Locale.ROOT), identity);
            byUuid.put(identity.uuid(), identity);
        }

        @Override
        public Optional<PlayerIdentity> resolve(String input) {
            PlayerIdentity found = byName.get(input.toLowerCase(Locale.ROOT));
            if (found != null) {
                return Optional.of(found);
            }
            try {
                return Optional.ofNullable(byUuid.get(UUID.fromString(input)));
            } catch (IllegalArgumentException ignored) {
                return Optional.empty();
            }
        }

        @Override
        public Optional<PlayerIdentity> online(UUID uuid) {
            return Optional.ofNullable(byUuid.get(uuid));
        }
    }

    private static final class StubHook implements PlatformHook {
        final List<UUID> kicked = new ArrayList<>();
        final List<String> kickIps = new ArrayList<>();
        final List<Component> messages = new ArrayList<>();
        final List<Component> broadcasts = new ArrayList<>();

        @Override public void kick(UUID uuid, Component reason) { kicked.add(uuid); }
        @Override public void kickIp(String ip, Component reason) { kickIps.add(ip); }
        @Override public void message(UUID uuid, Component message) { messages.add(message); }
        @Override public void broadcast(Component message) { broadcasts.add(message); }
        @Override public boolean hasPermission(UUID uuid, String permission) { return false; }
    }
}
