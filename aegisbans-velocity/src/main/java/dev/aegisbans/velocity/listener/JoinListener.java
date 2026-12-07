package dev.aegisbans.velocity.listener;

import com.velocitypowered.api.event.ResultedEvent;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.LoginEvent;
import dev.aegisbans.core.DurationParser;
import dev.aegisbans.api.PlayerIdentity;
import dev.aegisbans.api.Punishment;
import dev.aegisbans.velocity.AegisBansVelocity;
import dev.aegisbans.velocity.VelocityActor;
import dev.aegisbans.velocity.VelocityPlayerResolver;
import net.kyori.adventure.text.Component;

import java.time.Instant;

public final class JoinListener {

    private final AegisBansVelocity plugin;

    public JoinListener(AegisBansVelocity plugin) {
        this.plugin = plugin;
    }

    @Subscribe
    public void onLogin(LoginEvent event) {
        PlayerIdentity identity = VelocityPlayerResolver.fromPlayer(event.getPlayer());
        // Persistence is a background write; the ban decision is a lock-free cache read.
        plugin.server().getScheduler().buildTask(plugin, () -> {
            try {
                plugin.core().identities().record(identity.uuid(), identity.name(), identity.ip());
            } catch (RuntimeException exception) {
                // Make sure identity persistence failures are logged, not silently dropped.
                plugin.logger().warn("Could not persist login identity for {}", identity.uuid(), exception);
            }
        }).schedule();

        Punishment ban = plugin.core().service().activeBan(identity, Instant.now()).orElse(null);
        if (ban == null) {
            return;
        }
        String locale = plugin.core().language().localeFor(event.getPlayer().getUniqueId(),
                VelocityActor.clientLocale(event.getPlayer()));
        Component message = plugin.core().messages().fmtLocalized(locale, "kick.ban",
                "reason", ban.reason(),
                "duration", dev.aegisbans.core.TimeUtil.formatRemaining(ban.expiresAt(), Instant.now()),
                "id", ban.id());
        event.setResult(ResultedEvent.ComponentResult.denied(message));
    }
}
