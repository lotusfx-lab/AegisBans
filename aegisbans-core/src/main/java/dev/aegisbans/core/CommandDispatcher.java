package dev.aegisbans.core;

import net.kyori.adventure.text.Component;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import dev.aegisbans.api.PunishmentType;
import dev.aegisbans.api.TargetType;
import dev.aegisbans.api.Punishment;
import dev.aegisbans.api.PlayerIdentity;
import dev.aegisbans.api.PunishmentRequest;

/** One command implementation shared by every platform adapter. All output is Adventure Components. */
public final class CommandDispatcher {

    private final PunishmentService service;
    private final IdentityService identities;
    private final LanguageService language;
    private final Templates templates;
    private final WarnEscalation warnEscalation;
    private final Messages messages;
    private final PluginConfig config;
    private final PlayerResolver resolver;
    private final PlatformHook hook;
    private final String serverName;
    private final BooleanSupplier reloadHook;
    /** Read once per (re)load instead of on every command/broadcast. */
    private final boolean broadcastPunishments;
    private final int pageSize;

    public CommandDispatcher(PunishmentService service, IdentityService identities, LanguageService language,
                             Templates templates, WarnEscalation warnEscalation, Messages messages,
                             PluginConfig config, PlayerResolver resolver, PlatformHook hook,
                             String serverName, BooleanSupplier reloadHook) {
        this.service = service;
        this.identities = identities;
        this.language = language;
        this.templates = templates;
        this.warnEscalation = warnEscalation;
        this.messages = messages;
        this.config = config;
        this.resolver = resolver;
        this.hook = hook;
        this.serverName = serverName;
        this.reloadHook = reloadHook;
        this.broadcastPunishments = config.getBoolean("settings.broadcast-punishments", true);
        this.pageSize = Math.max(1, config.getInt("settings.page-size", 10));
    }

    public CommandResult dispatch(Actor sender, String label, String[] args) {
        String command = label.toLowerCase(Locale.ROOT);
        try {
            return switch (command) {
                case "ban" -> punish(sender, PunishmentType.BAN, args);
                case "ipban" -> punish(sender, PunishmentType.IPBAN, args);
                case "mute" -> punish(sender, PunishmentType.MUTE, args);
                case "ipmute" -> punish(sender, PunishmentType.IPMUTE, args);
                case "warn" -> punish(sender, PunishmentType.WARN, args);
                case "ipwarn" -> punish(sender, PunishmentType.IPWARN, args);
                case "kick" -> kick(sender, PunishmentType.KICK, args);
                case "ipkick" -> kick(sender, PunishmentType.IPKICK, args);
                case "unban" -> undo(sender, PunishmentType.BAN, args, "unban");
                case "unbanip" -> undo(sender, PunishmentType.IPBAN, args, "unbanip");
                case "unmute" -> undo(sender, PunishmentType.MUTE, args, "unmute");
                case "unmuteip" -> undo(sender, PunishmentType.IPMUTE, args, "unmuteip");
                case "unwarn" -> undo(sender, PunishmentType.WARN, args, "unwarn");
                case "unwarnip" -> undo(sender, PunishmentType.IPWARN, args, "unwarnip");
                case "banlist" -> list(sender, PunishmentType.BAN, command, args);
                case "mutelist" -> list(sender, PunishmentType.MUTE, command, args);
                case "history" -> history(sender, args);
                case "warns" -> warns(sender, args);
                case "blame" -> blame(sender, args);
                case "alts" -> alts(sender, args);
                case "aegisbans" -> main(sender, args);
                case "reload" -> reload(sender);
                default -> CommandResult.error(msg(sender, "error.unknown-command"));
            };
        } catch (RuntimeException exception) {
            return CommandResult.error(Component.text("An error occurred: " + exception.getMessage()));
        }
    }

    // ------------------------------------------------------------------
    // Punish / kick / undo
    // ------------------------------------------------------------------

