package hukalan.hucznyEnderChest.util;

import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;

/**
 * Internal scheduling strategy behind {@link SchedulerUtil}.
 *
 * <p>Two implementations exist:</p>
 * <ul>
 *   <li>{@link BukkitSchedulerBackend} - classic single threaded Bukkit/Paper/Spigot scheduler,</li>
 *   <li>{@code FoliaSchedulerBackend} - region/entity/async schedulers of Folia.</li>
 * </ul>
 *
 * <p>All delays and periods are expressed in <b>ticks</b> (like the Bukkit API), the Folia
 * implementation converts them to milliseconds where its API requires that.</p>
 */
interface SchedulerBackend {

    /** Runs on the main/global thread as soon as possible. */
    SchedulerHandle runGlobal(Plugin plugin, Runnable task);

    /** Runs on the main/global thread after {@code delayTicks}. */
    SchedulerHandle runGlobalLater(Plugin plugin, Runnable task, long delayTicks);

    /** Runs on an asynchronous worker thread as soon as possible. */
    SchedulerHandle runAsync(Plugin plugin, Runnable task);

    /** Repeating asynchronous task (database reconnects, IO loops). */
    SchedulerHandle runAsyncTimer(Plugin plugin, Runnable task, long delayTicks, long periodTicks);

    /**
     * Runs the task on the thread that owns {@code entity}.
     *
     * @param retired invoked on the owning thread instead of the task when the entity is gone
     *                (may be {@code null})
     */
    SchedulerHandle runForEntity(Plugin plugin, Entity entity, Runnable task, Runnable retired);

    /** Delayed variant of {@link #runForEntity(Plugin, Entity, Runnable, Runnable)}. */
    SchedulerHandle runForEntityLater(Plugin plugin, Entity entity, Runnable task, Runnable retired, long delayTicks);

    /** Repeating variant of {@link #runForEntity(Plugin, Entity, Runnable, Runnable)}. */
    SchedulerHandle runForEntityTimer(Plugin plugin, Entity entity, Runnable task, Runnable retired,
                                      long delayTicks, long periodTicks);

    /**
     * Runs the task on the thread that owns the chunk of {@code location}.
     *
     * @return {@code false} when the task could not be scheduled at all
     */
    boolean runAtLocation(Plugin plugin, Location location, Runnable task);

    /**
     * @return {@code true} when the current thread may safely touch {@code entity} right now
     *         (always true on single threaded servers)
     */
    boolean isEntityThread(Entity entity);

    /**
     * @return {@code true} when the current thread may safely touch the chunk of {@code location}
     */
    boolean isLocationThread(Location location);
}
