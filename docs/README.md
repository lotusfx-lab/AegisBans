# AegisBans documentation

AegisBans is a multi-platform Minecraft punishment plugin for **Paper 1.16.5+** and **Velocity 3.x**, built around a shared SQL database and Adventure Components.

## I want to run it on a server

Start with the **[Server guide](server-guide.md)**:

1. [Requirements and installation](server-guide.md#requirements)
2. [Commands and permissions](server-guide.md#commands)
3. [Configuration](server-guide.md#configuration)
4. [Storage and proxy networks](server-guide.md#storage)
5. [Languages](server-guide.md#languages)
6. [PlaceholderAPI](server-guide.md#placeholderapi)
7. [Troubleshooting](server-guide.md#troubleshooting)

The **[Configuration reference](configuration-reference.md)** lists every option and message key.

## I want to write an add-on

Start with the **[Developer guide](developer-guide.md)**:

1. [Architecture](developer-guide.md#architecture)
2. [Building from source](developer-guide.md#building)
3. [Using the API](developer-guide.md#using-the-api)
4. [Events](developer-guide.md#events)
5. [Database schema](developer-guide.md#database-schema)

The **[API reference](api-reference.md)** documents every public type and method.

## At a glance

| | |
| --- | --- |
| Platforms | Paper 1.16.5+ and Folia (Bukkit adapter), Velocity 3.x (proxy) |
| Runtime | Java 16+ |
| Storage | H2 file (default), MySQL/MariaDB (shared networks), in-memory (tests) |
| Text | Adventure `Component`s through the native `Audience` |
| Languages | 28 bundled, per-player selection, fallback chain |
| API | `aegisbans-api` module with events and a static provider |

## Project layout

```
aegisbans/
├── aegisbans-api/       public API: value types, events, provider
├── aegisbans-core/      domain, storage, cache, messages, command logic
├── aegisbans-bukkit/    Paper adapter
├── aegisbans-velocity/  Velocity adapter
└── docs/                this documentation
```