    private CommandResult punish(Actor sender, PunishmentType type, String[] rawArgs) {
        if (!permitted(sender, type.id())) {
            return denied(sender);
        }
        ParsedArgs parsed = ParsedArgs.of(rawArgs);
        String[] args = parsed.args();
        boolean silent = parsed.silent();
        if (args.length < 1) {
            return usage(sender, "/" + type.id() + " [-s] <target> [duration|#template] [reason]");
        }

        TargetResolution target = resolve(sender, args[0], type.isIp());
        if (target.error() != null) {
            return CommandResult.error(target.error());
        }
        if (isExempt(target)) {
            return CommandResult.error(msg(sender, "error.exempt", "type", type.id()));
        }

        Duration duration = service.defaultDuration(type);
        String reason;
        int templateIndex = templateIndex(args);
        if (templateIndex > 0) {
            Templates.Template template = templates.find(args[templateIndex]).orElse(null);
            if (template == null) {
                return CommandResult.error(msg(sender, "error.template-not-found",
                        "template", args[templateIndex]));
            }
            if (template.type() != null && template.type() != type) {
                return CommandResult.error(msg(sender, "error.template-type",
                        "template", template.name(), "type", template.type().id()));
            }
            duration = template.duration();
            reason = template.reason() + trailing(args, templateIndex + 1);
        } else {
            int reasonStart = 1;
            if (!type.isKick() && args.length > 1 && looksLikeDuration(args[1])) {
                try {
                    duration = DurationParser.parse(args[1]);
                    reasonStart = 2;
                } catch (IllegalArgumentException exception) {
                    return CommandResult.error(msg(sender, "error.invalid-duration",
                            "value", args[1], "detail", exception.getMessage()));
                }
            }
            reason = reason(args, reasonStart);
        }

        Punishment punishment = service.punish(new PunishmentRequest(
                type, target.targetType(), target.key(), reason, duration,
                sender.name(), sender.uuid(), serverName));

        if (type.isBan()) {
            applyToTarget(target, messages.fmtLocalized(targetLocale(target, sender), "kick.ban",
                    "reason", reason,
                    "duration", DurationParser.format(duration),
                    "id", punishment.id()));
        } else if (type.isWarn()) {
            if (target.identity() != null && target.identity().uuid() != null) {
                hook.message(target.identity().uuid(),
                        messages.fmtLocalized(targetLocale(target, sender), "warn.received", "reason", reason));
                int warnCount = service.activeWarnCount(target.identity(), Instant.now());
                warnEscalation.actionFor(warnCount).ifPresent(action ->
                        escalate(sender, target, action, silent));
            }
        }
        if (!silent) {
            broadcast(sender, "broadcast.punish", type.id(), target.display(), duration, reason, sender.name());
        }

        return CommandResult.ok(msg(sender, "punish.success",
                "type", type.id(),
                "target", target.display(),
                "duration", DurationParser.format(duration),
                "reason", reason));
    }

    /** Applies the configured automatic punishment after a warning threshold. */
    private void escalate(Actor sender, TargetResolution target, WarnEscalation.Action action, boolean silent) {
        Punishment punishment = service.punish(new PunishmentRequest(
                action.type(), target.targetType(), target.key(), action.reason(), action.duration(),
                "CONSOLE", null, serverName));
        String locale = targetLocale(target, sender);
        if (action.type().isBan()) {
            applyToTarget(target, messages.fmtLocalized(locale, "kick.ban",
                    "reason", action.reason(),
                    "duration", DurationParser.format(action.duration()),
                    "id", punishment.id()));
        } else if (target.identity() != null && target.identity().uuid() != null) {
            hook.message(target.identity().uuid(), messages.fmtLocalized(locale, "warn.escalated",
                    "type", action.type().id(), "duration", DurationParser.format(action.duration()),
                    "reason", action.reason()));
        }
        if (!silent) {
            broadcast(sender, "broadcast.punish", action.type().id(), target.display(),
                    action.duration(), action.reason(), "CONSOLE");
        }
    }

