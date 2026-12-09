package hukalan.hucznyEnderChest.util;

/**
 * Cancellable handle for a task scheduled through {@link SchedulerUtil}.
 *
 * <p>Replaces direct {@code org.bukkit.scheduler.BukkitTask} fields: Folia does not use
 * {@code BukkitTask} at all, it hands out {@code io.papermc.paper.threadedregions.scheduler.ScheduledTask}.
 * Code that only needs to remember and cancel a task therefore stores this interface instead of a
 * server specific type.</p>
 */
public interface SchedulerHandle {

    /** No-op handle, returned when a task could not be scheduled (e.g. during shutdown). */
    SchedulerHandle NONE = new SchedulerHandle() {
        @Override
        public void cancel() {
            // nothing was scheduled
        }

        @Override
        public boolean isCancelled() {
            return true;
        }
    };

    /** Cancels the task. Must never throw, cancelling an already finished task is a no-op. */
    void cancel();

    /** @return {@code true} when the task was cancelled, already finished or never scheduled */
    boolean isCancelled();
}
