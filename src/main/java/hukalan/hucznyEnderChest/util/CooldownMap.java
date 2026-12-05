package hukalan.hucznyEnderChest.util;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * Thread-safe, self-cleaning cooldown registry.
 *
 * <p>Every entry remembers the {@link System#nanoTime()} timestamp until which the key is
 * considered "on cooldown". Time is read through an injectable {@link LongSupplier} so the
 * class stays deterministic (and testable) without sleeping.</p>
 *
 * <p>Entries are removed as soon as they expire, so long-running servers do not leak memory
 * for players that disconnect (see {@link #clear(Object)} for an explicit reset).</p>
 */
public final class CooldownMap<K> {

    private final Map<K, Long> expirations = new ConcurrentHashMap<>();
    private final LongSupplier nanoClock;

    public CooldownMap() {
        this(System::nanoTime);
    }

    CooldownMap(LongSupplier nanoClock) {
        this.nanoClock = nanoClock;
    }

    /**
     * Tries to acquire the key for {@code cooldownMillis} milliseconds.
     *
     * @return {@code true} when the key was not on cooldown and the cooldown was set,
     *         {@code false} when the action should be rejected
     */
    public boolean tryAcquire(K key, long cooldownMillis) {
        if (key == null) {
            return true;
        }
        final long now = nanoClock.getAsLong();
        if (cooldownMillis <= 0L) {
            expirations.remove(key);
            return true;
        }

        final long until = now + TimeUnit.MILLISECONDS.toNanos(cooldownMillis);
        final boolean[] acquired = {false};
        expirations.compute(key, (ignored, current) -> {
            if (current != null && current - now > 0L) {
                return current;
            }
            acquired[0] = true;
            return until;
        });
        return acquired[0];
    }

    /**
     * @return remaining cooldown in milliseconds, {@code 0} when the key is free
     */
    public long remainingMillis(K key) {
        if (key == null) {
            return 0L;
        }
        final Long until = expirations.get(key);
        if (until == null) {
            return 0L;
        }
        final long remainingNanos = until - nanoClock.getAsLong();
        if (remainingNanos <= 0L) {
            expirations.remove(key, until);
            return 0L;
        }
        return TimeUnit.NANOSECONDS.toMillis(remainingNanos) + 1L;
    }

    public boolean isOnCooldown(K key) {
        return remainingMillis(key) > 0L;
    }

    public void clear(K key) {
        if (key != null) {
            expirations.remove(key);
        }
    }

    public void clearAll() {
        expirations.clear();
    }

    /**
     * Drops every expired entry. Safe to call periodically (e.g. from a cleanup task).
     */
    public void purgeExpired() {
        final long now = nanoClock.getAsLong();
        expirations.entrySet().removeIf(entry -> entry.getValue() - now <= 0L);
    }

    public int size() {
        return expirations.size();
    }
}
