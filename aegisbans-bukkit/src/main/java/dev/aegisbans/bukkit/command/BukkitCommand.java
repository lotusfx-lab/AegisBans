package dev.aegisbans.bukkit.command;

import dev.aegisbans.bukkit.AegisBansBukkit;
import dev.aegisbans.bukkit.BukkitActor;
import dev.aegisbans.bukkit.menu.GuiMenu;
import dev.aegisbans.core.CommandResult;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

public final class BukkitCommand implements CommandExecutor, TabCompleter {

    private static final List<String> AEGISBANS_SUBCOMMANDS = List.of(
            "help", "reload", "language", "templates", "gui");
    private static final List<String> DURATIONS = List.of("perm", "30d", "7d", "1h", "30m");
    private static final Set<String> DURATION_COMMANDS = Set.of(
            "ban", "ipban", "mute", "ipmute", "warn", "ipwarn");
    private static final Set<String> TARGET_FIRST = Set.of(
            "ban", "ipban", "unban", "unbanip", "mute", "ipmute", "unmute", "unmuteip",
            "warn", "ipwarn", "unwarn", "unwarnip", "kick", "ipkick", "history", "warns", "alts");

    private final AegisBansBukkit plugin;

    public BukkitCommand(AegisBansBukkit plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (label.equalsIgnoreCase("aegisbans") && args.length > 0 && args[0].equalsIgnoreCase("gui")) {
            BukkitActor guiActor = new BukkitActor(sender, plugin.core().placeholderResolver(),
                    plugin.core().language(), plugin.tasks());
            boolean admin = sender.hasPermission("aegisbans.admin");
            if (!(admin || sender.hasPermission("aegisbans.gui"))) {
                guiActor.sendMessage(plugin.core().messages()
                        .getLocalized(guiActor.locale(), "error.no-permission"));
                return true;
            }
            if (!(sender instanceof Player player)) {
                guiActor.sendMessage(plugin.core().messages()
                        .getLocalized(guiActor.locale(), "error.players-only"));
                return true;
            }
            GuiMenu.View view = args.length > 1 ? GuiMenu.View.of(args[1]) : GuiMenu.View.BANS;
            new GuiMenu(plugin, view, 0).open(player);
            return true;
        }

        BukkitActor actor = new BukkitActor(sender, plugin.core().placeholderResolver(),
                plugin.core().language(), plugin.tasks());
        CommandResult result = plugin.core().dispatcher().dispatch(actor, label, args);
        actor.sendMessage(result.message());
        // We already rendered output; returning false would make Bukkit print usage too.
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 0) {
            return List.of();
        }
        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        String commandLabel = alias.toLowerCase(Locale.ROOT);

        if (commandLabel.equals("aegisbans")) {
            if (args.length == 1) {
                return matching(AEGISBANS_SUBCOMMANDS, prefix);
            }
            if (args.length == 2 && args[0].equalsIgnoreCase("language")) {
                return matching(plugin.core().messages().availableLocales(), prefix);
            }
            if (args.length == 2 && args[0].equalsIgnoreCase("gui")) {
                return matching(List.of("bans", "mutes", "warns"), prefix);
            }
            return List.of();
        }

        if (args.length == 1) {
            if (!TARGET_FIRST.contains(commandLabel)) {
                return List.of();
            }
            return matching(players(), prefix);
        }

        if (args.length == 2 && DURATION_COMMANDS.contains(commandLabel)) {
            List<String> suggestions = new ArrayList<>(DURATIONS);
            suggestions.add("#griefing");
            suggestions.add("#spam");
            suggestions.add("#advertising");
            suggestions.add("#hacking");
            suggestions.add("#rudeness");
            return matching(suggestions, prefix);
        }
        return List.of();
    }

    private static List<String> players() {
        List<String> names = new ArrayList<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            names.add(player.getName());
        }
        return names;
    }

    private static List<String> matching(List<String> candidates, String prefix) {
        return candidates.stream()
                .filter(name -> name.toLowerCase(Locale.ROOT).startsWith(prefix))
                .toList();
    }
}