    private CommandResult kick(Actor sender, PunishmentType type, String[] rawArgs) {
        if (!permitted(sender, type.id())) {
            return denied(sender);
        }
        ParsedArgs parsed = ParsedArgs.of(rawArgs);
        String[] args = parsed.args();
        if (args.length < 1) {
            return usage(sender, "/" + type.id() + " <target> [reason]");
        }

        TargetResolution target = resolve(sender, args[0], type.isIp());
        if (target.error() != null) {
            return CommandResult.error(target.error());
        }
        if (isExempt(target)) {
            return CommandResult.error(msg(sender, "error.exempt", "type", type.id()));
        }

        String reason = reason(args, 1);
        Punishment punishment = service.punish(new PunishmentRequest(
                type, target.targetType(), target.key(), reason, null,
                sender.name(), sender.uuid(), serverName));
        service.undo(punishment.id()); // kicks are history only, never active

        applyToTarget(target, messages.fmtLocalized(targetLocale(target, sender), "kick.reason",
                "reason", reason, "id", punishment.id()));
        if (broadcastPunishments && !parsed.silent()) {
            // Kicks aren't timed: a separate key avoids rendering 'permanent' for {duration}.
            hook.broadcast(messages.fmtLocalized(sender.locale(), "broadcast.kick",
                    "type", type.id(),
                    "target", target.display(),
                    "reason", reason,
                    "operator", sender.name()));
        }
        return CommandResult.ok(msg(sender, "punish.success",
                "type", type.id(),
                "target", target.display(),
                "duration", "once",
                "reason", reason));
    }

    private CommandResult undo(Actor sender, PunishmentType type, String[] rawArgs, String permission) {
        if (!permitted(sender, permission)) {
            return denied(sender);
        }
        ParsedArgs parsed = ParsedArgs.of(rawArgs);
        String[] args = parsed.args();
        if (args.length < 1) {
            return usage(sender, "/" + type.id() + " [-s] <target>");
        }

        TargetResolution target = resolve(sender, args[0], type.isIp());
        if (target.error() != null) {
            return CommandResult.error(target.error());
        }
        int removed = service.undo(type, target.targetType(), target.key());
        if (removed == 0) {
            return CommandResult.error(msg(sender, "error.not-found",
                    "type", type.id(), "target", target.display()));
        }
        if (!parsed.silent()) {
            broadcast(sender, "broadcast.undo", type.id(), target.display(), null, "", sender.name());
        }
        return CommandResult.ok(msg(sender, "undo.success",
                "count", removed, "type", type.id(), "target", target.display()));
    }

    // ------------------------------------------------------------------
    // Listing commands
    // ------------------------------------------------------------------

    private CommandResult list(Actor sender, PunishmentType type, String label, String[] args) {
        if (!permitted(sender, label)) {
            return denied(sender);
        }
        OptionalIntHolder page = page(args);
        if (page.invalid()) {
            return CommandResult.error(msg(sender, "error.invalid-page"));
        }
        List<Punishment> entries = service.storage().activeByType(type, pageSize, (page.value() - 1) * pageSize);

        List<Component> lines = new ArrayList<>();
        lines.add(msg(sender, "list.header",
                "title", type.id().toUpperCase(Locale.ROOT), "page", page.value()));
        if (entries.isEmpty()) {
            lines.add(msg(sender, "list.empty"));
        } else {
            for (Punishment punishment : entries) {
                lines.add(entryLine(sender, punishment));
            }
        }
        lines.add(msg(sender, "list.footer", "command", label, "next", page.value() + 1));
        return CommandResult.ok(joinLines(lines));
    }

    private CommandResult history(Actor sender, String[] args) {
        if (!permitted(sender, "history")) {
            return denied(sender);
        }
        if (args.length < 1) {
            return usage(sender, "/history <player> [page]");
        }
        TargetResolution target = resolve(sender, args[0], false);
        if (target.error() != null) {
            return CommandResult.error(target.error());
        }
        OptionalIntHolder page = page(args.length > 1 ? Arrays.copyOfRange(args, 1, args.length) : new String[0]);
        if (page.invalid()) {
            return CommandResult.error(msg(sender, "error.invalid-page"));
        }

        List<Punishment> all = service.storage().history(TargetType.PLAYER, target.key());
        return paged(sender, "HISTORY: " + target.display(), "history", page.value(), all);
    }

    private CommandResult warns(Actor sender, String[] args) {
        if (!permitted(sender, "warns")) {
            return denied(sender);
        }
        if (args.length < 1) {
            return usage(sender, "/warns <player>");
        }
        TargetResolution target = resolve(sender, args[0], false);
        if (target.error() != null) {
            return CommandResult.error(target.error());
        }
        List<Punishment> warns = service.storage().history(TargetType.PLAYER, target.key()).stream()
                .filter(punishment -> punishment.type().isWarn())
                .toList();
        return paged(sender, "WARNS: " + target.display(), "warns", 1, warns);
    }

