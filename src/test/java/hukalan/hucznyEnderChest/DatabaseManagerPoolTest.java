package hukalan.hucznyEnderChest;

import hukalan.hucznyEnderChest.database.DatabaseManager;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.*;

import static org.junit.Assert.*;

public class DatabaseManagerPoolTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private DatabaseManager db;

    @Before
    public void setUp() {
        BukkitTestHarness.ensureInstalled();
    }

    @After
    public void tearDown() {
        if (db != null) {
            db.close();
        }
    }

    @Test
    public void hikariH2HandlesConcurrentReadsAndWrites() throws Exception {
        runConcurrentPoolTest("H2", "test_h2.db");
    }

    @Test
    public void hikariSqliteHandlesConcurrentReadsAndWritesWithoutBusyErrors() throws Exception {
        runConcurrentPoolTest("SQLite", "test_sqlite.db");
    }

    private void runConcurrentPoolTest(String dbType, String fileName) throws Exception {
        File dataFolder = tempFolder.newFolder(dbType.toLowerCase());
        Files.writeString(
                new File(dataFolder, "database.yml").toPath(),
                "type: " + dbType + "\nfile: \"" + fileName + "\"\n",
                StandardCharsets.UTF_8
        );

        Plugin plugin = BukkitTestHarness.createPluginProxy(dataFolder);
        db = new DatabaseManager(plugin);
        db.init();
        assertTrue(db.isFunctional());

        int threadCount = 12;
        int opsPerThread = 10;
        ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        CountDownLatch startGate = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();

        for (int t = 0; t < threadCount; t++) {
            final int workerIdx = t;
            futures.add(pool.submit(() -> {
                startGate.await();
                UUID playerUuid = UUID.nameUUIDFromBytes(("player-" + workerIdx).getBytes(StandardCharsets.UTF_8));
                String playerName = "Player" + workerIdx;

                for (int i = 1; i <= opsPerThread; i++) {
                    ItemStack[] items = new ItemStack[54];
                    items[0] = new ItemStack(Material.EMERALD, i);
                    db.saveChest(playerUuid, playerName, 1, 6, items);

                    ItemStack[] loaded = db.loadChest(playerUuid, 1, 54);
                    assertEquals(Material.EMERALD, loaded[0].getType());
                    assertEquals(i, loaded[0].getAmount());

                    Map<Integer, ItemStack[]> all = db.loadAllChests(playerUuid);
                    assertTrue(all.containsKey(1));
                }

                assertEquals(playerUuid, db.getPlayerUuid(playerName));
                assertTrue(db.hasPlayerData(playerUuid));
                return null;
            }));
        }

        startGate.countDown();
        for (Future<?> f : futures) {
            f.get(30, TimeUnit.SECONDS);
        }
        pool.shutdownNow();
    }
}
