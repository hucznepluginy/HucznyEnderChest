package hukalan.hucznyEnderChest.util;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.plugin.Plugin;

import java.util.concurrent.TimeUnit;

/**
 * Folia scheduling backend.
 *
 * <p><b>This class must only be loaded when Folia is detected</b> (see {@link SchedulerUtil}).
 * It references {@code io.papermc.paper.threadedregions.scheduler.*} and the region scheduler
 * accessors on {@link Bukkit}, which do not exist on Spigot - loading it there would fail with a
 * {@link NoClassDefFoundError} even though {@code getScheduler()} never runs.</p>
 *
 * <p>Mapping used by the plugin:</p>
 * <ul>
 *   <li>player/entity bound work -&gt; {@code Entity#getScheduler()} (owns that entity's region),</li>
 *   <li>world wide bookkeeping -&gt; {@link Bukkit#getGlobalRegionScheduler()},</li>
 *   <li>block work -&gt; {@link Bukkit#getRegionScheduler()} (chunk of the block),</li>
 *   <li>database/IO/HTTP -&gt; {@link Bukkit#getAsyncScheduler()}.</li>
 * </ul>
 */
public final class FoliaSchedulerBackend implements SchedulerBackend {

    private static final long MILLIS_PER_TICK = 50L;

    public FoliaSchedulerBackend() {
        // public no-arg constructor: instantiated reflectively by SchedulerUtil
    }

    @Override
    public SchedulerHandle runGlobal(Plugin plugin, Runnable task) {
        return new FoliaHandle(Bukkit.getGlobalRegionScheduler().run(plugin, scheduled -> task.run()));
    }

    @Override
    public SchedulerHandle runGlobalLater(Plugin plugin, Runnable task, long delayTicks) {
        return new FoliaHandle(Bukkit.getGlobalRegionScheduler()
                .runDelayed(plugin, scheduled -> task.run(), Math.max(1L, delayTicks)));
    }

    @Override
    public SchedulerHandle runAsync(Plugin plugin, Runnable task) {
        return new FoliaHandle(Bukkit.getAsyncScheduler().runNow(plugin, scheduled -> task.run()));
    }

    @Override
    public SchedulerHandle runAsyncTimer(Plugin plugin, Runnable task, long delayTicks, long periodTicks) {
        long delayMillis = Math.max(MILLIS_PER_TICK, delayTicks * MILLIS_PER_TICK);
        long periodMillis = Math.max(MILLIS_PER_TICK, periodTicks * MILLIS_PER_TICK);
        return new FoliaHandle(Bukkit.getAsyncScheduler().runAtFixedRate(plugin, scheduled -> task.run(),
                delayMillis, periodMillis, TimeUnit.MILLISECONDS));
    }

    @Override
    public SchedulerHandle runForEntity(Plugin plugin, Entity entity, Runnable task, Runnable retired) {
        return new FoliaHandle(entity.getScheduler().run(plugin, scheduled -> task.run(), retired));
    }

    @Override
    public SchedulerHandle runForEntityLater(Plugin plugin, Entity entity, Runnable task, Runnable retired, long delayTicks) {
        return new FoliaHandle(entity.getScheduler().runDelayed(plugin, scheduled -> task.run(), retired,
                Math.max(1L, delayTicks)));
    }

    @Override
    public SchedulerHandle runForEntityTimer(Plugin plugin, Entity entity, Runnable task, Runnable retired,
                                             long delayTicks, long periodTicks) {
        return new FoliaHandle(entity.getScheduler().runAtFixedRate(plugin, scheduled -> task.run(), retired,
                Math.max(1L, delayTicks), Math.max(1L, periodTicks)));
    }

    @Override
    public boolean runAtLocation(Plugin plugin, Location location, Runnable task) {
        World world = location.getWorld();
        if (world == null) {
            return false;
        }
        Bukkit.getRegionScheduler().run(plugin, location, scheduled -> task.run());
        return true;
    }

    @Override
    public boolean isEntityThread(Entity entity) {
        return entity != null && Bukkit.isOwnedByCurrentRegion(entity);
    }

    @Override
    public boolean isLocationThread(Location location) {
        return location != null && location.getWorld() != null
                && Bukkit.isOwnedByCurrentRegion(location);
    }

    /** {@link SchedulerHandle} backed by a Folia {@link ScheduledTask}. */
    private static final class FoliaHandle implements SchedulerHandle {

        private final ScheduledTask task;

        private FoliaHandle(ScheduledTask task) {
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
