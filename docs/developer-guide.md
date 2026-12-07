# AegisBans developer guide

How the plugin is built, where things live, and how to extend it or write an add-on.

- [Architecture](#architecture)
- [Module and package map](#module-and-package-map)
- [Request flow](#request-flow)
- [Threading model](#threading-model)
- [Caching](#caching)
- [Messages and languages](#messages-and-languages)
- [Database schema](#database-schema)
- [Building from source](#building)
- [Using the API](#using-the-api)
- [Events](#events)
- [Extending AegisBans](#extending-aegisbans)
- [Testing](#testing)
- [Code conventions](#code-conventions)

## Architecture

AegisBans is a multi-module Maven project:

```
aegisbans-api     value types, AegisApi, events, AegisApiProvider   (no platform code)
aegisbans-core    domain + storage + messages + command dispatcher   (no Minecraft code)
aegisbans-bukkit  Paper adapter: commands, listeners, PAPI, plugin bootstrap
aegisbans-velocity Velocity adapter: commands, listeners, plugin bootstrap
```

Rules that keep the design clean:

- `core` never imports `org.bukkit.*` or `com.velocitypowered.*`. Anything platform-specific goes through the small interfaces `Actor`, `PlayerResolver` and `PlatformHook`.
- `api` depends on nothing but the JDK. Other plugins compile against it without pulling H2, MySQL, HikariCP or Minecraft.
- Both platform jars shade `api` + `core` + the database libraries, so one jar is all a server needs. Adventure, PlaceholderAPI and the platform API stay `provided`.

## Module and package map

### aegisbans-api - `dev.aegisbans.api`

| Type | Purpose |
| --- | --- |
| `AegisApi` | Public facade for queries, mutations, language and subscriptions |
| `AegisApiProvider` | Process-wide static holder: `api()`, `require()`, `register()`, `unregister()` |
| `AegisEvent` | Marker interface with `timestamp()` |
| `PunishmentCreatedEvent` | Record fired after a punishment is stored |
| `PunishmentRevokedEvent` | Record fired after removals (by id or by type/target) |
| `AegisSubscription` | `AutoCloseable` listener handle |
| `Punishment`, `PlayerIdentity`, `PunishmentRequest`, `PunishmentType`, `TargetType` | Immutable value types |

### aegisbans-core - `dev.aegisbans.core`

| Package | Classes |
| --- | --- |
| `dev.aegisbans.core` | `AegisCore` (wiring), `CommandDispatcher`, `CommandResult`, `PunishmentService`, `PunishmentCache`, `IdentityService`, `LanguageService`, `Messages`, `PluginConfig`, `DurationParser`, `TimeUtil`, `NetUtil`, `Templates`, `WarnEscalation`, `Actor`, `PlayerResolver`, `PlatformHook` |
| `.api` | `AegisApiImpl`, `EventBus` |
| `.storage` | `PunishmentStorage` (contract), `MemoryPunishmentStorage`, `SqlPunishmentStorage`, `StorageFactory` |
| `.text` | `PlaceholderResolver` |
| `.web` | `WebServer` (dashboard + JSON API), `WebThemes` |
| `.util` | `TtlCache` |

### aegisbans-bukkit - `dev.aegisbans.bukkit`

`AegisBansBukkit` (bootstrap), `BukkitActor`, `BukkitPlatformHook`, `BukkitPlayerResolver`, `command.BukkitCommand`, `listener.JoinListener`, `listener.ChatListener`, `placeholder.AegisBansExpansion`, `placeholder.BukkitPlaceholderResolver`, `placeholder.PapiSupport`, `menu.GuiMenu`, `menu.GuiListener`, `scheduler.PlatformTasks` (Paper/Folia abstraction).

### aegisbans-velocity - `dev.aegisbans.velocity`

`AegisBansVelocity` (bootstrap), `VelocityActor`, `VelocityPlatformHook`, `VelocityPlayerResolver`, `command.VelocityCommand`, `listener.JoinListener`, `listener.ChatListener`.

## Request flow

### A command

```
platform command executor
  └─ new PlatformActor(sender)            (locale, permissions, Audience)
  └─ CommandDispatcher.dispatch(actor, label, args)
       ├─ parse target with PlayerResolver (online player / stored identity / UUID / IP)
       ├─ check permissions via Actor and exemption via PlatformHook
       ├─ PunishmentService.punish(request)
       │    ├─ PunishmentStorage.add(...)              (JDBC or memory)
       │    ├─ PunishmentCache.onPunish(...)            (immediate local visibility)
       │    └─ EventBus.publish(PunishmentCreatedEvent)
       ├─ PlatformHook.kick/message                   (enforcement)
       └─ returns CommandResult(message)
  └─ actor.sendMessage(result.message())
```

### A join

```
JoinEvent
  ├─ record identity (async on Bukkit, background task on Velocity)
  └─ PunishmentService.activeBan(identity)  ──> PunishmentCache (no SQL)
       └─ if active: kick/deny with the player's language
```

### Chat

`AsyncPlayerChatEvent` / `PlayerChatEvent` → `activeMute(identity)` from the cache → cancel and message.

## Threading model

| Work | Thread |
| --- | --- |
| Commands | The platform's command thread |
| Join ban checks | Cache read on the platform thread; kick on the player's thread (Bukkit) |
| Identity persistence | Async (Bukkit scheduler / Velocity scheduler) |
| Chat mute checks | The chat event thread (cache-only); Bukkit sends the message on the player's thread |
| SQL | The calling thread (never fire-and-forget) |
| Cache refresh | Daemon thread `AegisBans-cache-refresh` |
| API event listeners | Whatever thread published the event |
| GUI open/click | The player's region thread |

On **Folia** there is no global main thread. `PlatformTasks` detects Folia at runtime and routes work to `AsyncScheduler`, `GlobalRegionScheduler` or the player's `EntityScheduler` through reflection; on classic Paper it uses the standard scheduler. GUI inventories and kicks always run on the player's owning thread.

`PunishmentCache` reads are lock-free (`ConcurrentHashMap` + a volatile snapshot). Writes and refreshes take a short write lock. Event listeners run synchronously, so keep them quick.

## Caching

- `PunishmentCache` keeps a snapshot of active bans, IP-bans, mutes, IP-mutes and warnings. Entries are compact records (UUID, enum, target, primitive epoch seconds, reason). A full `Punishment` is built only when a lookup hits. Expired entries are evicted on access. The snapshot is rebuilt every `cache-refresh-seconds` (one SQL query), reconciling writes from other instances.
- `IdentityService` caches UUID → name/IP, name → UUID, language preferences, and short-lived negative lookups (`TtlCache`, 30 s).
- Hard caps (`cache-max-entries`, `identity-cache-max-entries`) keep the heap bounded; eviction drops half of the entries when the cap is exceeded.

## Messages and languages

`Messages` loads `messages.yml` (English) and `messages_<code>.yml` from the data folder. Only the default locale is parsed at startup; the rest load on first use. Lookups resolve `es_mx` → `es_mx`, then `es`, then the default, then English for missing keys.

Templates use Adventure's `LegacyComponentSerializer` (`&` codes). `{placeholder}` values are replaced with sentinel tokens before deserialization and injected afterwards as literal Components, so player input cannot inject colour codes. The same mechanism accepts `Component` values (used for nested messages such as `help.line`).

Platform adapters may expand PlaceholderAPI tokens in the resulting Component (`BukkitPlaceholderResolver`).

## Database schema

Created automatically. Column types are portable across H2 and MySQL.

```sql
CREATE TABLE punishments (
  id VARCHAR(36) PRIMARY KEY,
  target_type VARCHAR(8) NOT NULL,     -- PLAYER | IP
  target VARCHAR(64) NOT NULL,         -- UUID string or IP
  type VARCHAR(16) NOT NULL,           -- ban, ipban, mute, ipmute, warn, ipwarn, kick, ipkick
  reason VARCHAR(512),
  operator_name VARCHAR(64),
  operator_key VARCHAR(64),            -- lowercase operator name (indexed)
  operator_uuid VARCHAR(36),
  issued_at BIGINT NOT NULL,           -- epoch seconds
  duration_seconds BIGINT,            -- NULL = permanent
  active BOOLEAN NOT NULL,
  origin VARCHAR(64)                  -- server name
);

CREATE TABLE identities (
  uuid VARCHAR(36) PRIMARY KEY,
  name VARCHAR(64) NOT NULL,
  name_key VARCHAR(64),               -- lowercase name (indexed)
  ip VARCHAR(64),
  last_seen BIGINT NOT NULL
);

CREATE TABLE languages (
  uuid VARCHAR(36) PRIMARY KEY,
  language VARCHAR(16) NOT NULL
);
```

`SqlPunishmentStorage` also creates indexes on `(active, type, target_type, target)`, `operator_key`, `name_key` and `ip`. Upserts use `MERGE` on H2 and `ON DUPLICATE KEY UPDATE` on MySQL.

## Building

Requirements: **JDK 21+**, Maven 3.9+.

```sh
mvn clean package        # all modules + tests
mvn -pl aegisbans-core test   # one module
mvn install              # publishes the API to your local repository
```

Artifacts:

- `aegisbans-api/target/aegisbans-api-1.0.0.jar`
- `aegisbans-core/target/aegisbans-core-1.0.0.jar`
- `aegisbans-bukkit/target/AegisBans-Bukkit-1.0.0.jar` (shaded)
- `aegisbans-velocity/target/AegisBans-Velocity-1.0.0.jar` (shaded)

The produced jars target Java 16 bytecode so they run on Paper 1.16.5; the toolchain itself needs Java 21.

## Using the API

Add the dependency (after `mvn install`):

```xml
<dependency>
  <groupId>dev.aegisbans</groupId>
  <artifactId>aegisbans-api</artifactId>
  <version>1.0.0</version>
  <scope>provided</scope>
</dependency>
```

Declare `depend: [AegisBans]` in `plugin.yml` (or the Velocity plugin dependency) and obtain the API:

```java
AegisApi api = AegisApiProvider.require();
// or on Bukkit: Bukkit.getServicesManager().load(AegisApi.class)
```

Minimal example:

```java
PlayerIdentity target = new PlayerIdentity("Notch", uuid, "1.2.3.4");
Optional<Punishment> ban = api.activeBan(target);

Punishment created = api.punish(new PunishmentRequest(
        PunishmentType.MUTE, TargetType.PLAYER, uuid.toString(),
        "spam", Duration.ofHours(1), "MyPlugin", null, "my-server"));

api.undo(created.id());
api.undo(PunishmentType.MUTE, TargetType.PLAYER, uuid.toString());
```

The full surface is in the [API reference](api-reference.md).

## Events

```java
AegisSubscription subscription = api.subscribe(PunishmentCreatedEvent.class, event -> {
    Punishment punishment = event.punishment();
    getLogger().info(punishment.type().id() + " -> " + punishment.target());
});

// Later
subscription.close();
```

- `PunishmentCreatedEvent(Punishment punishment, Instant timestamp)` fires for every stored punishment, including kicks (which are deactivated immediately).
- `PunishmentRevokedEvent(UUID id, PunishmentType type, TargetType targetType, String target, Instant timestamp)`: `id` is set for single revocations, the type/target fields for bulk ones.

Listener exceptions are caught by the `EventBus` and never break the punishment.

## Extending AegisBans

### Add a new platform (e.g. BungeeCord)

1. Create a module depending on `aegisbans-core`.
2. Implement `Actor` (`name`, `uuid`, `hasPermission`, `sendMessage(Component)`, `locale`), `PlayerResolver` (`resolve`, `online`) and `PlatformHook` (`kick`, `kickIp`, `message`, `broadcast`, `hasPermission`, `locale`).
3. Bootstrap `AegisCore` with those implementations plus your `config.yml`/`messages.yml` resources.
4. Register commands and listeners, then `AegisApiProvider.register(core.api())` on enable and `unregister` on disable.

### Add a punishment type

1. Add the constant to `PunishmentType` (and its `isX` helpers).
2. Route it in `CommandDispatcher.dispatch`.
3. Add message keys (`help.<type>` etc.) to every `messages*.yml`.
4. Add the command alias in `plugin.yml` (Bukkit) and `AegisBansVelocity.COMMANDS` (Velocity).
5. Add the permission to `plugin.yml` and `aegisbans.<type>` checks are automatic.

### Add a language

Drop `messages_<code>.yml` into `aegisbans-core/src/main/resources/`, add the code to `Messages.BUNDLED` if it should be bundled, and keep the key set identical to `messages.yml` - `MessagesTest.everyBundledTranslationCoversAllKeys` enforces this.

## Testing

JUnit 5. Useful fakes:

- `MemoryPunishmentStorage` - no database.
- `SqlPunishmentStorage` with `jdbc:h2:mem:<random>;DB_CLOSE_DELAY=-1` - real SQL without a file.
- `CountingStorage` in `OptimizationTest` - proves hot paths never query storage.
- Stub `Actor`, `PlayerResolver` and `PlatformHook` in `CommandDispatcherTest`.

Existing test groups: duration parsing, ban/unban, expiry, IP-alts, mutes, SQL round-trips, cache hits, identity caps, lazy locales, locale fallbacks, translation completeness and the public API.

```sh
mvn test
```

## Code conventions

- Java 16 language level (records, pattern matching for `instanceof`, switch expressions, text blocks).
- Immutable value types; `Optional` for lookups; records for API payloads.
- No platform imports in `core`.
- Every message is a Component built from `Messages`, never a raw legacy string.
- Storage methods are synchronous and must be safe to call from any thread.
