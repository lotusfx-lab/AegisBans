package dev.aegisbans.bukkit.scheduler;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.function.Consumer;

/**
 * Scheduling abstraction that works on classic Paper and on Folia.
 *
 * <p>Folia has no global main thread: tasks run in the global region, on the
 * region owning an entity, or asynchronously. The Folia classes are accessed
 * reflectively so the plugin still compiles and runs against the normal
 * Paper API.
 */
public final class PlatformTasks {

    private static final String FOLIA_MARKER = "io.papermc.paper.threadedregions.RegionizedServer";
    private static final String ASYNC_SCHEDULER = "io.papermc.paper.threadedregions.scheduler.AsyncScheduler";
    private static final String GLOBAL_SCHEDULER = "io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler";
    private static final String ENTITY_SCHEDULER = "io.papermc.paper.threadedregions.scheduler.EntityScheduler";

    private final Plugin plugin;
    private final boolean folia;

    public PlatformTasks(Plugin plugin) {
        this.plugin = plugin;
        this.folia = classPresent(FOLIA_MARKER);
    }

    public boolean folia() {
        return folia;
    }

    /** Runs off the server threads (database work, identity writes). */
    public void runAsync(Runnable task) {
        if (!folia) {
            Bukkit.getScheduler().runTaskAsynchronously(plugin, task);
            return;
        }
        try {
            Object scheduler = Class.forName("org.bukkit.Server")
                    .getMethod("getAsyncScheduler").invoke(Bukkit.getServer());
            Method runNow = Class.forName(ASYNC_SCHEDULER)
                    .getMethod("runNow", Plugin.class, Consumer.class);
            runNow.invoke(scheduler, plugin, (Consumer<Object>) ignored -> task.run());
        } catch (java.lang.reflect.InvocationTargetException exception) {
            throw new IllegalStateException("Folia async scheduling failed",
                    exception.getCause() == null ? exception : exception.getCause());
        } catch (ReflectiveOperationException | RuntimeException exception) {
            throw new IllegalStateException("Folia async scheduling failed", exception);
        }
    }

    /** Runs on the global region thread (non-entity work such as broadcasts). */
    public void runGlobal(Runnable task) {
        if (!folia) {
            Bukkit.getScheduler().runTask(plugin, task);
            return;
        }
        try {
            Object scheduler = Class.forName("org.bukkit.Server")
                    .getMethod("getGlobalRegionScheduler").invoke(Bukkit.getServer());
            Method run = Class.forName(GLOBAL_SCHEDULER).getMethod("run", Plugin.class, Consumer.class);
            run.invoke(scheduler, plugin, (Consumer<Object>) ignored -> task.run());
        } catch (java.lang.reflect.InvocationTargetException exception) {
            throw new IllegalStateException("Folia global scheduling failed",
                    exception.getCause() == null ? exception : exception.getCause());
        } catch (ReflectiveOperationException | RuntimeException exception) {
            throw new IllegalStateException("Folia global scheduling failed", exception);
        }
    }

    /** Runs on the thread owning the player (required for inventory and kick calls on Folia). */
    public void runFor(Player player, Runnable task) {
        if (!folia) {
            Bukkit.getScheduler().runTask(plugin, task);
            return;
        }
        try {
            Object scheduler = player.getClass().getMethod("getScheduler").invoke(player);
            Method run = Class.forName(ENTITY_SCHEDULER)
                    .getMethod("run", Plugin.class, Consumer.class, Runnable.class);
            run.invoke(scheduler, plugin, (Consumer<Object>) ignored -> task.run(), (Runnable) () -> { });
        } catch (java.lang.reflect.InvocationTargetException exception) {
            throw new IllegalStateException("Folia entity scheduling failed",
                    exception.getCause() == null ? exception : exception.getCause());
        } catch (ReflectiveOperationException | RuntimeException exception) {
            throw new IllegalStateException("Folia entity scheduling failed", exception);
        }
    }

    private static boolean classPresent(String name) {
        try {
            Class.forName(name);
            return true;
        } catch (ClassNotFoundException | LinkageError ignored) {
            return false;
        }
    }
}
