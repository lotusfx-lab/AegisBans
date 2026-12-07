package dev.aegisbans.velocity;

import com.google.inject.Inject;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.ProxyServer;
import dev.aegisbans.api.AegisApi;
import dev.aegisbans.api.AegisApiProvider;
import dev.aegisbans.core.AegisCore;
import dev.aegisbans.velocity.command.VelocityCommand;
import dev.aegisbans.velocity.listener.ChatListener;
import dev.aegisbans.velocity.listener.JoinListener;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

/** Velocity proxy entry point. */
@Plugin(
        id = "aegisbans",
        name = "AegisBans",
        version = "1.0.0",
        description = "A fresh, multi-platform punishment plugin (ban, mute, warn, kick)",
        authors = {"AegisBans"}
)
public final class AegisBansVelocity {

    /** All labels registered on the proxy. The alias used becomes the shared command label. */
    public static final List<String> COMMANDS = List.of(
            "aegisbans", "ban", "ipban", "unban", "unbanip", "mute", "ipmute", "unmute",
            "unmuteip", "warn", "ipwarn", "unwarn", "unwarnip", "kick", "ipkick",
            "banlist", "mutelist", "history", "warns", "blame", "alts", "reload");

    private final ProxyServer server;
    private final Logger logger;
    private final Path dataDirectory;

    private volatile AegisCore core;

    @Inject
    public AegisBansVelocity(ProxyServer server, Logger logger, @DataDirectory Path dataDirectory) {
        this.server = server;
        this.logger = logger;
        this.dataDirectory = dataDirectory;
    }

    @Subscribe
    public void onInitialize(ProxyInitializeEvent event) {
        try {
            this.core = buildCore();
        } catch (IOException | java.sql.SQLException | RuntimeException exception) {
            logger.error("Could not enable AegisBans", exception);
            return;
        }

        VelocityCommand executor = new VelocityCommand(this);
        var commands = server.getCommandManager();
        for (String alias : COMMANDS) {
            commands.register(commands.metaBuilder(alias).plugin(this).build(), executor);
        }

        server.getEventManager().register(this, new JoinListener(this));
        server.getEventManager().register(this, new ChatListener(this));
        AegisApiProvider.register(core.api());
        logger.info("AegisBans enabled (" + core.config().getString("storage.type", "H2") + " storage)");
    }

    @Subscribe
    public void onShutdown(ProxyShutdownEvent event) {
        AegisCore current = this.core;
        if (current == null) {
            return;
        }
        try {
            AegisApiProvider.unregister(current.api());
        } finally {
            try {
                current.shutdown();
            } finally {
                this.core = null;
            }
        }
    }

    /** The public API, or null before the plugin finished enabling. */
    public AegisApi api() {
        return core == null ? null : core.api();
    }

    public AegisCore core() {
        return core;
    }

    public ProxyServer server() {
        return server;
    }

    public Logger logger() {
        return logger;
    }

    private AegisCore buildCore() throws IOException, java.sql.SQLException {
        return buildCore(null);
    }

    private AegisCore buildCore(dev.aegisbans.core.api.EventBus sharedEvents)
            throws IOException, java.sql.SQLException {
        return new AegisCore(
                dataDirectory,
                "velocity",
                new VelocityPlatformHook(this),
                (storage, identities) -> new VelocityPlayerResolver(server, storage, identities),
                resource("config.yml"),
                resource("messages.yml"),
                this::reloadCore,
                sharedEvents);
    }

    private boolean reloadCore() {
        AegisCore rebuilt;
        AegisCore previousSnapshot = this.core;
        try {
            rebuilt = buildCore(previousSnapshot == null ? null : previousSnapshot.events());
        } catch (IOException | java.sql.SQLException | RuntimeException exception) {
            logger.error("Reload failed", exception);
            return false;
        }

        AegisCore previous = this.core;
        this.core = rebuilt;

        if (previous != null) {
            AegisApiProvider.unregister(previous.api());
        }
        AegisApiProvider.register(rebuilt.api());

        if (previous != null) {
            try {
                previous.shutdown();
            } catch (RuntimeException exception) {
                // Rebuilt core/provider are already valid; log shutdown failure
                // rather than tearing down rebuilt.
                logger.error("Could not close previous core", exception);
            }
        }
        logger.info("Configuration reloaded");
        return true;
    }

    private static java.io.InputStream resource(String name) {
        return AegisBansVelocity.class.getClassLoader().getResourceAsStream(name);
    }
}
