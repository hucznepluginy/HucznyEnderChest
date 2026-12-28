package hukalan.hucznyEnderChest.search;

import hukalan.hucznyEnderChest.config.ConfigManager;
import hukalan.hucznyEnderChest.gui.EnderChestHolder;
import hukalan.hucznyEnderChest.gui.MenuManager;
import hukalan.hucznyEnderChest.util.ChatUtil;
import hukalan.hucznyEnderChest.util.SchedulerHandle;
import hukalan.hucznyEnderChest.util.SchedulerUtil;
import hukalan.hucznyEnderChest.util.SignCompat;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Sign;
import org.bukkit.block.data.BlockData;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPhysicsEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Opens a temporary client/server sign editor without ProtocolLib or NMS.
 * Uses a nearby air block within MC's 8-block reach limit and restores it
 * immediately once the player submits, closes, quits, or on plugin shutdown.
 *
 * <p>Every placed sign is also recorded in {@code pending-signs.yml}. A shutdown never runs the
 * scheduled region task on Folia (the region is already halted), and a crash does not run
 * {@code onDisable} at all - in both cases the leftover block is restored on the next startup.</p>
 */
public class SignSearchManager implements Listener {

    private static final String PENDING_FILE_NAME = "pending-signs.yml";

    private static final int[][] SEARCH_OFFSETS = {
            {0, 3, 0}, {0, -3, 0}, {0, 2, 0}, {0, -2, 0},
            {2, 2, 0}, {-2, 2, 0}, {0, 2, 2}, {0, 2, -2},
            {1, 1, 0}, {-1, 1, 0}, {0, 1, 1}, {0, 1, -1},
            {0, 1, 0}, {0, 0, 0}
    };

    private final Plugin plugin;
    private final ConfigManager configManager;
    private final MenuManager menuManager;
    private final SearchService searchService;

    // Accessed from the sign editor events (player regions) and the shutdown path (global)
    private final Map<UUID, SignSession> activeSessions = new ConcurrentHashMap<>();
    // Temporary blocks that are still a sign and have to be restored (mirrored in pending-signs.yml)
    private final Map<String, PendingSignBlock> pendingBlocks = new ConcurrentHashMap<>();
    private final Object pendingIoLock = new Object();

    public SignSearchManager(Plugin plugin, ConfigManager configManager, MenuManager menuManager, SearchService searchService) {
        this.plugin = plugin;
        this.configManager = configManager;
        this.menuManager = menuManager;
        this.searchService = searchService;
    }

