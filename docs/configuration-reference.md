# Configuration reference

Every option in `config.yml` and every key in `messages*.yml`.

## config.yml

The file is created from the bundled defaults on first start. Missing keys fall back to the bundled default, so you only need to keep the values you change.

### storage

| Key | Type | Default | Description |
| --- | --- | --- | --- |
| `storage.type` | `H2` \| `MYSQL` \| `MARIADB` \| `MEMORY` | `H2` | Backend. `MEMORY` loses all data on restart and is meant for testing. |
| `storage.mysql.host` | string | `localhost` | MySQL/MariaDB host. |
| `storage.mysql.port` | integer | `3306` | Port. |
| `storage.mysql.database` | string | `aegisbans` | Database name (must exist). |
| `storage.mysql.username` | string | `aegisbans` | User. |
| `storage.mysql.password` | string | `change-me` | Password. |

H2 stores its file at `<data folder>/database.mv.db` with `AUTO_SERVER=TRUE` and a 4 MB cache.

### storage.pool (HikariCP)

| Key | Type | Default | Description |
| --- | --- | --- | --- |
| `maximum-pool-size` | integer | `4` | Maximum open connections. |
| `minimum-idle` | integer | `1` | Connections kept warm. |
| `connection-timeout-ms` | integer | `10000` | Wait before failing to get a connection. |
| `max-lifetime-ms` | integer | `1800000` | Maximum connection age (30 min). |
| `idle-timeout-ms` | integer | `60000` | Idle connections are closed after this. |

Each idle connection costs memory on the client and the database server - keep these small unless you have a busy network.

### settings

| Key | Type | Default | Description |
| --- | --- | --- | --- |
| `broadcast-punishments` | boolean | `true` | Announce punishments/removals to everyone. |
| `uuid-mode` | `auto` \| `online` \| `offline` | `auto` | Unknown-name UUID resolution. `auto` uses vanilla offline UUIDs when the server isn't authenticating online; `online` never guesses; `offline` always derives offline UUIDs. |
| `default-language` | string | `en` | Fallback language code. Bundled: `en`, `es`, `de`, `fr`, `pt_BR`, `ru`, `nl`, `zh_CN`, `zh_TW`, `it`, `pl`, `ja`, `ko`, `tr`, `uk`, `hi`, `id`, `vi`, `th`, `ar`, `sv`, `da`, `no`, `fi`, `cs`, `el`, `hu`, `ro`. |
| `use-client-locale` | boolean | `true` | Use the player's Minecraft language when no preference is saved. |
| `enforce-ip-bans` | boolean | `true` | An IP-ban also blocks accounts that share the IP. |
| `enforce-ip-mutes` | boolean | `true` | An IP-mute also mutes accounts that share the IP. |
| `page-size` | integer | `10` | Entries per page for list commands. |
| `cache-refresh-seconds` | integer | `5` | How often the active-punishment cache is reconciled with the database. `0` disables the refresher (single-instance setups). |
| `cache-max-entries` | integer | `10000` | Hard cap on cached active punishments. |
| `identity-cache-max-entries` | integer | `5000` | Hard cap on cached UUID/name/IP/language entries. |
| `default-ban-duration` | duration | `perm` | Used by `/ban` when no duration is given. |
| `default-ipban-duration` | duration | `perm` | `/ipban` |
| `default-mute-duration` | duration | `perm` | `/mute` |
| `default-ipmute-duration` | duration | `perm` | `/ipmute` |
| `default-warn-duration` | duration | `30d` | `/warn` |
| `default-ipwarn-duration` | duration | `30d` | `/ipwarn` |

Duration syntax: `30s`, `5m`, `1h`, `7d`, `2w`, `1y`, combinations like `1h30m`, a bare number (seconds) or `perm`/`permanent`/`forever`/`never`/`infinite`.

### geyser

| Key | Type | Default | Description |
| --- | --- | --- | --- |
| `geyser.enabled` | boolean | `false` | Enable Geyser/Floodgate Bedrock support. |
| `geyser.username-prefix` | string | `"."` | Floodgate Bedrock name prefix. Empty disables name matching. |
| `geyser.use-floodgate-api` | boolean | `true` | Use Floodgate API when installed (real Bedrock address, reliable detection). |
| `geyser.enforce-ip-bans` | boolean | `false` | Whether IP-bans hit Bedrock players when `settings.enforce-ip-bans` is on. |
| `geyser.enforce-ip-mutes` | boolean | `false` | Whether IP-mutes hit Bedrock players when `settings.enforce-ip-mutes` is on. |

### web

