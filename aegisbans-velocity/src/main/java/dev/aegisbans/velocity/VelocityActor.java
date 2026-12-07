package dev.aegisbans.velocity;

import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.proxy.Player;
import dev.aegisbans.core.Actor;
import java.util.Locale;
import dev.aegisbans.core.LanguageService;
import net.kyori.adventure.text.Component;

import java.util.UUID;

public final class VelocityActor implements Actor {

    private final CommandSource source;
    private final LanguageService languages;

    public VelocityActor(CommandSource source) {
        this(source, null);
    }

    public VelocityActor(CommandSource source, LanguageService languages) {
        this.source = source;
        this.languages = languages;
    }

    @Override
    public String name() {
        return source instanceof Player player ? player.getUsername() : "CONSOLE";
    }

    @Override
    public UUID uuid() {
        return source instanceof Player player ? player.getUniqueId() : null;
    }

    @Override
    public boolean hasPermission(String permission) {
        return source.hasPermission(permission);
    }

    @Override
    public void sendMessage(Component message) {
        source.sendMessage(message);
    }

    @Override
    public String locale() {
        if (languages == null) {
            return "en";
        }
        if (source instanceof Player player) {
            return languages.localeFor(player.getUniqueId(), clientLocale(player));
        }
        return languages.localeFor(null, null);
    }

    /** Nullable on Velocity until client settings arrive. */
    public static String clientLocale(Player player) {
        Locale locale = player.getEffectiveLocale();
        return locale == null ? null : locale.toLanguageTag();
    }
}
