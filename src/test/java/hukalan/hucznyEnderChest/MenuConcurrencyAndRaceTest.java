package hukalan.hucznyEnderChest;

import hukalan.hucznyEnderChest.config.ConfigManager;
import hukalan.hucznyEnderChest.database.DatabaseManager;
import hukalan.hucznyEnderChest.gui.EnderChestHolder;
import hukalan.hucznyEnderChest.gui.MenuManager;
import hukalan.hucznyEnderChest.gui.SelectorHolder;
import hukalan.hucznyEnderChest.listener.EnderChestListener;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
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
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class MenuConcurrencyAndRaceTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private File dataFolder;
    private Plugin plugin;
    private ConfigManager configManager;
    private DatabaseManager db;
    private MenuManager menuManager;

    @Before
    public void setUp() throws Exception {
        BukkitTestHarness.ensureInstalled();
        BukkitTestHarness.resetMainExecutor();

        dataFolder = tempFolder.getRoot();
        plugin = BukkitTestHarness.createPluginProxy(dataFolder);

        // Save default resources into temp folder
        plugin.saveResource("config.yml", false);
        plugin.saveResource("sounds.yml", false);
        plugin.saveResource("lang/en.yml", false);
        Files.writeString(new File(dataFolder, "database.yml").toPath(), "type: H2\nfile: \"race_test.db\"\n", StandardCharsets.UTF_8);

        configManager = new ConfigManager(plugin);
        configManager.load();
    }

    @After
    public void tearDown() {
        if (menuManager != null) {
            menuManager.awaitPendingSaves();
        }
        if (db != null) {
            db.close();
        }
        BukkitTestHarness.resetMainExecutor();
    }

    @Test
    public void bug1_switchToSelectorWaitsForWriteBeforeReadAndPreventsDoubleSave() throws Exception {
        AtomicInteger saveCallCount = new AtomicInteger(0);

        db = new DatabaseManager(plugin) {
            @Override
            public void saveChest(UUID uuid, String name, int chestId, int rows, ItemStack[] items) throws Exception {
                saveCallCount.incrementAndGet();
                // Artificially slow down save so any race condition would immediately trigger!
                Thread.sleep(50);
                super.saveChest(uuid, name, chestId, rows, items);
            }
        };
        db.init();
        menuManager = new MenuManager(plugin, configManager, db);

        UUID uuid = UUID.randomUUID();
        Player player = BukkitTestHarness.registerOnlinePlayer(uuid, "Tester", Set.of("hucznyenderchest.player"));

        // Run main-thread executor synchronously inside this test where needed via queue
        BlockingQueue<Runnable> mainQueue = new LinkedBlockingQueue<>();
        BukkitTestHarness.setMainExecutor(mainQueue::add);

        // Open Chest #1
        menuManager.openChest(player, uuid, "Tester", 1);
        runUntil(() -> mainQueue, () -> player.getOpenInventory().getTopInventory().getHolder() instanceof EnderChestHolder, 3000);

        Inventory chestInv = player.getOpenInventory().getTopInventory();
        EnderChestHolder holder = (EnderChestHolder) chestInv.getHolder();
        assertNotNull(holder);

        // Put 7 diamonds in slot 0 of Chest #1
        chestInv.setItem(0, new ItemStack(Material.DIAMOND, 7));

        // Switch to Selector (mainmenu) — must save ONCE and Selector must show updated storage count!
        menuManager.switchToSelector(player, holder, chestInv);
        assertTrue("Player must be marked transitioning during switch", menuManager.isTransitioning(uuid));

        // Simulate Bukkit firing InventoryCloseEvent on chestInv right after switch (must NOT save twice!)
        menuManager.saveChestIfActive(holder, chestInv);

        // Drain main thread tasks until Selector opens
        runUntil(() -> mainQueue, () -> player.getOpenInventory().getTopInventory().getHolder() instanceof SelectorHolder, 5000);

        // Verify save ran ONLY ONCE (no double save!)
        assertEquals(1, saveCallCount.get());
        assertFalse("Transition flag must clear once Selector opens", menuManager.isTransitioning(uuid));

        // Verify Selector read the post-save DB contents (chest 1 icon in slot 9 should reflect "1x ITEM(S)", NOT "EMPTY")
        Inventory selectorInv = player.getOpenInventory().getTopInventory();
        ItemStack chest1Icon = selectorInv.getItem(9);
        assertNotNull(chest1Icon);
        assertNotNull(chest1Icon.getItemMeta());
        String loreJoined = String.join("\n", chest1Icon.getItemMeta().getLore());
        assertTrue("Selector lore should reflect saved item instead of stale EMPTY, got:\n" + loreJoined,
                loreJoined.contains("1x ITEM(S)"));
    }

    @Test
    public void bug1b_closeThenImmediateReopenSeesSavedItemsViaPendingSaves() throws Exception {
        db = new DatabaseManager(plugin) {
            @Override
            public void saveChest(UUID uuid, String name, int chestId, int rows, ItemStack[] items) throws Exception {
                Thread.sleep(60);
                super.saveChest(uuid, name, chestId, rows, items);
            }
        };
        db.init();
        menuManager = new MenuManager(plugin, configManager, db);

        UUID uuid = UUID.randomUUID();
        Player player = BukkitTestHarness.registerOnlinePlayer(uuid, "QuickClosePlayer", Set.of("hucznyenderchest.player"));

        BlockingQueue<Runnable> mainQueue = new LinkedBlockingQueue<>();
        BukkitTestHarness.setMainExecutor(mainQueue::add);

        menuManager.openChest(player, uuid, "QuickClosePlayer", 1);
        runUntil(() -> mainQueue, () -> player.getOpenInventory().getTopInventory().getHolder() instanceof EnderChestHolder, 3000);

        Inventory chestInv = player.getOpenInventory().getTopInventory();
        EnderChestHolder holder = (EnderChestHolder) chestInv.getHolder();
        chestInv.setItem(2, new ItemStack(Material.GOLD_INGOT, 12));

        // Close chest (schedules slow 60ms async save) and immediately reopen 0ms later!
        player.closeInventory();
        menuManager.saveChestIfActive(holder, chestInv);
        menuManager.openChest(player, uuid, "QuickClosePlayer", 1);

        runUntil(() -> mainQueue, () -> player.getOpenInventory().getTopInventory().getHolder() instanceof EnderChestHolder, 5000);
        Inventory reopened = player.getOpenInventory().getTopInventory();
        ItemStack slot2 = reopened.getItem(2);
        assertNotNull(slot2);
        assertEquals(Material.GOLD_INGOT, slot2.getType());
        assertEquals(12, slot2.getAmount());
    }

    @Test
    public void bug2_snapshotClonesItemsBeforeAsyncMutation() throws Exception {
        db = new DatabaseManager(plugin) {
            @Override
            public void saveChest(UUID uuid, String name, int chestId, int rows, ItemStack[] items) throws Exception {
                Thread.sleep(40);
                super.saveChest(uuid, name, chestId, rows, items);
            }
        };
        db.init();
        menuManager = new MenuManager(plugin, configManager, db);

        UUID uuid = UUID.randomUUID();
        EnderChestHolder holder = new EnderChestHolder(
                uuid, "CloneTest", 1, false,
                Set.of(0, 1), Map.of(), Set.of()
        );
        Inventory inv = BukkitTestHarness.createInventoryProxy(holder, 54);
        ItemStack liveItem = new ItemStack(Material.DIAMOND, 10);
        inv.setItem(0, liveItem);

        // Take snapshot and queue async save
        ItemStack[] snapshot = EnderChestHolder.snapshotContents(holder, inv);
        CompletableFuture<Void> saveFuture = menuManager.scheduleChestSave(uuid, "CloneTest", 1, 6, snapshot);

        // Immediately mutate live item on main thread while async save is running!
        liveItem.setAmount(1);
        liveItem.setType(Material.DIRT);

        saveFuture.get(5, TimeUnit.SECONDS);

        ItemStack[] loaded = db.loadChest(uuid, 1, 54);
        assertEquals(Material.DIAMOND, loaded[0].getType());
        assertEquals(10, loaded[0].getAmount());
    }

    @Test
    public void bug3_concurrentOpenChestDeduplicatesInventory() throws Exception {
        CountDownLatch twoReadsStarted = new CountDownLatch(2);

        db = new DatabaseManager(plugin) {
            @Override
            public ItemStack[] loadChest(UUID uuid, int chestId, int defaultSize) throws Exception {
                twoReadsStarted.countDown();
                // Wait until BOTH threads have entered loadChest before returning to main thread
                twoReadsStarted.await(2, TimeUnit.SECONDS);
                return super.loadChest(uuid, chestId, defaultSize);
            }
        };
        db.init();
        menuManager = new MenuManager(plugin, configManager, db);

        UUID ownerUuid = UUID.randomUUID();
        UUID adminUuid = UUID.randomUUID();
        Player owner = BukkitTestHarness.registerOnlinePlayer(ownerUuid, "Owner", Set.of("hucznyenderchest.player"));
        Player admin = BukkitTestHarness.registerOnlinePlayer(adminUuid, "Admin", Set.of("*"));

        BlockingQueue<Runnable> mainQueue = new LinkedBlockingQueue<>();
        BukkitTestHarness.setMainExecutor(mainQueue::add);

        // Both open the exact same chest before it enters activeInventories!
        menuManager.openChest(owner, ownerUuid, "Owner", 1);
        menuManager.openChest(admin, ownerUuid, "Owner", 1);

        runUntil(() -> mainQueue, () ->
                owner.getOpenInventory().getTopInventory().getHolder() instanceof EnderChestHolder
                && admin.getOpenInventory().getTopInventory().getHolder() instanceof EnderChestHolder, 5000);

        Inventory ownerInv = owner.getOpenInventory().getTopInventory();
        Inventory adminInv = admin.getOpenInventory().getTopInventory();

        assertSame("Concurrent opens must share the exact same Inventory instance!", ownerInv, adminInv);
        assertSame(ownerInv, menuManager.getActiveInventories().get(ownerUuid + ":1"));
    }

    @Test
    public void bug1c_and_bug6_switchChestBackAndForthAndQuitCleansState() throws Exception {
        AtomicInteger saveCalls = new AtomicInteger(0);

        db = new DatabaseManager(plugin) {
            @Override
            public void saveChest(UUID uuid, String name, int chestId, int rows, ItemStack[] items) throws Exception {
                saveCalls.incrementAndGet();
                Thread.sleep(45);
                super.saveChest(uuid, name, chestId, rows, items);
            }
        };
        db.init();
        menuManager = new MenuManager(plugin, configManager, db);
        EnderChestListener listener = new EnderChestListener(plugin, configManager, menuManager);

        UUID uuid = UUID.randomUUID();
        Player player = BukkitTestHarness.registerOnlinePlayer(uuid, "Switcher", Set.of("*"));

        BlockingQueue<Runnable> mainQueue = new LinkedBlockingQueue<>();
        BukkitTestHarness.setMainExecutor(mainQueue::add);

        // Open Chest #1
        menuManager.openChest(player, uuid, "Switcher", 1);
        runUntil(() -> mainQueue, () -> player.getOpenInventory().getTopInventory().getHolder() instanceof EnderChestHolder h && h.getChestId() == 1, 3000);

        Inventory chest1 = player.getOpenInventory().getTopInventory();
        EnderChestHolder holder1 = (EnderChestHolder) chest1.getHolder();
        chest1.setItem(0, new ItemStack(Material.NETHERITE_INGOT, 3));

        // Switch 1 -> 2, and simulate InventoryCloseEvent firing on chest1
        menuManager.switchChest(player, holder1, chest1, 2);
        listener.onInventoryClose(new InventoryCloseEvent(player.getOpenInventory()));
        runUntil(() -> mainQueue, () -> player.getOpenInventory().getTopInventory().getHolder() instanceof EnderChestHolder h && h.getChestId() == 2, 5000);

        Inventory chest2 = player.getOpenInventory().getTopInventory();
        EnderChestHolder holder2 = (EnderChestHolder) chest2.getHolder();
        chest2.setItem(1, new ItemStack(Material.GOLDEN_APPLE, 5));

        // Immediately switch 2 -> 1 while chest1 save may still have been queued earlier -> must read fresh NETHERITE_INGOT
        menuManager.switchChest(player, holder2, chest2, 1);
        listener.onInventoryClose(new InventoryCloseEvent(player.getOpenInventory()));
        runUntil(() -> mainQueue, () -> player.getOpenInventory().getTopInventory().getHolder() instanceof EnderChestHolder h && h.getChestId() == 1, 5000);

        Inventory reopened1 = player.getOpenInventory().getTopInventory();
        assertNotNull(reopened1.getItem(0));
        assertEquals(Material.NETHERITE_INGOT, reopened1.getItem(0).getType());
        assertEquals(3, reopened1.getItem(0).getAmount());

        // Exactly 2 saves (1 for leaving chest 1, 1 for leaving chest 2 — no double saves!)
        assertEquals(2, saveCalls.get());

        // Quit clears transitioning state cleanly
        menuManager.setTransitioning(uuid);
        listener.onPlayerQuit(new PlayerQuitEvent(player, (String) null));
        assertFalse(menuManager.isTransitioning(uuid));
    }

    private void runUntil(Callable<BlockingQueue<Runnable>> queueSupplier, Callable<Boolean> doneCondition, long timeoutMs) throws Exception {
        BlockingQueue<Runnable> queue = queueSupplier.call();
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            Runnable task = queue.poll(20, TimeUnit.MILLISECONDS);
            while (task != null) {
                task.run();
                task = queue.poll();
            }
            if (doneCondition.call()) {
                return;
            }
        }
        fail("Timed out waiting for condition after " + timeoutMs + "ms");
    }
}
