package hukalan.hucznyEnderChest.util;

import org.bukkit.Location;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;

import java.util.logging.Level;

/**
 * Platform independent scheduling facade.
 *
 * <p>Bukkit's {@code Bukkit.getScheduler()} throws {@link UnsupportedOperationException} on Folia,
 * so every task of the plugin goes through this class. On Paper/Spigot it delegates to the classic
 * {@code BukkitScheduler}; on Folia it delegates to the region/entity/async schedulers. The Folia
 * implementation is loaded lazily through reflection so the plugin never links Folia classes on a
 * non-Folia server.</p>
 *
 * <p>Threading rules used by the call sites:</p>
 * <ul>
 *   <li>{@link #runAsync} - database, IO, HTTP and permission lookups,</li>
 *   <li>{@link #runForEntity} / {@link #runForSender} - anything touching a player or their
 *       inventory (open/close GUI, boss bars, chat),</li>
 *   <li>{@link #runAtLocation} - block manipulation (temporary search signs),</li>
 *   <li>{@link #runGlobal} - work that is not bound to a region (startup, console output).</li>
 * </ul>
 */
public final class SchedulerUtil {

    /** Present only on Folia servers. */
    private static final String FOLIA_SERVER_CLASS = "io.papermc.paper.threadedregions.RegionizedServer";

    private static final String FOLIA_BACKEND_CLASS =
            "hukalan.hucznyEnderChest.util.FoliaSchedulerBackend";

    private static volatile SchedulerBackend backend = new BukkitSchedulerBackend();
    private static volatile boolean folia = false;

    private SchedulerUtil() {
    }

    /**
     * Selects the scheduling backend. Must be called once from {@code onEnable}, before any task
     * is scheduled.
     */
    public static void init(Plugin plugin) {
        folia = isFoliaServer();
        backend = folia ? loadFoliaBackend(plugin) : new BukkitSchedulerBackend();
        if (plugin != null && folia) {
            plugin.getLogger().info("Folia detected - using region and entity schedulers.");
        }
    }

    /** @return {@code true} when the plugin runs on a Folia server */
    public static boolean isFolia() {
        return folia;
    }

    // --- Tasks bound to the main/global thread ---

    public static SchedulerHandle runGlobal(Plugin plugin, Runnable task) {
        if (task == null) {
            return SchedulerHandle.NONE;
        }
        try {
            return orNone(backend.runGlobal(plugin, task));
        } catch (RuntimeException e) {
            logFailure(plugin, "global task", e);
            return SchedulerHandle.NONE;
        }
    }

    public static SchedulerHandle runGlobalLater(Plugin plugin, Runnable task, long delayTicks) {
        if (task == null) {
            return SchedulerHandle.NONE;
        }
        try {
            return orNone(backend.runGlobalLater(plugin, task, delayTicks));
        } catch (RuntimeException e) {
            logFailure(plugin, "delayed global task", e);
            return SchedulerHandle.NONE;
        }
    }

    // --- Asynchronous work (database / IO / HTTP) ---

    public static SchedulerHandle runAsync(Plugin plugin, Runnable task) {
        if (task == null) {
            return SchedulerHandle.NONE;
        }
        try {
            return orNone(backend.runAsync(plugin, task));
        } catch (RuntimeException e) {
            logFailure(plugin, "async task", e);
            return SchedulerHandle.NONE;
        }
    }

    public static SchedulerHandle runAsyncTimer(Plugin plugin, Runnable task, long delayTicks, long periodTicks) {
        if (task == null) {
            return SchedulerHandle.NONE;
        }
        try {
            return orNone(backend.runAsyncTimer(plugin, task, delayTicks, periodTicks));
        } catch (RuntimeException e) {
            logFailure(plugin, "async timer", e);
            return SchedulerHandle.NONE;
        }
    }

    // --- Tasks bound to an entity (player) ---

    /**
     * Runs the task on the thread owning {@code entity}.
     *
     * @param retired optional callback executed instead of the task when the entity is gone
     */
    public static SchedulerHandle runForEntity(Plugin plugin, Entity entity, Runnable task, Runnable retired) {
        if (task == null || entity == null) {
            return SchedulerHandle.NONE;
        }
        try {
            return orNone(backend.runForEntity(plugin, entity, task, retired));
        } catch (RuntimeException e) {
            logFailure(plugin, "entity task", e);
            return SchedulerHandle.NONE;
        }
    }