    private CommandResult blame(Actor sender, String[] args) {
        if (!permitted(sender, "blame")) {
            return denied(sender);
        }
        if (args.length < 1) {
            return usage(sender, "/blame <staff-name>");
        }
        String staff = args[0];
        return paged(sender, "BLAME: " + staff, "blame", 1, service.storage().byOperatorName(staff));
    }

    private CommandResult alts(Actor sender, String[] args) {
        if (!permitted(sender, "alts")) {
            return denied(sender);
        }
        if (args.length < 1) {
            return usage(sender, "/alts <player>");
        }
        TargetResolution target = resolve(sender, args[0], false);
        if (target.error() != null) {
            return CommandResult.error(target.error());
        }
        String ip = target.identity() == null ? null : target.identity().ip();
        if (ip == null && target.identity() != null) {
            ip = identities.lastIp(target.identity().uuid()).orElse(null);
        }
        if (ip == null) {
            return CommandResult.error(msg(sender, "error.no-ip", "target", target.display()));
        }
        List<PlayerIdentity> suspects = identities.alts(ip);
        List<Component> lines = new ArrayList<>();
        lines.add(msg(sender, "alts.header", "target", target.display()));
        if (suspects.isEmpty()) {
            lines.add(msg(sender, "list.empty"));
        } else {
            for (PlayerIdentity suspect : suspects) {
                lines.add(msg(sender, "alts.entry",
                        "name", suspect.name(), "uuid", suspect.uuid(), "ip", suspect.ip()));
            }
        }
        return CommandResult.ok(joinLines(lines));
    }

    // ------------------------------------------------------------------
    // Main command
    // ------------------------------------------------------------------

