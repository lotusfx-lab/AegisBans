package dev.aegisbans.bukkit;

import dev.aegisbans.api.AegisApi;
import dev.aegisbans.api.AegisApiProvider;
import dev.aegisbans.bukkit.command.BukkitCommand;
import dev.aegisbans.bukkit.listener.ChatListener;
import dev.aegisbans.bukkit.listener.JoinListener;
import dev.aegisbans.bukkit.menu.GuiListener;
import dev.aegisbans.bukkit.placeholder.PapiSupport;
import dev.aegisbans.bukkit.scheduler.PlatformTasks;
import dev.aegisbans.core.AegisCore;
import dev.aegisbans.core.text.TextFeatures;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.IOException;

/** Bukkit / Spigot / Paper entry point. */
public final class AegisBansBukkit extends JavaPlugin {

    private volatile AegisCore core;
    private volatile AegisApi api;
    private PlatformTasks tasks;

    @Override
    public void onEnable() {
        try {
            this.core = buildCore();

            this.tasks = new PlatformTasks(this);
            if (tasks.folia()) {
                getLogger().info("Folia detected - using regionised schedulers");
            }

            PluginCommand command = getCommand("aegisbans");
            if (command != null) {
                BukkitCommand executor = new BukkitCommand(this);
                command.setExecutor(executor);
                command.setTabCompleter(executor);
            } else {
                getLogger().warning("The 'aegisbans' command was not registered in plugin.yml");
            }

            getServer().getPluginManager().registerEvents(new JoinListener(this), this);
            getServer().getPluginManager().registerEvents(new ChatListener(this), this);
            getServer().getPluginManager().registerEvents(new GuiListener(this), this);

            if (placeholderApiAvailable()) {
                try {
                    if (PapiSupport.registerExpansion(this)) {
                        getLogger().info("PlaceholderAPI expansion registered (%aegisbans_*)");
                    } else {
                        getLogger().warning("PlaceholderAPI expansion could not be registered");
                    }
                } catch (RuntimeException | LinkageError papiFailure) { // optional integration must not kill enable
                    getLogger().warning("PlaceholderAPI integration disabled: " + papiFailure.getMessage());
                }
            }

            publishApi(core.api());
            getLogger().info("AegisBans enabled (" + core.config().getString("storage.type", "H2") + " storage)");
        } catch (IOException | java.sql.SQLException | RuntimeException | LinkageError exception) {
            getLogger().severe("Could not enable AegisBans: " + exception.getMessage());
            exception.printStackTrace();
            onDisable();
            getServer().getPluginManager().disablePlugin(this);
        }
    }

    @Override
    public void onDisable() {
        AegisApi current = this.api;
        if (current != null) {
            try {
                AegisApiProvider.unregister(current);
                getServer().getServicesManager().unregister(AegisApi.class, current);
            } finally {
                this.api = null;
            }
        }
        AegisCore currentCore = this.core;
        if (currentCore != null) {
            try {
                currentCore.shutdown();
            } finally {
                this.core = null;
            }
        }
    }

    /** The public API, or null before the plugin finished enabling. */
    public AegisApi api() {
        return api;
    }

    public AegisCore core() {
        return core;
    }

    public PlatformTasks tasks() {
        return tasks;
    }

    private void publishApi(AegisApi newApi) {
        AegisApi previous = this.api;
        if (previous != null) {
            AegisApiProvider.unregister(previous);
            getServer().getServicesManager().unregister(AegisApi.class, previous);
        }
        this.api = newApi;
        AegisApiProvider.register(newApi);
        getServer().getServicesManager().register(AegisApi.class, newApi, this, ServicePriority.Normal);
    }

    private AegisCore buildCore() throws IOException, java.sql.SQLException {
        return buildCore(null);
    }

    private AegisCore buildCore(dev.aegisbans.core.api.EventBus sharedEvents)
            throws IOException, java.sql.SQLException {
        AegisCore built = new AegisCore(
                getDataFolder().toPath(),
                getServer().getName(),
                new BukkitPlatformHook(this),
                (storage, identities) -> new BukkitPlayerResolver(storage, identities),
                resource("config.yml"),
                resource("messages.yml"),
                this::reloadCore,
                sharedEvents);
        if (placeholderApiAvailable()) {
            built.setPlaceholderResolver(PapiSupport.resolver());
        }
        // Gradients/hex colours only render on 1.16.5+; older servers get legacy colours.
        built.messages().setRgbSupported(TextFeatures.supportsRgb(getServer().getBukkitVersion()));
        return built;
    }

    /** Pure Bukkit check: no PlaceholderAPI classes are referenced here. */
    private boolean placeholderApiAvailable() {
        org.bukkit.plugin.Plugin papi = getServer().getPluginManager().getPlugin("PlaceholderAPI");
        return papi != null && papi.isEnabled();
    }

    private boolean reloadCore() {
        AegisCore rebuilt;
        AegisCore previousSnapshot = this.core; // read once; 'previous' below re-checks for rollback
        try {
            rebuilt = buildCore(previousSnapshot == null ? null : previousSnapshot.events());
        } catch (IOException | java.sql.SQLException | RuntimeException exception) {
            getLogger().severe("Reload failed: " + exception.getMessage());
            return false;
        }

        AegisCore previous = this.core;
        this.core = rebuilt;

        try {
            publishApi(rebuilt.api());
        } catch (RuntimeException exception) {
            getLogger().severe("Reload failed re-registering API: " + exception.getMessage());
            // Best-effort recovery of the previously registered API + core.
            try {
                AegisApi previousApi = previous == null ? null : previous.api();
                if (previousApi != null) {
                    publishApi(previousApi);
                }
            } catch (RuntimeException rollbackFailure) {
                getLogger().warning("Could not restore previous API after reload failure");
            }
            this.core = previous;
            try {
                rebuilt.shutdown();
            } catch (RuntimeException ignored) { /* original failure wins */ }
            return false;
        }

        if (previous != null) {
            try {
                previous.shutdown();
            } catch (RuntimeException exception) {
                getLogger().warning("Could not close previous core after reload: " + exception.getMessage());
            }
        }
        getLogger().info("Configuration reloaded");
        return true;
    }

    private static java.io.InputStream resource(String name) {
        return AegisBansBukkit.class.getClassLoader().getResourceAsStream(name);
    }
}
