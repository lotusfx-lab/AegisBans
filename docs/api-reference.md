# API reference

The public API lives in `aegisbans-api` (`dev.aegisbans.api`). It is platform-neutral and depends only on the JDK.

```xml
<dependency>
  <groupId>dev.aegisbans</groupId>
  <artifactId>aegisbans-api</artifactId>
  <version>1.0.0</version>
  <scope>provided</scope>
</dependency>
```

All API objects are thread-safe. Methods that touch the database do so synchronously on the calling thread.

---

## AegisApiProvider

Static entry point when you do not want a dependency on the platform plugin class.

| Method | Returns | Notes |
| --- | --- | --- |
| `api()` | `Optional<AegisApi>` | Empty until AegisBans enables. |
| `require()` | `AegisApi` | Throws `IllegalStateException` when AegisBans is absent/disabled. |
| `register(AegisApi)` | `void` | Internal - called by the platform plugin. |
| `unregister(AegisApi)` | `void` | Internal - called by the platform plugin. |

On Bukkit/Paper the same instance is available through `Bukkit.getServicesManager().load(AegisApi.class)`.

```java
AegisApi api = AegisApiProvider.require();
```

---

## AegisApi

```java
public interface AegisApi {
    String version();
    Punishment punish(PunishmentRequest request);
    boolean undo(UUID id);
    int undo(PunishmentType type, TargetType targetType, String target);
    Optional<Punishment> activeBan(PlayerIdentity identity);
    Optional<Punishment> activeBan(PlayerIdentity identity, Instant now);
    Optional<Punishment> activeMute(PlayerIdentity identity);
    Optional<Punishment> activeMute(PlayerIdentity identity, Instant now);
    int activeWarnCount(PlayerIdentity identity);
    int activeWarnCount(PlayerIdentity identity, Instant now);
    List<Punishment> history(TargetType targetType, String target);
    List<PlayerIdentity> alts(String ip);
    Optional<String> language(UUID playerUuid);
    void setLanguage(UUID playerUuid, String locale);
    <T extends AegisEvent> AegisSubscription subscribe(Class<T> eventType, Consumer<T> listener);
}
```

### Method details