    private CommandResult main(Actor sender, String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            if (!permitted(sender, "help")) {
                return denied(sender);
            }
            List<Component> lines = new ArrayList<>();
            lines.add(msg(sender, "help.header", "version", AegisCore.version()));
            for (String command : List.of("ban", "ipban", "unban", "unbanip", "mute", "ipmute",
                    "unmute", "unmuteip", "warn", "ipwarn", "unwarn", "unwarnip", "kick", "ipkick",
                    "banlist", "mutelist", "history", "warns", "blame", "alts", "language",
                    "templates", "reload")) {
                lines.add(messages.fmtLocalized(sender.locale(), "help.line",
                        "command", command,
                        "description", messages.getLocalized(sender.locale(), "help." + command)));
            }
            return CommandResult.ok(joinLines(lines));
        }
        if (args[0].equalsIgnoreCase("language")) {
            if (!permitted(sender, "language")) {
                return denied(sender);
            }
            String available = String.join(", ", messages.availableLocales());
            if (args.length < 2) {
                return CommandResult.ok(msg(sender, "language.current",
                        "locale", sender.locale(), "available", available));
            }
            String requested = args[1];
            if (!messages.supports(requested)) {
                return CommandResult.error(msg(sender, "language.unknown",
                        "locale", requested, "available", available));
            }
            if (sender.uuid() == null) {
                return CommandResult.error(msg(sender, "language.players-only"));
            }
            language.setLanguage(sender.uuid(), requested);
            return CommandResult.ok(messages.fmtLocalized(requested, "language.changed", "locale", requested));
        }
        if (args[0].equalsIgnoreCase("templates")) {
            if (!permitted(sender, "templates")) {
                return denied(sender);
            }
            List<Component> lines = new ArrayList<>();
            lines.add(msg(sender, "templates.header"));
            if (templates.all().isEmpty()) {
                lines.add(msg(sender, "list.empty"));
            } else {
                for (Templates.Template template : templates.all().values()) {
                    lines.add(msg(sender, "templates.entry",
                            "name", template.name(),
                            "type", template.type() == null ? "any" : template.type().id(),
                            "duration", DurationParser.format(template.duration()),
                            "reason", template.reason()));
                }
            }
            return CommandResult.ok(joinLines(lines));
        }
        if (args[0].equalsIgnoreCase("reload")) {
            return reload(sender);
        }
        // /aegisbans <command> ... - forward to the matching top-level command.
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (KNOWN_COMMANDS.contains(sub)) {
            String[] rest = args.length > 1 ? Arrays.copyOfRange(args, 1, args.length) : new String[0];
            return dispatch(sender, sub, rest);
        }
        return CommandResult.error(msg(sender, "error.unknown-command"));
    }

    /** Dispatchable top-level commands, forwarded when used as /aegisbans <command>. */
    private static final Set<String> KNOWN_COMMANDS = Set.of(
            "ban", "ipban", "unban", "unbanip", "mute", "ipmute", "unmute", "unmuteip",
            "warn", "ipwarn", "unwarn", "unwarnip", "kick", "ipkick", "banlist", "mutelist",
            "history", "warns", "blame", "alts");

    private CommandResult reload(Actor sender) {
        if (!permitted(sender, "reload")) {
            return denied(sender);
        }
        if (reloadHook.getAsBoolean()) {
            return CommandResult.reload(msg(sender, "reload.success"));
        }
        return CommandResult.error(msg(sender, "reload.failed"));
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private Component msg(Actor sender, String key) {
        return messages.getLocalized(sender.locale(), key);
    }

    private Component msg(Actor sender, String key, Object... pairs) {
        return messages.fmtLocalized(sender.locale(), key, pairs);
    }

    private boolean permitted(Actor sender, String command) {
        return sender.hasPermission("aegisbans." + command) || sender.hasPermission("aegisbans.admin");
    }

    private CommandResult denied(Actor sender) {
        return CommandResult.error(msg(sender, "error.no-permission"));
    }

    private CommandResult usage(Actor sender, String command) {
        return CommandResult.error(msg(sender, "error.usage", "usage", command));
    }

    private static Component joinLines(List<Component> lines) {
        return Component.join(Component.newline(), lines);
    }

    /** Strips {@code -s} flag tokens. Only leading flags are scanned; a {@code -s} inside a reason is kept. */
    private record ParsedArgs(String[] args, boolean silent) {
        static ParsedArgs of(String[] input) {
            List<String> kept = new ArrayList<>(input.length);
            boolean silent = false;
            boolean targetSeen = false;
            for (String arg : input) {
                if (!targetSeen && arg.equalsIgnoreCase("-s")) {
                    silent = true;
                    continue;
                }
                targetSeen = true;
                kept.add(arg);
            }
            return new ParsedArgs(kept.toArray(new String[0]), silent);
        }
    }

    /** Whether token appears intended as a duration (starts with a digit) or permanence. */
    private static boolean looksLikeDuration(String token) {
        if (DurationParser.isPermanentToken(token)) {
            return true;
        }
        return !token.isEmpty() && Character.isDigit(token.charAt(0));
    }

    /** Only a leading-duration replacement: args[1] == #template. '#' inside a reason is untouched. */
    private static int templateIndex(String[] args) {
        return args.length > 1 && args[1].startsWith("#") ? 1 : -1;
    }

    private static String trailing(String[] args, int from) {
        if (from >= args.length) {
            return "";
        }
        return " " + String.join(" ", Arrays.copyOfRange(args, from, args.length));
    }

    private static String reason(String[] args, int start) {
        if (start >= args.length) {
            return "No reason given";
        }
        String joined = String.join(" ", Arrays.copyOfRange(args, start, args.length)).trim();
        return joined.isEmpty() ? "No reason given" : joined;
    }

    /** Locale of the punished player when online, otherwise the staff member's locale. */
    private String targetLocale(TargetResolution target, Actor sender) {
        if (target.identity() != null && target.identity().uuid() != null) {
            String locale = hook.locale(target.identity().uuid());
            if (locale != null && !locale.isBlank()) {
                return locale;
            }
        }
        return sender.locale();
    }

    private TargetResolution resolve(Actor sender, String input, boolean ipMode) {
        if (ipMode) {
            if (NetUtil.isIp(input)) {
                String normalized = NetUtil.normalizeIp(input);
                return new TargetResolution(normalized, null, normalized, TargetType.IP, null);
            }
            Optional<PlayerIdentity> identity = resolver.resolve(input);
            if (identity.isEmpty()) {
                return new TargetResolution(null, null, null, null,
                        msg(sender, "error.player-not-found", "target", input));
            }
            PlayerIdentity resolved = identity.get();
            String ip = resolved.ip();
            if (ip == null && resolved.uuid() != null) {
                ip = identities.lastIp(resolved.uuid()).orElse(null);
            }
            if (ip == null) {
                return new TargetResolution(null, null, null, null,
                        msg(sender, "error.no-ip", "target", input));
            }
            return new TargetResolution(ip, resolved, resolved.name() + " (" + ip + ")", TargetType.IP, null);
        }

        Optional<PlayerIdentity> identity = resolver.resolve(input);
        if (identity.isEmpty()) {
            return new TargetResolution(null, null, null, null,
                    msg(sender, "error.player-not-found", "target", input));
        }
        PlayerIdentity resolved = identity.get();
        return new TargetResolution(resolved.targetKey(), resolved,
                resolved.name() == null ? input : resolved.name(), TargetType.PLAYER, null);
    }

    private boolean isExempt(TargetResolution target) {
        if (target.identity() == null || target.identity().uuid() == null) {
            return false;
        }
        return hook.hasPermission(target.identity().uuid(), "aegisbans.exempt");
    }

    private void applyToTarget(TargetResolution target, Component reason) {
        if (target.targetType() == TargetType.IP && NetUtil.isIp(target.key())) {
            hook.kickIp(target.key(), reason); // includes any matching player; no duplicate kick
            return;
        }
        if (target.identity() != null && target.identity().uuid() != null) {
            hook.kick(target.identity().uuid(), reason);
        }
    }

    private void broadcast(Actor sender, String messageKey, String type, String target, Duration duration,
                           String reason, String operator) {
        if (!broadcastPunishments) {
            return;
        }
        hook.broadcast(messages.fmtLocalized(sender.locale(), messageKey,
                "type", type,
                "target", target,
                "duration", DurationParser.format(duration),
                "reason", reason,
                "operator", operator));
    }

    private OptionalIntHolder page(String[] args) {
        if (args.length == 0) {
            return new OptionalIntHolder(1, false);
        }
        try {
            int value = Integer.parseInt(args[0]);
            return new OptionalIntHolder(Math.max(1, value), false);
        } catch (NumberFormatException ignored) {
            return new OptionalIntHolder(1, true);
        }
    }

    private CommandResult paged(Actor sender, String title, String command, int page, List<Punishment> entries) {
        int from = Math.min((page - 1) * pageSize, entries.size());
        int to = Math.min(from + pageSize, entries.size());

        List<Component> lines = new ArrayList<>();
        lines.add(msg(sender, "list.header", "title", title, "page", page));
        if (from == to) {
            lines.add(msg(sender, "list.empty"));
        } else {
            for (Punishment punishment : entries.subList(from, to)) {
                lines.add(entryLine(sender, punishment));
            }
        }
        if (to < entries.size()) {
            lines.add(msg(sender, "list.footer", "command", command, "next", page + 1));
        }
        return CommandResult.ok(joinLines(lines));
    }

    private Component entryLine(Actor sender, Punishment punishment) {
        return messages.fmtLocalized(sender.locale(), "list.entry",
                "id", punishment.id(),
                "target", punishment.target(),
                "reason", punishment.reason(),
                "operator", punishment.operatorName(),
                "duration", punishment.type().isKick()
                        ? "once" : DurationParser.format(punishment.duration()),
                "date", TimeUtil.format(punishment.issuedAt()),
                "active", punishment.active(),
                "type", punishment.type().id());
    }

    private record TargetResolution(String key, PlayerIdentity identity, String display,
                                    TargetType targetType, Component error) {
    }

    private static final class OptionalIntHolder {
        private final int value;
        private final boolean invalid;

        OptionalIntHolder(int value, boolean invalid) {
            this.value = value;
            this.invalid = invalid;
        }

        int value() {
            return value;
        }

        boolean invalid() {
            return invalid;
        }
    }

    /** Convenience accessor used by platforms for mute checks. */
    public Optional<Punishment> currentMute(PlayerIdentity identity, Instant now) {
        return service.activeMute(identity, now);
    }
}