| Key | Type | Default | Description |
| --- | --- | --- | --- |
| `web.enabled` | boolean | `false` | Start the read-only dashboard and JSON API. |
| `web.host` | string | `0.0.0.0` | Bind address (`127.0.0.1` to keep it local). |
| `web.port` | integer | `8080` | Port; `0` picks a free one. |
| `web.token` | string | `''` | Empty = public. Otherwise requires `?token=` or a Bearer header. |
| `web.theme` | string | `dark` | `dark`, `light` or `contrast`. |

### warn-escalation

A YAML map of warning count to an action string `"<type> <duration> <reason>"`:

```yaml
warn-escalation:
  3: 'mute 1d Automatic: 3 warnings'
  5: 'ban perm Automatic: 5 warnings'
```

The action fires when a player's active warning count **equals** the key. Types are any punishment type except kicks; `perm` is allowed.

### templates.yml

```yaml
templates:
  griefing:
    type: ban        # optional; omit to reuse the command's type
    duration: 7d
    reason: 'Griefing'
```

Use with `/ban <player> #griefing`. `/aegisbans templates` lists them.

## messages*.yml

### Files and fallback

| File | Language |
| --- | --- |
| `messages.yml` | English (also the base for missing keys) |
| `messages_<code>.yml` | Any other language, e.g. `messages_es.yml`, `messages_pt_BR.yml` |

Lookup order for a message:

1. The player's resolved locale (`es_mx` → `es_mx`, then `es`).
2. The configured default language.
3. English.
4. `Missing message: <key>`.

Files are plain YAML maps of `key: 'text'`. A file may be partial - missing keys are filled from the defaults. Colour codes use `&` (`&c`, `&a`, `&l`, ...). Values inserted into `{placeholders}` are treated as literal text and cannot inject colour codes. PlaceholderAPI `%tokens%` are expanded per recipient when PlaceholderAPI is installed.

### Message keys

| Key | Placeholders | Used for |
| --- | --- | --- |
| `error.no-permission` | | Missing permission |
| `error.usage` | `{usage}` | Wrong arguments |
| `error.player-not-found` | `{target}` | Unresolvable target |
| `error.no-ip` | `{target}` | No known IP for the player |
| `error.exempt` | `{type}` | Target has `aegisbans.exempt` |
| `error.not-found` | `{type}`, `{target}` | Nothing to remove |
| `error.invalid-page` | | Non-numeric page |
| `error.unknown-command` | | Unknown command |
| `error.template-not-found` | `{template}` | Unknown `#template` |
| `error.template-type` | `{template}`, `{type}` | Template belongs to another command |
| `error.players-only` | | Command used from console |
| `warn.escalated` | `{type}`, `{duration}`, `{reason}` | Escalation notice to the player |
| `templates.header` | | Template list title |
| `templates.entry` | `{name}`, `{type}`, `{duration}`, `{reason}` | Template list row |
| `punish.success` | `{type}`, `{target}`, `{duration}`, `{reason}` | Confirmation to staff |
| `undo.success` | `{count}`, `{type}`, `{target}` | Removal confirmation |
| `warn.received` | `{reason}` | Warning sent to the player |
| `kick.reason` | `{reason}` | Kick screen |
| `kick.ban` | `{reason}`, `{duration}`, `{id}` | Ban screen (supports `\n`) |
| `mute.blocked` | `{reason}`, `{duration}` | Shown when a muted player chats |
| `broadcast.punish` | `{operator}`, `{target}`, `{type}`, `{duration}`, `{reason}` | Public announcement |
| `broadcast.undo` | `{operator}`, `{target}`, `{type}` | Public removal |
| `list.header` | `{title}`, `{page}` | List header |
| `list.entry` | `{id}`, `{target}`, `{reason}`, `{operator}`, `{duration}`, `{date}`, `{active}`, `{type}` | One list row |
| `list.empty` | | Empty list |
| `list.footer` | `{command}`, `{next}` | Next-page hint |
| `alts.header` | `{target}` | Alt list header |
| `alts.entry` | `{name}`, `{uuid}`, `{ip}` | Alt list row |
| `language.current` | `{locale}`, `{available}` | `/aegisbans language` |
| `language.changed` | `{locale}` | Preference saved |
| `language.unknown` | `{locale}`, `{available}` | Unsupported code |
| `language.players-only` | | Console cannot save a preference |
| `reload.success` | | Reload confirmation |
| `help.header` | `{version}` | Help title |
| `help.line` | `{command}`, `{description}` | Help row template |
| `help.ban` ... `help.language` | | Description for each command |

### Example: per-recipient placeholders

```yaml
broadcast.punish: '&6[AegisBans] &e{operator} &7punished &e{target} &7- your name: &f%player_name%'
kick.ban: "&cYou are banned.\n&7Reason: &e{reason}\n&7Duration: &e{duration}\n&7ID: &8{id}"
```

Use double quotes when you need real newlines (`\n`); single quotes keep `\n` literal.