| Method | Description |
| --- | --- |
| `version()` | Running AegisBans version, e.g. `1.0.0`. |
| `punish(PunishmentRequest)` | Stores a punishment, updates the cache and fires `PunishmentCreatedEvent`. Returns the stored record with its generated id and issue time. Throws `IllegalStateException` if the database fails. |
| `undo(UUID)` | Deactivates one record. `false` if it was unknown or already inactive. Fires `PunishmentRevokedEvent` with the id. |
| `undo(type, targetType, target)` | Deactivates all matching active records, returns the count. Fires one event with the type/target. |
| `activeBan(identity[, now])` | Newest active ban for the UUID, or for the identity's IP when `settings.enforce-ip-bans` is on. Cache-backed. `now` lets you test expiry at a chosen instant. |
| `activeMute(identity[, now])` | Same for mutes (`enforce-ip-mutes`). |
| `activeWarnCount(identity[, now])` | Count of non-expired player warnings. |
| `history(targetType, target)` | Newest first. The SQL backend returns at most 200 rows. |
| `alts(ip)` | Known accounts that used the address, up to 100. |
| `language(uuid)` | Saved preference, normalized lowercase (e.g. `pt_br`). |
| `setLanguage(uuid, locale)` | Saves a preference; a null UUID is ignored. |
| `subscribe(type, listener)` | See [Events](#events). |

### Example

```java
AegisApi api = AegisApiProvider.require();

PlayerIdentity player = new PlayerIdentity("Notch", uuid, "1.2.3.4");
if (api.activeBan(player).isEmpty()) {
    api.punish(new PunishmentRequest(
            PunishmentType.WARN, TargetType.PLAYER, uuid.toString(),
            "Please read the rules", Duration.ofDays(7), "MyPlugin", null, "lobby-1"));
}

int warns = api.activeWarnCount(player);
```

---

## Events

### AegisEvent

Marker interface implemented by every API event.

```java
Instant timestamp();
```

### PunishmentCreatedEvent

```java
public record PunishmentCreatedEvent(Punishment punishment, Instant timestamp) implements AegisEvent {
    public PunishmentCreatedEvent(Punishment punishment);
}
```

Fired after the record is stored and the cache updated. Kicks also fire it (they are deactivated immediately afterwards).

### PunishmentRevokedEvent

```java
public record PunishmentRevokedEvent(UUID id, PunishmentType type, TargetType targetType,
                                     String target, Instant timestamp) implements AegisEvent {
    public PunishmentRevokedEvent(UUID id);
    public PunishmentRevokedEvent(PunishmentType type, TargetType targetType, String target);
}
```

`id` is set for single revocations; `type`/`targetType`/`target` for bulk revocations.

### AegisSubscription

```java
void unsubscribe();
default void close() { unsubscribe(); }   // AutoCloseable
```

### Listening example

```java
try (AegisSubscription sub = api.subscribe(PunishmentCreatedEvent.class, event -> {
    getLogger().info("New " + event.punishment().type().id()
            + " on " + event.punishment().target());
})) {
    // ... do work while listening
}
```

Listeners run synchronously on the publishing thread. Exceptions thrown by a listener are caught and ignored by the event bus.

---

## Value types

### PunishmentType

```
BAN, IPBAN, MUTE, IPMUTE, WARN, IPWARN, KICK, IPKICK
```

| Method | Returns | Notes |
| --- | --- | --- |
| `id()` | `String` | Lowercase command id, e.g. `ipban`. |
| `isIp()` | `boolean` | IP variant. |
| `isBan()` / `isMute()` / `isWarn()` / `isKick()` | `boolean` | Family check (includes the IP variant). |
| `fromId(String)` | `Optional<PunishmentType>` | Case-insensitive, accepts `-`/`_`. |

### TargetType

```
PLAYER, IP
```

| Method | Notes |
| --- | --- |
| `dbValue()` | `PLAYER` or `IP`. |
| `fromDb(String)` | Parses a stored value, defaulting to `PLAYER`. |

### PlayerIdentity

```java
public record PlayerIdentity(String name, UUID uuid, String ip)
```

| Method | Notes |
| --- | --- |
| `withIp(String)` | Copy with a different IP. |
| `targetKey()` | UUID string, or the name when the UUID is unknown. This is the punishment target for players. |

### PunishmentRequest

```java
public record PunishmentRequest(PunishmentType type, TargetType targetType, String target,
                                String reason, Duration duration, String operatorName,
                                UUID operatorUuid, String origin)
```

- `target`: UUID string for players, IP for IP targets.
- `duration`: `null` means permanent.
- `origin`: server/instance name for auditing.

### Punishment

Immutable record-like value object (final class).

Constructor:

```java
Punishment(UUID id, TargetType targetType, String target, PunishmentType type, String reason,
           String operatorName, UUID operatorUuid, Instant issuedAt, Duration duration,
           boolean active, String origin)
```

| Method | Returns |
| --- | --- |
| `id()` | `UUID` |
| `targetType()` / `target()` | What was punished |
| `type()` | `PunishmentType` |
| `reason()` | Never null (`No reason given`) |
| `operatorName()` / `operatorUuid()` | Who issued it (`CONSOLE`, null UUID for console) |
| `issuedAt()` | `Instant` |
| `duration()` | `Duration` or null for permanent |
| `active()` | Still enforced |
| `origin()` | Server name |
| `isPermanent()` | `duration() == null` |
| `expiresAt()` | `Instant` or null |
| `isExpired(Instant now)` | Expiry check |
| `deactivated()` | Copy with `active = false` |

---

## Lifecycle

1. AegisBans enables and calls `AegisApiProvider.register(...)`.
2. Your plugin enables with `depend: [AegisBans]` (or checks `AegisApiProvider.api()` with `softdepend`) and calls `require()`.
3. On `/aegisbans reload` the platform rebuilds the core and republishes the new API instance - do not cache an `AegisApi` reference forever; call `require()` when you need it, or listen to your own reload trigger.
4. When AegisBans disables, the provider is cleared; outstanding subscriptions simply stop receiving events.

## API stability

The `aegisbans-api` module is the stable surface. Everything in `aegisbans-core` (services, storage, cache) is internal and may change between versions.
