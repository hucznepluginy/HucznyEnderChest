package hukalan.hucznyEnderChest.util;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

/**
 * Classic Bukkit scheduler backend used on Spigot, Paper and every other single threaded fork.
 *
 * <p>There is only one thread, so an "entity task" and a "block task" are ordinary main thread
 * tasks - the entity/retired arguments are only meaningful on Folia.</p>
 */
final class BukkitSchedulerBackend implements SchedulerBackend {

    @Override
    public SchedulerHandle runGlobal(Plugin plugin, Runnable task) {
        return new BukkitHandle(Bukkit.getScheduler().runTask(plugin, task));
    }

    @Override
    public SchedulerHandle runGlobalLater(Plugin plugin, Runnable task, long delayTicks) {
        return new BukkitHandle(Bukkit.getScheduler().runTaskLater(plugin, task, Math.max(0L, delayTicks)));
    }

    @Override
    public SchedulerHandle runAsync(Plugin plugin, Runnable task) {
        return new BukkitHandle(Bukkit.getScheduler().runTaskAsynchronously(plugin, task));
    }

    @Override
    public SchedulerHandle runAsyncTimer(Plugin plugin, Runnable task, long delayTicks, long periodTicks) {
        return new BukkitHandle(Bukkit.getScheduler().runTaskTimerAsynchronously(plugin, task,
                Math.max(0L, delayTicks), Math.max(1L, periodTicks)));
    }

    @Override
    public SchedulerHandle runForEntity(Plugin plugin, Entity entity, Runnable task, Runnable retired) {
        return runGlobal(plugin, task);
    }

    @Override
    public SchedulerHandle runForEntityLater(Plugin plugin, Entity entity, Runnable task, Runnable retired, long delayTicks) {
        return runGlobalLater(plugin, task, delayTicks);
    }

    @Override
    public SchedulerHandle runForEntityTimer(Plugin plugin, Entity entity, Runnable task, Runnable retired,
                                             long delayTicks, long periodTicks) {
        final BukkitTask timer = Bukkit.getScheduler().runTaskTimer(plugin, task,
                Math.max(0L, delayTicks), Math.max(1L, periodTicks));
        return new BukkitHandle(timer);
    }

    @Override
    public boolean runAtLocation(Plugin plugin, Location location, Runnable task) {
        runGlobal(plugin, task);
        return true;
    }

    @Override
    public boolean isEntityThread(Entity entity) {
        // Single threaded servers: the main thread is the only thread allowed to touch entities
        return Bukkit.isPrimaryThread();
    }

    @Override
    public boolean isLocationThread(Location location) {
        return Bukkit.isPrimaryThread();
    }

    /** {@link SchedulerHandle} backed by a {@link BukkitTask}. */
    private static final class BukkitHandle implements SchedulerHandle {

        private final BukkitTask task;

        private BukkitHandle(BukkitTask task) {
            this.task = task;
        }

        @Override
        public void cancel() {
            if (task == null) {
                return;
            }
            try {
                task.cancel();
            } catch (RuntimeException ignored) {
                // task already finished
            }
        }

        @Override
        public boolean isCancelled() {
            return task == null || task.isCancelled();
        }
    }
}
