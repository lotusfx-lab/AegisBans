# AegisBans

A fresh, multi-platform Minecraft punishment plugin **inspired by [LibertyBans](https://github.com/A248/LibertyBans)**' feature set, but written from scratch. No LibertyBans source code is included or copied — only the ideas (ban/mute/warn/kick, temp punishments, UUID storage, alt-account blocking, shared database, layouts via config).

> Licensing note: LibertyBans is AGPL-3.0. This project is an independent implementation and is MIT-licensed (see `LICENSE`). If you copy actual LibertyBans code, AGPL obligations apply instead.

## Documentation

Complete documentation lives in [`docs/`](docs/README.md):

- **[Server guide](docs/server-guide.md)** - installation, commands, permissions, storage, languages, PlaceholderAPI, troubleshooting
- **[Configuration reference](docs/configuration-reference.md)** - every config option and message key
- **[Developer guide](docs/developer-guide.md)** - architecture, threading, schema, building, extending
- **[API reference](docs/api-reference.md)** - every public API type and method

## What's here

| Module | Purpose |
| --- | --- |
| `aegisbans-api` | Stable public API for other plugins (value types, events, provider) |
| `aegisbans-core` | Platform-free domain, JDBC/in-memory storage, config, messages, shared command dispatcher |
| `aegisbans-bukkit` | Paper adapter for **Minecraft 1.16.5+** (join & chat enforcement) |
| `aegisbans-velocity` | Velocity proxy adapter (login & chat enforcement) |

Both adapters run the **same** command and business logic from `aegisbans-core`.

### Text and platform support

All text is sent as **[Adventure](https://docs.papermc.io/adventure/) `Component`s** through the platform's native `Audience` - no `ChatColor`, no legacy serializer at the API boundary. Paper bundles Adventure natively from **Minecraft 1.16.5** onwards, so the Bukkit jar supports **Paper 1.16.5 and every version above it** (Spigot/Bukkit do not ship Adventure; Paper is required). The core is compiled against Adventure **4.7.0**, the exact version Paper 1.16.5 provides, so the compiler rejects any newer API.

Config messages use `&` colour codes (Adventure's `LegacyComponentSerializer`, present since Adventure 4.0) with `{placeholder}` tokens. Player input is inserted as literal components, so it can never inject colour codes.

The jars target **Java 16** (the maximum runtime for Paper 1.16.5); newer servers run them unchanged. Building requires JDK 21+ and Maven 3.9+.

```
        +-------------------+
        |   aegisbans-core  |   domain / storage / commands
        +---------+---------+
                  |
       +----------+----------+
       |                     |
+-------------+       +--------------+
| Bukkit jar  |       | Velocity jar |
|  (backend)  |       |   (proxy)    |
+-------------+       +--------------+
       |                     |
       +------ shared SQL ---+
              database
```

## Features

- `/ban`, `/ipban`, `/unban`, `/unbanip`
- `/mute`, `/ipmute`, `/unmute`, `/unmuteip`
- `/warn`, `/ipwarn`, `/unwarn`, `/unwarnip`
- `/kick`, `/ipkick` (recorded in history only)
- `/banlist`, `/mutelist`, `/history`, `/warns`, `/blame`, `/alts`
- Temporary punishments (`30d`, `1h30m`, `2w`, `15s`, ...) and permanent (`perm`)
- UUID-based storage; name cache; last-known IP cache; alt-account lookup
- IP-bans/IP-mutes automatically affect accounts sharing the address (configurable)
- Exemption permission (`aegisbans.exempt`), admin bypass (`aegisbans.admin`)
- Configurable default durations, broadcasts, page size and YAML messages
- H2 local file storage or MySQL/MariaDB for proxy + backend sharing
- `/aegisbans reload`, `/aegisbans help`, `/aegisbans templates`, `/aegisbans gui` (Paper)
- Silent punishments (`-s`), punishment templates (`#griefing`) and automatic warn escalation
- Read-only web dashboard + JSON API with selectable themes (`dark`, `light`, `contrast`)
- In-game paginated GUI with click-to-revoke
- Folia support through regionised schedulers (reflective, no hard dependency)
- Optional **Geyser / Floodgate** support for Bedrock players (name-prefix + Floodgate UUID + real-IP recovery + separate IP-punishment controls)
- **PlaceholderAPI** soft dependency: a `%aegisbans_*%` expansion plus PAPI placeholders inside AegisBans' own messages
- **Multi-language messages**: 28 languages bundled (English, Spanish, German, French, Portuguese, Russian, Dutch, Chinese Simplified/Traditional, Italian, Polish, Japanese, Korean, Turkish, Ukrainian, Hindi, Indonesian, Vietnamese, Thai, Arabic, Swedish, Danish, Norwegian, Finnish, Czech, Greek, Hungarian, Romanian), with per-player language selection
- 28 automated tests covering parsing, ban/unban, expiry, IP-alts, mutes, SQL persistence, cache hits, identity caps, lazy locales, locale fallbacks, translation completeness, silent punishments, templates, warn escalation, the web API and the public API

## Build

Requirements: **JDK 21+** and Maven 3.9+ to build (the produced jars run on Java 16+).

```sh
cd aegisbans
mvn clean package
```

Output jars (fully shaded, just drop into `plugins/`):

- `aegisbans-bukkit/target/AegisBans-Bukkit-1.0.0.jar`
- `aegisbans-velocity/target/AegisBans-Velocity-1.0.0.jar`

Run tests only:

```sh
mvn test
```

## Performance design

The hot paths (every join, every chat message, every PlaceholderAPI token) are **in-memory only**:

- `PunishmentCache` holds a lock-free, immutable snapshot of active bans, IP-bans, mutes, IP-mutes and warns. Reads take no lock and issue **zero SQL queries**; local writes update the snapshot immediately.
- `IdentityService` caches UUID → name/IP and name → UUID, including short-lived (30 s) negative lookups, so repeated commands for offline players don't re-query.
- PlaceholderAPI's expensive placeholders use a 5-second TTL history cache; the rest are pure cache reads.
- JDBC uses a **HikariCP pool** with prepared statements, MySQL statement caching enabled, composite indexes and normalized key columns (`operator_key`, `name_key`) so predicates stay index-friendly. Identity writes use a single `MERGE`/`UPSERT`.
- Config values and default durations are parsed once at startup/reload; colour-code regexes are compiled once.
- Bukkit identity writes and the ban check run off the main thread; the kick/chat message is sent back on the main thread. Velocity login checks are cache-only.

Trade-off: a punishment issued on *another* proxy/backend becomes visible after the next background refresh (`settings.cache-refresh-seconds`, default 5 s) rather than instantly. Local changes are immediate. Set it to `0` to disable background refresh if you enforce everything on a single instance. `settings.cache-max-entries` (default 10000) bounds memory; raise it if you have more active punishments.

## Memory footprint

A lazy "bootstrap" keeps the resident set small: nothing heavy is loaded until it is actually needed.

- **One JDBC driver only**: HikariCP is pinned to the driver for the selected backend, so `DriverManager` never service-loads the other bundled driver (H2 vs MySQL) into metaspace.
- **Lazy language files**: only the default locale is parsed at startup; the other 27 files are read on first use and are a few KB each.
- **Lazy PlaceholderAPI**: all PAPI-touching classes are isolated behind `PapiSupport` and never load unless PlaceholderAPI is installed.
- **Compact punishment cache**: entries store primitive epoch seconds and enum references instead of `Instant`/`Duration` objects; full `Punishment` objects are built only when a lookup hits, and expired entries are evicted on access.
- **Bounded caches**: punishments (`cache-max-entries`, default 10000), identities/languages (`identity-cache-max-entries`, default 5000) and TTL caches (1000 entries each) all have hard caps. The PlaceholderAPI history cache stores a 2-field summary per player instead of up to 200 punishment objects.
- **Small connection pool**: defaults are 4 maximum / 1 minimum idle connections with a 60 s idle timeout, so idle buffers are released quickly.
- **No per-row allocations on the hot path**: config values, default durations, page size and colour handling are resolved once.

For a very small server, the tightest useful profile is:

```yaml
storage:
  pool:
    maximum-pool-size: 2
    minimum-idle: 1
settings:
  cache-refresh-seconds: 0   # single instance only: no refresher thread, no snapshot rebuilds
  cache-max-entries: 2000
  identity-cache-max-entries: 1000
```

Also leave the JVM heap to the server rather than the plugin: `-XX:MaxRAMPercentage=50` (or a fixed `-Xmx`) is usually better than defaulting to 1/4 of RAM on a phone-class host.

## Install

### Single server

1. Put `AegisBans-Bukkit-1.0.0.jar` in the server's `plugins/` folder.
2. Restart. `plugins/AegisBans/config.yml` and `messages.yml` are generated automatically.
3. The default H2 file database appears at `plugins/AegisBans/database*`.

### Proxy network (recommended)

1. Put `AegisBans-Velocity-1.0.0.jar` in the Velocity `plugins/` folder.
2. (Optional) also put the Bukkit jar on backends for local chat enforcement.
3. In **every** `config.yml`, set the same shared database:

```yaml
storage:
  type: MYSQL
  mysql:
    host: db.example.net
    port: 3306
    database: aegisbans
    username: aegisbans
    password: 'secret'
```

Create the database and a user with `CREATE`, `INSERT`, `UPDATE`, `SELECT` rights. Tables are created automatically.

> If you only install on the proxy, bans/mutes/kicks work for chat and login on the network. If you install on backends too, both reads/writes hit the same database so a ban issued on the proxy is enforced on every backend (within the time it takes to query the DB).

## Command syntax

```
/ban <player> [duration] [reason]          /ipban <player|ip> [duration] [reason]
/mute <player> [duration] [reason]         /ipmute <player|ip> [duration] [reason]
/warn <player> [duration] [reason]         /ipwarn <player|ip> [duration] [reason]
/kick <player> [reason]                     /ipkick <player|ip> [reason]
/unban <player>       /unbanip <ip>        /unmute <player>   /unmuteip <ip>
/unwarn <player>      /unwarnip <ip>
/banlist [page]       /mutelist [page]     /history <player> [page]
/warns <player>       /blame <staff>       /alts <player>
/aegisbans help       /aegisbans reload
```

If the token after the target parses as a duration it is used; otherwise it is treated as the first word of the reason and the configured default duration applies. Example: `/mute Notch 7d advertising`.

## Permissions

All commands use `aegisbans.<command>` (e.g. `aegisbans.ban`, `aegisbans.banlist`). `aegisbans.admin` grants everything. `aegisbans.exempt` prevents a player from being punished (checked when the target is online). Defaults are declared in `plugin.yml` for Bukkit; Velocity uses its own permission config.

## Languages

Messages are looked up per player and per locale, with a fallback chain (`es_mx` → `es` → default language → English for missing keys).

- **Bundled (28):** `en` (`messages.yml`), `es`, `de`, `fr`, `pt_BR`, `ru`, `nl`, `zh_CN`, `zh_TW`, `it`, `pl`, `ja`, `ko`, `tr`, `uk`, `hi`, `id`, `vi`, `th`, `ar`, `sv`, `da`, `no`, `fi`, `cs`, `el`, `hu`, `ro` (`messages_<locale>.yml`). All files are written to the plugin data folder on first start.
- **Automatic:** players see messages in their Minecraft client language when a translation exists (`settings.use-client-locale`, default `true`).
- **Manual:** `/aegisbans language` shows the current language and available codes; `/aegisbans language es` saves a per-player preference (stored in the shared database, so it follows the player across the network).
- **Default:** `settings.default-language` (default `en`) is used for console, unknown locales and players without a preference.
- **Add your own:** drop a `messages_<code>.yml` file into the plugin folder (copy `messages.yml` as a base) and it becomes available immediately. Partial files are fine - missing keys fall back to the default language.

Ban/mute/kick screens and chat blocks use the punished player's language; staff command output uses the staff member's language.

## Developer API

Other plugins can query, apply and listen to punishments through `aegisbans-api` - no dependency on the implementation or on H2/MySQL.

```xml
<dependency>
  <groupId>dev.aegisbans</groupId>
  <artifactId>aegisbans-api</artifactId>
  <version>1.0.0</version>
  <scope>provided</scope>
</dependency>
```

Install it to your local repository once with `mvn install` in this project. Declare `depend: [AegisBans]` (or `softdepend`) in your `plugin.yml` / Velocity `@Plugin` dependencies.

```java
import dev.aegisbans.api.*;

// On Bukkit you can also use Bukkit.getServicesManager().load(AegisApi.class)
AegisApi api = AegisApiProvider.require();

// Query (cache-backed, no SQL)
PlayerIdentity player = new PlayerIdentity("Notch", uuid, "1.2.3.4");
Optional<Punishment> ban = api.activeBan(player);
Optional<Punishment> mute = api.activeMute(player);
int warns = api.activeWarnCount(player);
List<Punishment> history = api.history(TargetType.PLAYER, uuid.toString());

// Apply / revoke
Punishment p = api.punish(new PunishmentRequest(
        PunishmentType.MUTE, TargetType.PLAYER, uuid.toString(),
        "spam", Duration.ofHours(1), "MyPlugin", null, "my-server"));
api.undo(p.id());
api.undo(PunishmentType.MUTE, TargetType.PLAYER, uuid.toString());

// Listen (close the subscription to stop)
AegisSubscription sub = api.subscribe(PunishmentCreatedEvent.class,
        event -> getLogger().info("Punished " + event.punishment().target()));
sub.close();

// Language preferences
api.setLanguage(uuid, "es");
```

The API is thread-safe. Mutations and history queries touch the database on the calling thread; the active-ban/mute/warn checks are served from AegisBans' in-memory cache. The full surface is documented in Javadoc on `AegisApi`.

## PlaceholderAPI (Bukkit only)

PlaceholderAPI is a **soft dependency**: install it and AegisBans registers its expansion automatically; without it, the plugin behaves exactly as before.

The expansion identifier is `aegisbans`:

| Placeholder | Meaning |
| --- | --- |
| `%aegisbans_is_banned%` / `%aegisbans_is_muted%` / `%aegisbans_is_punished%` | `true` / `false` |
| `%aegisbans_ban_reason%` / `%aegisbans_mute_reason%` | Reason of the active punishment, or empty |
| `%aegisbans_ban_duration%` / `%aegisbans_mute_duration%` | Compact duration (`7d`, `1h30m`, `permanent`) |
| `%aegisbans_ban_expires%` / `%aegisbans_mute_expires%` | UTC expiry time, or `permanent` |
| `%aegisbans_ban_id%` / `%aegisbans_mute_id%` | Punishment UUID |
| `%aegisbans_warn_count%` | Active warnings for the player |
| `%aegisbans_punishment_count%` | Total history entries |
| `%aegisbans_last_punishment%` | Type of the most recent punishment (`none` if empty) |
| `%aegisbans_version%` | Plugin version |

You can also use **any** PlaceholderAPI placeholder inside `messages.yml` and every message AegisBans sends (command replies, warnings, kick screens, chat blocks, broadcasts), for example:

```yaml
punish.success: '&aBanned {target} &8(&7you: %player_name%, banned: %aegisbans_is_banned%&8)'
kick.ban: "&cYou are banned.\n&7Staff: %player_name%\n&7Reason: &e{reason}"
```

Placeholders are expanded per recipient, so broadcasts can show each player their own data. Console and offline/unknown players leave unknown placeholders unchanged.

Implementation note: PlaceholderAPI is `provided` (never shaded), and all classes that reference it are isolated behind `PapiSupport`, so servers without PlaceholderAPI never load them. Velocity uses the core's no-op resolver and is unaffected.

## Configuration highlights

`config.yml`:

- `storage.type` — `H2`, `MYSQL`, `MARIADB` or `MEMORY`
- `settings.broadcast-punishments` — announce punishments
- `settings.enforce-ip-bans` / `enforce-ip-mutes` — whether IP punishments hit alts
- `settings.page-size` — list page size
- `settings.default-<type>-duration` — default duration when omitted

`messages.yml` — all messages with `&` colour codes and `{placeholder}` tokens. Missing keys fall back to the bundled defaults.

## Limitations / design choices

- Offline players are resolved to a stable **offline-mode UUID** if no join record exists. On premium servers an online lookup will be correct once the player has joined at least once; for exact premium UUIDs pre-seed the `identities` table.
- There is no plugin-message channel for instant cross-server kicks; enforcement is DB-driven on the next join/chat/command.
- Velocity login checks run in the login event but read only the in-memory punishment cache; Bukkit join checks run asynchronously and kick on the main thread.
- Folia is not specifically supported (the Bukkit adapter uses the classic scheduler).
- No web UI, no layouts engine, no Discord integration — deliberately small scope.

## Roadmap ideas

BungeeCord adapter, real-time Redis/PLUGINMESSAGE invalidation, punishment templates/layouts, appeal links, SQLite backend, Folia scheduler support.
