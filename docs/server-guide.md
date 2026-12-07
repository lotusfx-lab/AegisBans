# AegisBans server guide

Everything a server owner or administrator needs: installing, configuring, running and troubleshooting AegisBans.

- [Requirements](#requirements)
- [Installation](#installation)
- [Proxy networks](#proxy-networks)
- [Commands](#commands)
- [Permissions](#permissions)
- [Configuration](#configuration)
- [Storage](#storage)
- [Languages](#languages)
- [PlaceholderAPI](#placeholderapi)
- [Memory and performance](#memory-and-performance)
- [Data files and backups](#data-files-and-backups)
- [Troubleshooting](#troubleshooting)
- [FAQ](#faq)

## Requirements

| Component | Requirement |
| --- | --- |
| Backend server | **Paper 1.16.5 or newer**, or **Folia** (Spigot/Bukkit alone are not supported - AegisBans uses Adventure, which Paper bundles) |
| Proxy | **Velocity 3.x** (3.4.0 API) |
| Java | **Java 16+** to run (Java 17+ for Velocity), **JDK 21+** to build |
| Database | H2 (bundled, local file) or MySQL/MariaDB for shared networks |

One jar per platform:

- `AegisBans-Bukkit-1.0.0.jar` - Paper backend
- `AegisBans-Velocity-1.0.0.jar` - Velocity proxy

## Installation

### Single Paper server

1. Stop the server.
2. Copy `AegisBans-Bukkit-1.0.0.jar` into `plugins/`.
3. Start the server. AegisBans creates `plugins/AegisBans/` with `config.yml`, `messages.yml` and one `messages_<locale>.yml` per bundled language.
4. Grant yourself `aegisbans.admin` (or be OP) and run `/aegisbans help`.

The default H2 database is created at `plugins/AegisBans/database.mv.db`. No setup is needed.

### Velocity proxy

1. Stop the proxy.
2. Copy `AegisBans-Velocity-1.0.0.jar` into the proxy's `plugins/` folder.
3. Start the proxy. Velocity creates the data folder at `plugins/aegisbans/`.
4. Configure the shared database (see below) if you also run the backend jar.

### Both proxy and backends

Install the Bukkit jar on every backend **and** the Velocity jar on the proxy when you want:

- proxy-level bans on login (players are rejected before reaching a backend),
- proxy-level chat mutes,
- backend enforcement for servers that connect players directly.

**Every instance must point at the same database**, otherwise a ban on the proxy will not be seen by a backend.

## Proxy networks

```
             +-------------------+
             |  Velocity proxy   |  AegisBans-Velocity
             |  (shared DB read) |
             +---------+---------+
                       |
        +--------------+--------------+
        |                             |
+---------------+             +---------------+
| Backend Paper |             | Backend Paper |   AegisBans-Bukkit on each
+-------+-------+             +-------+-------+
        |                             |
        +----------- MySQL -----------+
                 (one shared database)
```

Use MySQL/MariaDB for any setup where two processes talk to the same data. H2's `AUTO_SERVER` mode only shares a file between JVMs on the same machine.

## Commands

All commands work as their own label and as subcommands of `/aegisbans` (`/aegisbans ban ...` works too).

### Applying punishments

| Command | Syntax | Notes |
| --- | --- | --- |
| `/ban` | `<player> [duration] [reason]` | Kicks the player if online. |
| `/ipban` | `<player\|ip> [duration] [reason]` | With a player name, uses their last known IP; kicks every online account on that IP if enforcement is on. |
| `/mute` | `<player> [duration] [reason]` | Blocks chat. |
| `/ipmute` | `<player\|ip> [duration] [reason]` | Mutes every account sharing the IP (configurable). |
| `/warn` | `<player> [duration] [reason]` | Sends a warning message; warnings can expire. |
| `/ipwarn` | `<player\|ip> [duration] [reason]` | |
| `/kick` | `<player> [reason]` | Recorded in history, never active. |
| `/ipkick` | `<player\|ip> [reason]` | Kicks all accounts on the IP. |

If the token after the target parses as a duration it is used; otherwise it starts the reason and the configured default duration applies.

**Silent punishments:** add `-s` at the start (`/ban -s Notch 1d griefing`). The punishment is applied normally but not broadcast. `-s` inside a reason is kept as literal text.

**Templates:** use `#name` instead of a duration (`/ban Notch #griefing`). Templates are defined in `templates.yml` (type, duration, reason) and listed with `/aegisbans templates`. A template with a `type` can only be used with that command.

**Warn escalation:** `warn-escalation` in `config.yml` automatically applies an extra punishment when a player reaches a warning count, e.g. `3: 'mute 1d Automatic: 3 warnings'`.

### Durations

| Input | Meaning |
| --- | --- |
| `30s`, `5m`, `1h`, `7d`, `2w`, `1y` | Single unit |
| `1h30m`, `1d12h` | Combined units |
| `3600` | Bare number = seconds |
| `perm`, `permanent`, `forever`, `never`, `infinite` | Permanent |

Defaults per punishment type are configurable (`settings.default-ban-duration` and friends).

### Removing punishments

| Command | Syntax |
| --- | --- |
| `/unban` | `<player>` |
| `/unbanip` | `<player\|ip>` |
| `/unmute` | `<player>` |
| `/unmuteip` | `<player\|ip>` |
| `/unwarn` | `<player>` |
| `/unwarnip` | `<player\|ip>` |

Removal deactivates every matching active record and keeps it in history.

### Inspecting

| Command | Syntax | Shows |
| --- | --- | --- |
| `/banlist` | `[page]` | Active bans |
| `/mutelist` | `[page]` | Active mutes |
| `/history` | `<player> [page]` | All punishments for a player |
| `/warns` | `<player>` | A player's warnings |
| `/blame` | `<staff>` | Punishments issued by a staff member |
| `/alts` | `<player>` | Known accounts sharing the player's IP |

### Administration

| Command | Syntax | Notes |
| --- | --- | --- |
| `/aegisbans help` | | Command list |
| `/aegisbans reload` | | Re-reads `config.yml`, `messages*.yml`, pool and cache settings |
| `/aegisbans language` | `[code]` | Shows or saves your language (`en`, `es`, `de`, ...) |
| `/aegisbans templates` | | Lists punishment templates |
| `/aegisbans gui` | `[bans\|mutes\|warns]` | Paper only: opens the punishment browser |

Targets can be a player name, a UUID, or (for IP commands) an IP address.

## Permissions

| Permission | Default | Grants |
| --- | --- | --- |
| `aegisbans.admin` | op | Every command below |
| `aegisbans.exempt` | false | The holder cannot be punished by other staff |
| `aegisbans.ban` / `ipban` / `unban` / `unbanip` | op | Matching commands |
| `aegisbans.mute` / `ipmute` / `unmute` / `unmuteip` | op | Matching commands |
| `aegisbans.warn` / `ipwarn` / `unwarn` / `unwarnip` | op | Matching commands |
| `aegisbans.kick` / `ipkick` | op | Matching commands |
| `aegisbans.banlist` / `mutelist` / `history` / `warns` / `blame` / `alts` | op | Matching commands |
| `aegisbans.help` | true | `/aegisbans help` |
| `aegisbans.language` | true | `/aegisbans language` |
| `aegisbans.reload` | op | `/aegisbans reload` |
| `aegisbans.gui` | op | `/aegisbans gui` |
| `aegisbans.gui.revoke` | op | Revoking punishments from the GUI |

Grant with LuckPerms or your permission plugin, e.g.:

```
/lp group helper permission set aegisbans.ban true
/lp group helper permission set aegisbans.mute true
/lp group admin permission set aegisbans.admin true
/lp user Owner permission set aegisbans.exempt true
```

On Velocity the permissions are resolved by the proxy's permission handling - install a permission plugin there or grant ops carefully.

## Configuration

`plugins/AegisBans/config.yml` (regenerated with defaults when missing):

```yaml
storage:
  type: H2                 # H2 | MYSQL | MARIADB | MEMORY
  mysql:
    host: localhost
    port: 3306
    database: aegisbans
    username: aegisbans
    password: 'change-me'
  pool:
    maximum-pool-size: 4
    minimum-idle: 1
    connection-timeout-ms: 10000
    max-lifetime-ms: 1800000
    idle-timeout-ms: 60000

settings:
  broadcast-punishments: true
  default-language: en
  use-client-locale: true
  enforce-ip-bans: true
  enforce-ip-mutes: true
  page-size: 10
  cache-refresh-seconds: 5
  cache-max-entries: 10000
  identity-cache-max-entries: 5000
  default-ban-duration: perm
  default-ipban-duration: perm
  default-mute-duration: perm
  default-ipmute-duration: perm
  default-warn-duration: 30d
  default-ipwarn-duration: 30d
```

Every key is explained in the [configuration reference](configuration-reference.md).

`messages.yml` and `messages_<locale>.yml` hold all text. They use `&` colour codes, `{placeholder}` tokens, and may contain PlaceholderAPI `%tokens%`.

## Web dashboard

A read-only dashboard and JSON API can be enabled without any extra dependencies:

```yaml
web:
  enabled: true
  host: 0.0.0.0
  port: 8080
  token: 'change-me'   # empty = public
  theme: dark          # dark | light | contrast
```

Endpoints: `/` (dashboard), `/theme.css`, `/api/status`, `/api/active?type=ban|mute|warn`, `/api/history?target=<name|uuid|ip>`. With a token set, pass `?token=...` or `Authorization: Bearer ...`. Do not expose the port publicly without a token or a reverse proxy.

## Offline UUIDs (cracked / offline-mode servers)

AegisBans stores punishments by UUID. On authenticated servers those are Mojang account UUIDs; on `online-mode=false`, vanilla uses **offline UUIDs** derived from the name, and AegisBans follows the same scheme when it must guess.

**Derivation.** `UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(UTF_8))` (Java `UUID.nameUUIDFromBytes`, MD5 "nameUUID"). **Names are case-sensitive** (`Steve` and `steve` derive different UUIDs on offline-mode). Known checks always run first, in order: online player → recorded identity by name (case-insensitive) → explicit UUID → recorded identity by UUID → recorded identity by derived offline UUID → derivation rules. Regional: `settings.uuid-mode`.

**Targets.** `/ban Steve`, `/ban steve`, `/ban <uuid>`, `/ipban <ip>` all work. Because name matching is case-insensitive, a player who has joined is found by any capitalisation; only *never-seen* names rely on case-exact offline derivation.

**`settings.uuid-mode`.**

```yaml
settings:
  uuid-mode: auto     # auto | online | offline
```

- `auto` (default): known identities first; derive vanilla offline UUIDs for unknown names when the server isn't authenticating online (`Bukkit.getOnlineMode()` / Velocity `ProxyConfig.isOnlineMode()`); explicit UUIDs; Floodgate.
- `online`: never guess; only recorded identities, explicit UUIDs, and online players resolve.
- `offline`: always derive vanilla offline UUIDs for unknown names.

**Mojang / premium UUIDs.** Unknown premium names aren't looked up online. Let players join once, or pre-seed `identities`, or run `online-mode` with `uuid-mode: online` to avoid creating misleading offline-UUID punishments.

**Case change.** Renames are tracked once players join; punishments keyed to an earlier offline UUID stay keyed to that UUID.

## Geyser / Floodgate (Bedrock)

Optional and off by default. Many networks let Bedrock players join through Geyser; with Floodgate, Bedrock accounts get generated UUIDs and a username prefix, and connections can appear to come from the Geyser proxy address.

```yaml
geyser:
  enabled: true
  username-prefix: "."      # Floodgate prefix, often "." or "*"; "" disables name matching
  use-floodgate-api: true   # recover real Bedrock addresses / XUID when Floodgate is installed
  enforce-ip-bans: false    # whether IP punishments hit Bedrock players too
  enforce-ip-mutes: false
```

What it does when `enabled`:

- **Bedrock detection**: name prefix, Floodgate-generated UUIDs, or Floodgate's API (`isFloodgatePlayer`) when it is on the classpath. Both Bukkit and Velocity are supported.
- **Real address recovery**: if Floodgate API is present, `getCorrectRemoteAddress()` is used for last-known IP instead of the Geyser proxy address. Without Floodgate, no address is invented.
- **IP safety**: `settings.enforce-ip-bans` / `enforce-ip-mutes` still master-switch IP checks, but Bedrock players are excluded unless `geyser.enforce-ip-bans` / `geyser.enforce-ip-mutes` opts in. This prevents an IP punishment from accidentally blocking every Bedrock player on shared Geyser egress addresses.

Floodgate is a **soft** dependency - everything works without it; detection then relies on `username-prefix` and Floodgate UUID shape. Floodgate API calls are made reflectively, so no extra jar is required to run. Verify real-address recovery on your Floodgate version.

## Folia

The Paper adapter detects Folia at runtime and uses its regionised schedulers (`GlobalRegionScheduler`, `AsyncScheduler`, `EntityScheduler`) instead of the classic scheduler. No configuration is needed; the startup log prints `Folia detected` when it is active.

## Storage

### H2 (default)

- Zero setup, one file: `plugins/AegisBans/database.mv.db`.
- Good for a single server or several processes **on the same machine** (`AUTO_SERVER=TRUE`).
- Not suitable for a proxy + remote backend.

### MySQL / MariaDB (networks)

```yaml
storage:
  type: MYSQL        # MARIADB is accepted too
  mysql:
    host: 192.168.1.10
    port: 3306
    database: aegisbans
    username: aegisbans
    password: 'strong-password'
```

Create the database and a user first:

```sql
CREATE DATABASE aegisbans CHARACTER SET utf8mb4;
CREATE USER 'aegisbans'@'%' IDENTIFIED BY 'strong-password';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, INDEX ON aegisbans.* TO 'aegisbans'@'%';
FLUSH PRIVILEGES;
```

Tables are created automatically on first start. All instances sharing the database share punishments, history, alt accounts and language preferences.

### Consistency between instances

- Local writes are visible instantly on the instance that made them.
- Another instance sees them after its next background refresh (`settings.cache-refresh-seconds`, default 5 s).
- Set `cache-refresh-seconds: 0` only when a single instance enforces everything (no refresher thread, lowest memory).

## Languages

28 languages are bundled: English, Spanish, German, French, Brazilian Portuguese, Russian, Dutch, Chinese (Simplified and Traditional), Italian, Polish, Japanese, Korean, Turkish, Ukrainian, Hindi, Indonesian, Vietnamese, Thai, Arabic, Swedish, Danish, Norwegian, Finnish, Czech, Greek, Hungarian and Romanian.

Resolution order:

1. A saved preference (`/aegisbans language es`).
2. The Minecraft client locale (`es_mx`, `pt_br`, ...) when `settings.use-client-locale` is true.
3. `settings.default-language`.
4. English for keys missing from the selected language.

Regional tags fall back to their language (`es_mx` → `es`). Any other Minecraft locale simply falls back to the default.

To add a language, copy `messages.yml` to `messages_<code>.yml` in the data folder and translate. Partial files are fine. Available codes are listed by `/aegisbans language`.

## PlaceholderAPI

Optional and Bukkit-only. Install PlaceholderAPI, restart, and AegisBans registers the `aegisbans` expansion automatically.

| Placeholder | Value |
| --- | --- |
| `%aegisbans_is_banned%` | `true` / `false` |
| `%aegisbans_ban_reason%` | Reason or empty |
| `%aegisbans_ban_duration%` | `7d`, `1h30m`, `permanent` |
| `%aegisbans_ban_expires%` | UTC expiry or `permanent` |
| `%aegisbans_ban_id%` | Punishment UUID |
| `%aegisbans_is_muted%` | `true` / `false` |
| `%aegisbans_mute_reason%` | Reason or empty |
| `%aegisbans_mute_duration%` | Duration |
| `%aegisbans_mute_expires%` | Expiry |
| `%aegisbans_mute_id%` | Punishment UUID |
| `%aegisbans_is_punished%` | Banned or muted |
| `%aegisbans_warn_count%` | Active warnings |
| `%aegisbans_punishment_count%` | History entries (max 200 counted) |
| `%aegisbans_last_punishment%` | Type id or `none` |
| `%aegisbans_version%` | Plugin version |

You can also use any PlaceholderAPI placeholder inside AegisBans messages:

```yaml
broadcast.punish: '&6[AegisBans] &e{operator} &7punished &e{target} &7- staff: &f%player_name%'
```

Placeholders are expanded per recipient; unknown tokens are left untouched.

## Memory and performance

AegisBans is designed for low, bounded memory:

- one JDBC driver loaded (the selected backend),
- only the default language parsed at startup,
- a compact in-memory punishment cache with a hard cap,
- bounded identity/language caches and small TTL caches,
- a small connection pool (4 max / 1 idle by default).

Tight profile for a small server:

```yaml
storage:
  pool:
    maximum-pool-size: 2
    minimum-idle: 1
settings:
  cache-refresh-seconds: 0
  cache-max-entries: 2000
  identity-cache-max-entries: 1000
```

Joins, chat checks and placeholders never query the database - they read the cache.

## Data files and backups

`plugins/AegisBans/` contains:

| File | Purpose |
| --- | --- |
| `config.yml` | Settings |
| `messages.yml` | English/default messages |
| `messages_<locale>.yml` | Translations |
| `database.mv.db` | H2 data (when used) |

Back up H2 while the server is stopped (or copy the live file with `AUTO_SERVER` aware tooling). For MySQL use `mysqldump aegisbans > backup.sql`.

## Troubleshooting

### The plugin does not load

- Check the server is **Paper**, not Spigot/CraftBukkit: AegisBans uses Adventure natively.
- Check the Java version (`java -version`): runtime needs **Java 16+**.
- Read the server log for `Could not enable AegisBans` and the stack trace after it.

### `No identity found for <name>`

The player has never joined this network and has no stored identity. Use their UUID or an IP, or have them join once.

### A ban on the proxy is not enforced on a backend

Both instances must use the **same** database. Check `storage.type` and the MySQL settings in both `config.yml` files, and remember changes from another instance can take up to `cache-refresh-seconds` to appear.

### Database connection errors

- H2 cannot be shared across machines - use MySQL.
- Verify host/port/database/credentials.
- The MySQL user needs `CREATE`/`ALTER` for the first start.
- Check the database server's firewall.

### Placeholders show as literal `%aegisbans_is_banned%`

PlaceholderAPI is not installed/enabled, or another plugin requested the placeholder before AegisBans registered the expansion. Check the startup log for `PlaceholderAPI expansion registered`.

### Messages are in the wrong language

`/aegisbans language` shows the effective language. A saved preference wins over the client locale; check `settings.default-language` and `settings.use-client-locale`.

### Mutes are not blocking chat

On modern versions with signed chat, enforcement is most reliable when the Bukkit jar is installed on the backend as well (the proxy-only setup can miss some chat paths). Install it everywhere you want mutes enforced.

### Players on the same IP are punished together

That is intentional for IP punishments. Disable with `settings.enforce-ip-bans` / `enforce-ip-mutes` if you only want the explicit IP record to exist.

## FAQ

**Is AegisBans a fork of LibertyBans?**
No. It is an independent implementation inspired by LibertyBans' feature set, licensed MIT. LibertyBans itself is AGPL-3.0.

**Does it work on Spigot?**
No. Spigot does not ship Adventure. Use Paper (1.16.5+).

**Does it support Folia?**
Not specifically; the Bukkit adapter uses the classic scheduler.

**Can I share one database between proxy and backends?**
Yes with MySQL/MariaDB. Every instance must use identical connection settings.

**Does it support offline-mode servers?**
Yes. On servers with `online-mode=false`, unknown names are resolved to vanilla offline UUIDs (`UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(UTF_8))`, case-sensitive); Floodgate Bedrock accounts get Floodgate UUIDs when Floodgate is installed. Known joined names/UUIDs are checked first. See *Offline UUIDs*.

**Can I import data from another punishment plugin?**
There is no built-in importer. The schema is documented in the [developer guide](developer-guide.md#database-schema) if you want to script one.

**Where do I change the messages?**
`plugins/AegisBans/messages.yml` (and the per-language files), then `/aegisbans reload`.
