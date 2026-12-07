package dev.aegisbans.bukkit;

import dev.aegisbans.core.Actor;
import dev.aegisbans.core.LanguageService;
import dev.aegisbans.core.text.PlaceholderResolver;
import net.kyori.adventure.text.Component;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.UUID;

/** Uses Paper's native Adventure Audience support (Paper 1.16.5+). */
public final class BukkitActor implements Actor {

    private final CommandSender sender;
    private final PlaceholderResolver placeholders;
    private final LanguageService languages;
    private final dev.aegisbans.bukkit.scheduler.PlatformTasks tasks;

    public BukkitActor(CommandSender sender) {
        this(sender, PlaceholderResolver.noop(), null, null);
    }

    public BukkitActor(CommandSender sender, PlaceholderResolver placeholders, LanguageService languages) {
        this(sender, placeholders, languages, null);
    }

    public BukkitActor(CommandSender sender, PlaceholderResolver placeholders, LanguageService languages,
                       dev.aegisbans.bukkit.scheduler.PlatformTasks tasks) {
        this.sender = sender;
        this.placeholders = placeholders == null ? PlaceholderResolver.noop() : placeholders;
        this.languages = languages;
        this.tasks = tasks;
    }

    @Override
    public String name() {
        return sender.getName();
    }

    @Override
    public UUID uuid() {
        return sender instanceof Player player ? player.getUniqueId() : null;
    }

    @Override
    public boolean hasPermission(String permission) {
        return sender.hasPermission(permission);
    }

    @Override
    public void sendMessage(Component message) {
        if (tasks == null || !tasks.folia()) {
            sender.sendMessage(placeholders.resolve(uuid(), message));
            return;
        }
        if (sender instanceof Player player) { // Folia: touch player only on their region thread
            tasks.runFor(player, () -> {
                if (player.isOnline()) {
                    player.sendMessage(placeholders.resolve(uuid(), message));
                }
            });
        } else {
            tasks.runGlobal(() -> sender.sendMessage(placeholders.resolve(uuid(), message)));
        }
    }

    @Override
    public String locale() {
        if (languages == null) {
            return "en";
        }
        String client = sender instanceof Player player ? player.getLocale() : null;
        return languages.localeFor(uuid(), client);
    }
}
