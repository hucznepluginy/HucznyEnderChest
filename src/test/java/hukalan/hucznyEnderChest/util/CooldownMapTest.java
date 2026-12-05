package hukalan.hucznyEnderChest.util;

import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class CooldownMapTest {

    @Test
    public void firstAcquireSucceedsAndSecondIsRejected() {
        CooldownMap<String> map = new CooldownMap<>();

        assertTrue(map.tryAcquire("p", 1000L));
        assertFalse(map.tryAcquire("p", 1000L));
    }

    @Test
    public void independentKeysDoNotBlockEachOther() {
        CooldownMap<String> map = new CooldownMap<>();

        assertTrue(map.tryAcquire("a", 1000L));
        assertTrue(map.tryAcquire("b", 1000L));
    }

    @Test
    public void acquireSucceedsAgainAfterExpiration() {
        AtomicLong clock = new AtomicLong(0L);
        CooldownMap<String> map = new CooldownMap(clock::get);

        assertTrue(map.tryAcquire("p", 500L));
        clock.addAndGet(TimeUnit.MILLISECONDS.toNanos(499L));
        assertFalse(map.tryAcquire("p", 500L));
        clock.addAndGet(TimeUnit.MILLISECONDS.toNanos(2L));
        assertTrue(map.tryAcquire("p", 500L));
    }

    @Test
    public void remainingMillisReportsRemainingTime() {
        AtomicLong clock = new AtomicLong(0L);
        CooldownMap<String> map = new CooldownMap(clock::get);

        map.tryAcquire("p", 1000L);
        assertTrue(map.remainingMillis("p") > 0L);
        assertTrue(map.isOnCooldown("p"));

        clock.addAndGet(TimeUnit.MILLISECONDS.toNanos(1000L));
        assertEquals(0L, map.remainingMillis("p"));
        assertFalse(map.isOnCooldown("p"));
    }

    @Test
    public void zeroCooldownNeverBlocks() {
        CooldownMap<String> map = new CooldownMap();

        assertTrue(map.tryAcquire("p", 0L));
        assertTrue(map.tryAcquire("p", 0L));
    }

    @Test
    public void clearRemovesEntry() {
        CooldownMap<String> map = new CooldownMap();

        map.tryAcquire("p", 10_000L);
        map.clear("p");

        assertFalse(map.isOnCooldown("p"));
        assertTrue(map.tryAcquire("p", 10_000L));
    }

    @Test
    public void purgeExpiredKeepsOnlyActiveEntries() {
        AtomicLong clock = new AtomicLong(0L);
        CooldownMap<String> map = new CooldownMap(clock::get);

        map.tryAcquire("short", 100L);
        map.tryAcquire("long", 10_000L);
        assertEquals(2, map.size());

        clock.addAndGet(TimeUnit.MILLISECONDS.toNanos(200L));
        map.purgeExpired();

        assertEquals(1, map.size());
        assertTrue(map.isOnCooldown("long"));
        assertFalse(map.isOnCooldown("short"));
    }

    @Test
    public void concurrentAcquireLetsExactlyOneCallerThrough() throws Exception {
        CooldownMap<String> map = new CooldownMap();
        int threads = 16;
        AtomicInteger winners = new AtomicInteger();
        CountDownLatch start = new CountDownLatch(1);
        CountDownLatch done = new CountDownLatch(threads);
        ExecutorService pool = Executors.newFixedThreadPool(threads);

        try {
            for (int i = 0; i < threads; i++) {
                pool.submit(() -> {
                    try {
                        start.await();
                        if (map.tryAcquire("shared", 5000L)) {
                            winners.incrementAndGet();
                        }
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    } finally {
                        done.countDown();
                    }
                });
            }
            start.countDown();
            assertTrue("threads did not finish in time", done.await(10, TimeUnit.SECONDS));
        } finally {
            pool.shutdownNow();
        }

        assertEquals(1, winners.get());
    }
}
