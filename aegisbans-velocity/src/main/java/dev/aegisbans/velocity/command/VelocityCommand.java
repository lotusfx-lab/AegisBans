package dev.aegisbans.velocity.command;

import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.proxy.Player;
import dev.aegisbans.core.CommandResult;
import dev.aegisbans.velocity.AegisBansVelocity;
import dev.aegisbans.velocity.VelocityActor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class VelocityCommand implements SimpleCommand {

    private static final List<String> AEGISBANS_SUBCOMMANDS =
            List.of("help", "reload", "language", "templates");
    private static final List<String> DURATIONS = List.of("perm", "30d", "7d", "1h", "30m");
    /** Commands that accept [duration] as the second argument. */
    private static final Set<String> DURATION_COMMANDS =
            Set.of("ban", "ipban", "mute", "ipmute", "warn", "ipwarn");
    /** Commands whose first argument is a player or IP. */
    private static final Set<String> TARGET_FIRST = Set.of(
            "ban", "ipban", "unban", "unbanip", "mute", "ipmute", "unmute", "unmuteip",
            "warn", "ipwarn", "unwarn", "unwarnip", "kick", "ipkick", "history", "warns", "alts");

    private final AegisBansVelocity plugin;

    public VelocityCommand(AegisBansVelocity plugin) {
        this.plugin = plugin;
    }

    @Override
    public void execute(Invocation invocation) {
        VelocityActor actor = new VelocityActor(invocation.source(), plugin.core().language());
        CommandResult result = plugin.core().dispatcher().dispatch(
                actor, invocation.alias(), invocation.arguments());
        actor.sendMessage(result.message());
    }

    @Override
    public List<String> suggest(Invocation invocation) {
        String[] args = invocation.arguments();
        if (args.length == 0) {
            return List.of();
        }
        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        String alias = invocation.alias().toLowerCase(Locale.ROOT);

        if (alias.equals("aegisbans")) {
            if (args.length == 1) {
                return matching(AEGISBANS_SUBCOMMANDS, prefix);
            }
            if (args.length == 2 && args[0].equalsIgnoreCase("language")) {
                return matching(plugin.core() == null
                        ? List.of() : plugin.core().messages().availableLocales(), prefix);
            }
            return List.of();
        }

        if (args.length == 1) {
            if (!TARGET_FIRST.contains(alias)) {
                return List.of();
            }
            // Suggest online players; for IP commands raw IPs can still be typed.
            List<String> players = new ArrayList<>();
            for (Player player : plugin.server().getAllPlayers()) {
                players.add(player.getUsername());
            }
            return matching(players, prefix);
        }

        if (args.length == 2 && DURATION_COMMANDS.contains(alias)) {
            return matching(DURATIONS, prefix);
        }
        return List.of();
    }

    private static List<String> matching(List<String> candidates, String prefix) {
        return candidates.stream()
                .filter(name -> name.toLowerCase(Locale.ROOT).startsWith(prefix))
                .toList();
    }
}
