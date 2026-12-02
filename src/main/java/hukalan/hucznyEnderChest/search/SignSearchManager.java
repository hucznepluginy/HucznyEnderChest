package hukalan.hucznyEnderChest.search;

import hukalan.hucznyEnderChest.config.ConfigManager;
import hukalan.hucznyEnderChest.gui.EnderChestHolder;
import hukalan.hucznyEnderChest.gui.MenuManager;
import hukalan.hucznyEnderChest.util.ChatUtil;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.Sign;
import org.bukkit.block.data.BlockData;
import org.bukkit.block.sign.Side;
import org.bukkit.block.sign.SignSide;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPhysicsEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;

/**
 * Opens a temporary client/server sign editor without ProtocolLib or NMS.
 * Uses a nearby air block within MC's 8-block reach limit and restores it
 * immediately once the player submits, closes, quits, or on plugin shutdown.
 */
public class SignSearchManager implements Listener {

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

    private final Map<UUID, SignSession> activeSessions = new HashMap<>();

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

        block.setType(Material.OAK_SIGN, false);
        if (!(block.getState() instanceof Sign sign)) {
            block.setBlockData(originalData, false);
            return;
        }

        SignSide front = sign.getSide(Side.FRONT);
        for (int i = 0; i < 4; i++) {
            String raw = i < promptLines.size() ? promptLines.get(i) : "";
            front.setLine(i, ChatUtil.color(raw));
        }
        sign.setWaxed(false);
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

        // Safety timeout: clean up the temporary block after 60s if no packet arrives
        session.timeoutTask = Bukkit.getScheduler().runTaskLater(plugin, () -> cleanupSession(player.getUniqueId()), 1200L);

        // Open 2 ticks later so the client receives block + sign text before the Sign Editor packet
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            SignSession current = activeSessions.get(player.getUniqueId());
            if (current != session || !player.isOnline()) {
                return;
            }
            if (!player.getWorld().equals(signLoc.getWorld()) || player.getLocation().distanceSquared(signLoc) > 64.0) {
                cleanupSession(player.getUniqueId());
                return;
            }
            if (signLoc.getBlock().getState() instanceof Sign freshSign) {
                player.openSign(freshSign, Side.FRONT);
            } else {
                cleanupSession(player.getUniqueId());
            }
        }, 2L);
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
        try {
            Block block = session.signLoc.getBlock();
            if (block.getType() == Material.OAK_SIGN) {
                block.setBlockData(session.originalData, false);
            }
        } catch (Exception ignored) {}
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
        BukkitTask timeoutTask;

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