    public void openSearchSign(Player player, EnderChestHolder sourceHolder, Inventory sourceInv) {
        // Save chest before closing it to avoid losing unsaved edits or triggering a duplicate save
        menuManager.saveChestBeforeGuiSwitch(player, sourceHolder, sourceInv);
        menuManager.clearTransitioning(player.getUniqueId());
        player.closeInventory();

        cleanupSession(player.getUniqueId());

        Location signLoc = findAvailableAirLocation(player.getLocation());
        if (signLoc == null) {
            plugin.getLogger().warning("Could not find an air block near " + player.getName() + " to open search sign.");
            return;
        }

        Block block = signLoc.getBlock();
        BlockData originalData = block.getBlockData();
        List<String> promptLines = configManager.getMsgSearchPlayerSign();

        // Record the block before touching it, so even a crash between here and the restore
        // cannot leave an orphan sign behind.
        rememberPendingBlock(signLoc, originalData);

        block.setType(Material.OAK_SIGN, false);
        if (!(block.getState() instanceof Sign)) {
            block.setBlockData(originalData, false);
            forgetPendingBlock(signLoc);
            return;
        }
        Sign sign = (Sign) block.getState();

        List<String> coloredPrompt = new ArrayList<>(4);
        for (int i = 0; i < 4; i++) {
            String raw = i < promptLines.size() ? promptLines.get(i) : "";
            coloredPrompt.add(ChatUtil.color(raw));
        }
        SignCompat.writeLines(sign, coloredPrompt);
        SignCompat.setUnwaxed(sign);
        sign.update(true, false);

        SignSession session = new SignSession(
                player.getUniqueId(),
                signLoc,
                originalData,
                sourceHolder.getOwnerUuid(),
                sourceHolder.getOwnerName(),
                sourceHolder.isUnlockMode(),
                sourceHolder.getCachedPermissions(),
                promptLines
        );
        activeSessions.put(player.getUniqueId(), session);

        // Safety timeout: clean up the temporary block after 60s if no packet arrives.
        // Entity task: the cleanup touches a block next to the player, so it belongs to their region.
        session.timeoutTask = SchedulerUtil.runForEntityLater(plugin, player,
                () -> cleanupSession(player.getUniqueId()), null, 1200L);

        // Open 2 ticks later so the client receives block + sign text before the Sign Editor packet
        SchedulerUtil.runForEntityLater(plugin, player, () -> {
            SignSession current = activeSessions.get(player.getUniqueId());
            if (current != session || !player.isOnline()) {
                return;
            }
            if (!player.getWorld().equals(signLoc.getWorld()) || player.getLocation().distanceSquared(signLoc) > 64.0) {
                cleanupSession(player.getUniqueId());
                return;
            }
            if (signLoc.getBlock().getState() instanceof Sign) {
                SignCompat.openSignEditor(player, (Sign) signLoc.getBlock().getState());
            } else {
                cleanupSession(player.getUniqueId());
            }
        }, null, 2L);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onSignChange(SignChangeEvent e) {
        UUID playerUuid = e.getPlayer().getUniqueId();
        SignSession session = activeSessions.get(playerUuid);
        if (session == null) return;
        if (!sameBlockLocation(e.getBlock().getLocation(), session.signLoc)) return;

        e.setCancelled(true);
        String[] typedLines = e.getLines();
        cleanupSession(playerUuid);

        String phrase = extractSearchPhrase(typedLines, session.promptLines);
        if (phrase.isEmpty()) {
            return;
        }

        searchService.executePlayerSearch(
                e.getPlayer(),
                session.targetUuid,
                session.targetName,
                session.unlockMode,
                session.cachedPermissions,
                phrase
        );
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBlockBreak(BlockBreakEvent e) {
        if (isSessionSignBlock(e.getBlock().getLocation())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onBlockPhysics(BlockPhysicsEvent e) {
        if (!activeSessions.isEmpty() && isSessionSignBlock(e.getBlock().getLocation())) {
            e.setCancelled(true);
        }
    }

    private boolean isSessionSignBlock(Location loc) {
        for (SignSession session : activeSessions.values()) {
            if (sameBlockLocation(loc, session.signLoc)) {
                return true;
            }
        }
        return false;
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent e) {
        cleanupSession(e.getPlayer().getUniqueId());
    }

    /**
     * A world created by another plugin (Multiverse, ...) is loaded after this plugin, so leftover
     * signs of that world are restored the moment it appears.
     */
    @EventHandler
    public void onWorldLoad(WorldLoadEvent e) {
        if (pendingBlocks.isEmpty()) return;
        if (restorePendingSignsOf(e.getWorld()) > 0) {
            persistPendingBlocks();
        }
    }

    public void cleanupAll() {
        for (UUID uuid : new ArrayList<>(activeSessions.keySet())) {
            cleanupSession(uuid);
        }
    }

    private void cleanupSession(UUID playerUuid) {
        SignSession session = activeSessions.remove(playerUuid);
        if (session == null) return;

        if (session.timeoutTask != null) {
            try { session.timeoutTask.cancel(); } catch (Exception ignored) {}
        }
        restoreSignBlock(session.signLoc, session.originalData);
    }

    /**
     * Restores the temporary sign block on the region that owns it.
     *
     * <p>During shutdown the region scheduler refuses new tasks (the plugin is already disabled),
     * so the restore falls back to the calling thread - at that point the server is stopping and
     * the block data write is the last chance to keep the world clean. On Folia even that write can
     * be rejected (the region is already halted); the block then stays registered in
     * {@code pending-signs.yml} and is cleaned up on the next startup.</p>
     */
    private void restoreSignBlock(Location signLoc, BlockData originalData) {
        Runnable restore = () -> {
            boolean restored = false;
            try {
                Block block = signLoc.getBlock();
                if (block.getType() == Material.OAK_SIGN) {
                    block.setBlockData(originalData, false);
                }
                // Either restored now, or the temporary sign is already gone (broken or replaced)
                restored = true;
            } catch (Exception ignored) {
                // Wrong thread or world already unloaded - keep the entry for the next startup
            }
            if (restored) {
                forgetPendingBlock(signLoc);
            }
        };
        if (SchedulerUtil.isLocationThread(signLoc)) {
            restore.run();
        } else if (!SchedulerUtil.runAtLocation(plugin, signLoc, restore)) {
            restore.run();
        }
    }

    /**
     * Restores temporary sign blocks that survived the previous session, because the shutdown path
     * could not write to their region or the server died without running {@code onDisable} at all.
     *
     * <p>Called once from {@code onEnable}. Worlds managed by another plugin may still be missing at
     * that point - such entries stay in {@code pending-signs.yml} and are restored as soon as
     * {@link WorldLoadEvent} fires for their world.</p>
     */
    public void restorePendingSigns() {
        if (loadPendingSigns() == 0) return;

        int pending = 0;
        for (World world : Bukkit.getWorlds()) {
            pending += restorePendingSignsOf(world);
        }

        if (pending > 0) {
            plugin.getLogger().info("Restoring " + pending
                    + " temporary search sign block(s) left behind by the previous session.");
        }

        // Entries restored inline are already gone; the rest stays on disk until their region runs
        persistPendingBlocks();
    }

    /** @return how many entries were read from {@code pending-signs.yml} */
    private int loadPendingSigns() {
        File file = pendingFile();
        if (!file.isFile()) return 0;

        YamlConfiguration yaml = YamlConfiguration.loadConfiguration(file);
        int loaded = 0;
        for (Map<?, ?> map : yaml.getMapList("signs")) {
            PendingSignBlock entry = PendingSignBlock.fromMap(map);
            if (entry == null) continue;
            pendingBlocks.putIfAbsent(entry.key(), entry);
            loaded++;
        }
        return loaded;
    }

    /** Schedules the restore of every pending block that lives in {@code world}. */
    private int restorePendingSignsOf(World world) {
        int pending = 0;
        for (PendingSignBlock entry : new ArrayList<>(pendingBlocks.values())) {
            if (!entry.world().equals(world.getName())) continue;

            BlockData original;
            try {
                original = Bukkit.createBlockData(entry.data());
            } catch (IllegalArgumentException e) {
                // Unreadable block data (hand edited file) - such an entry can never be restored
                pendingBlocks.remove(entry.key());
                continue;
            }

            restoreSignBlock(new Location(world, entry.x(), entry.y(), entry.z()), original);
            pending++;
        }
        return pending;
    }

    /** Registers a temporary block and makes the registration crash-safe. */
    private void rememberPendingBlock(Location signLoc, BlockData originalData) {
        World world = signLoc.getWorld();
        if (world == null) return;

        PendingSignBlock entry = new PendingSignBlock(world.getName(),
                signLoc.getBlockX(), signLoc.getBlockY(), signLoc.getBlockZ(),
                originalData.getAsString(true));
        pendingBlocks.put(entry.key(), entry);
        persistPendingBlocks();
    }

    /** Drops a block from the pending list once it no longer holds a temporary sign. */
    private void forgetPendingBlock(Location signLoc) {
        World world = signLoc.getWorld();
        if (world == null) return;

        String key = PendingSignBlock.key(world.getName(),
                signLoc.getBlockX(), signLoc.getBlockY(), signLoc.getBlockZ());
        if (pendingBlocks.remove(key) != null) {
            persistPendingBlocks();
        }
    }

    private File pendingFile() {
        File dataFolder = plugin.getDataFolder();
        if (!dataFolder.exists() && !dataFolder.mkdirs()) {
            plugin.getLogger().warning("Could not create the plugin data folder for " + PENDING_FILE_NAME);
        }
        return new File(dataFolder, PENDING_FILE_NAME);
    }

    /**
     * Writes the pending entries to disk (or removes the file when there are none). The list holds
     * at most a couple of entries, so the write is cheap even when it happens on a region thread.
     */
    private void persistPendingBlocks() {
        synchronized (pendingIoLock) {
            File file = pendingFile();

            if (pendingBlocks.isEmpty()) {
                if (file.isFile() && !file.delete()) {
                    plugin.getLogger().warning("Could not delete " + PENDING_FILE_NAME + " after restoring every sign.");
                }
                return;
            }

            YamlConfiguration yaml = new YamlConfiguration();
            List<Map<String, Object>> entries = new ArrayList<>(pendingBlocks.size());
            for (PendingSignBlock entry : pendingBlocks.values()) {
                entries.add(entry.toMap());
            }
            yaml.set("signs", entries);

            try {
                yaml.save(file);
            } catch (Exception e) {
                plugin.getLogger().warning("Could not save " + PENDING_FILE_NAME + ": " + e.getMessage());
            }
        }
    }

    private static String extractSearchPhrase(String[] typedLines, List<String> promptLines) {
        if (typedLines == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < typedLines.length; i++) {
            String typed = typedLines[i] == null ? "" : ChatColor.stripColor(typedLines[i]);
            if (typed == null) typed = "";
            typed = typed.trim();
            if (typed.isEmpty()) continue;

            // Ignore unchanged prompt lines (lines 1-3 like "^^^^^^^^", "Enter phrase", "To search")
            if (i > 0 && i < promptLines.size()) {
                String prompt = ChatColor.stripColor(ChatUtil.color(promptLines.get(i)));
                if (prompt != null && typed.equalsIgnoreCase(prompt.trim())) {
                    continue;
                }
            }
            if (sb.length() > 0) sb.append(' ');
            sb.append(typed);
        }
        return sb.toString().trim();
    }

    private static Location findAvailableAirLocation(Location playerLoc) {
        World world = playerLoc.getWorld();
        if (world == null) return null;

        int baseX = playerLoc.getBlockX();
        int baseY = playerLoc.getBlockY();
        int baseZ = playerLoc.getBlockZ();
        int minY = world.getMinHeight();
        int maxY = world.getMaxHeight() - 1;

        for (int[] off : SEARCH_OFFSETS) {
            int y = baseY + off[1];
            if (y < minY || y > maxY) continue;
            Block candidate = world.getBlockAt(baseX + off[0], y, baseZ + off[2]);
            if (candidate.getType().isAir()) {
                return candidate.getLocation();
            }
        }
        return null;
    }

    private static boolean sameBlockLocation(Location a, Location b) {
        if (a == null || b == null || a.getWorld() == null || b.getWorld() == null) return false;
        return a.getWorld().equals(b.getWorld())
                && a.getBlockX() == b.getBlockX()
                && a.getBlockY() == b.getBlockY()
                && a.getBlockZ() == b.getBlockZ();
    }

    private static class SignSession {
        final UUID playerUuid;
        final Location signLoc;
        final BlockData originalData;
        final UUID targetUuid;
        final String targetName;
        final boolean unlockMode;
        final Map<String, Boolean> cachedPermissions;
        final List<String> promptLines;
        SchedulerHandle timeoutTask;

        SignSession(UUID playerUuid, Location signLoc, BlockData originalData,
                    UUID targetUuid, String targetName, boolean unlockMode,
                    Map<String, Boolean> cachedPermissions, List<String> promptLines) {
            this.playerUuid = playerUuid;
            this.signLoc = signLoc;
            this.originalData = originalData;
            this.targetUuid = targetUuid;
            this.targetName = targetName;
            this.unlockMode = unlockMode;
            this.cachedPermissions = cachedPermissions;
            this.promptLines = promptLines;
        }
    }
}