    public static SchedulerHandle runForEntityLater(Plugin plugin, Entity entity, Runnable task,
                                                   Runnable retired, long delayTicks) {
        if (task == null || entity == null) {
            return SchedulerHandle.NONE;
        }
        try {
            return orNone(backend.runForEntityLater(plugin, entity, task, retired, delayTicks));
        } catch (RuntimeException e) {
            logFailure(plugin, "delayed entity task", e);
            return SchedulerHandle.NONE;
        }
    }

    public static SchedulerHandle runForEntityTimer(Plugin plugin, Entity entity, Runnable task,
                                                    Runnable retired, long delayTicks, long periodTicks) {
        if (task == null || entity == null) {
            return SchedulerHandle.NONE;
        }
        try {
            return orNone(backend.runForEntityTimer(plugin, entity, task, retired, delayTicks, periodTicks));
        } catch (RuntimeException e) {
            logFailure(plugin, "entity timer", e);
            return SchedulerHandle.NONE;
        }
    }

    /**
     * Runs the task where {@code sender} can safely be used: on the sender's region thread when it
     * is a player/entity, on the global thread for the console.
     */
    public static void runForSender(CommandSender sender, Plugin plugin, Runnable task) {
        if (task == null) {
            return;
        }
        if (sender instanceof Entity) {
            runForEntity(plugin, (Entity) sender, task, null);
        } else {
            runGlobal(plugin, task);
        }
    }

    // --- Tasks bound to a block/chunk ---

    /**
     * Runs the task on the region that owns the chunk of {@code location}.
     *
     * @return {@code false} when the task could not be scheduled (plugin disabled, unknown world),
     *         in which case the caller is responsible for a synchronous fallback
     */
    public static boolean runAtLocation(Plugin plugin, Location location, Runnable task) {
        if (task == null || location == null || location.getWorld() == null) {
            return false;
        }
        try {
            return backend.runAtLocation(plugin, location, task);
        } catch (RuntimeException e) {
            logFailure(plugin, "block task", e);
            return false;
        }
    }

    // --- Internals ---

    /**
     * @return {@code true} when the current thread may safely touch {@code entity} right now
     *         (always {@code true} on single threaded servers)
     */
    public static boolean isEntityThread(Entity entity) {
        if (entity == null) {
            return false;
        }
        return backend.isEntityThread(entity);
    }

    /**
     * @return {@code true} when the current thread may safely touch the chunk of {@code location}
     */
    public static boolean isLocationThread(Location location) {
        if (location == null || location.getWorld() == null) {
            return false;
        }
        return backend.isLocationThread(location);
    }

    private static boolean isFoliaServer() {
        try {
            Class.forName(FOLIA_SERVER_CLASS);
            return true;
        } catch (ClassNotFoundException e) {
            return false;
        }
    }

    private static SchedulerBackend loadFoliaBackend(Plugin plugin) {
        try {
            Class<?> backendClass = Class.forName(FOLIA_BACKEND_CLASS);
            return (SchedulerBackend) backendClass.getDeclaredConstructor().newInstance();
        } catch (Throwable t) {
            if (plugin != null) {
                plugin.getLogger().log(Level.WARNING,
                        "Folia was detected but its scheduler backend could not be loaded (" + t + "). "
                                + "Falling back to the Bukkit scheduler - region based features will not work.", t);
            }
            return new BukkitSchedulerBackend();
        }
    }

    private static SchedulerHandle orNone(SchedulerHandle handle) {
        return handle != null ? handle : SchedulerHandle.NONE;
    }

    private static void logFailure(Plugin plugin, String kind, RuntimeException e) {
        if (plugin == null) {
            return;
        }
        if (plugin.isEnabled()) {
            plugin.getLogger().warning("Could not schedule " + kind + ": " + e.getMessage());
        } else {
            plugin.getLogger().log(Level.FINE, "Could not schedule " + kind + " during shutdown", e);
        }
    }
}
