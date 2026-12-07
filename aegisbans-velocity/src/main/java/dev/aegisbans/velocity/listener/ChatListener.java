package dev.aegisbans.velocity.listener;

import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.player.PlayerChatEvent;
import dev.aegisbans.core.DurationParser;
import dev.aegisbans.api.PlayerIdentity;
import dev.aegisbans.api.Punishment;
import dev.aegisbans.velocity.AegisBansVelocity;
import dev.aegisbans.velocity.VelocityActor;
import dev.aegisbans.velocity.VelocityPlayerResolver;
import net.kyori.adventure.text.Component;

import java.time.Instant;

public final class ChatListener {

    private final AegisBansVelocity plugin;

    public ChatListener(AegisBansVelocity plugin) {
        this.plugin = plugin;
    }

    @Subscribe
    public void onChat(PlayerChatEvent event) {
        PlayerIdentity identity = VelocityPlayerResolver.fromPlayer(event.getPlayer());
        Punishment mute = plugin.core().service().activeMute(identity, Instant.now()).orElse(null);
        if (mute == null) {
            return;
        }
        event.setResult(PlayerChatEvent.ChatResult.denied());
        String locale = plugin.core().language().localeFor(event.getPlayer().getUniqueId(),
                VelocityActor.clientLocale(event.getPlayer()));
        Component message = plugin.core().messages().fmtLocalized(locale, "mute.blocked",
                "reason", mute.reason(),
                "duration", dev.aegisbans.core.TimeUtil.formatRemaining(mute.expiresAt(), Instant.now()));
        event.getPlayer().sendMessage(message);
    }
}
