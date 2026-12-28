package hukalan.hucznyEnderChest.gui;

import hukalan.hucznyEnderChest.config.ConfigManager;
import hukalan.hucznyEnderChest.config.EnderChestConfig;
import hukalan.hucznyEnderChest.config.SelectorPageConfig;
import hukalan.hucznyEnderChest.database.DatabaseManager;
import hukalan.hucznyEnderChest.util.ChatUtil;
import hukalan.hucznyEnderChest.util.CooldownMap;
import hukalan.hucznyEnderChest.util.SchedulerUtil;
import hukalan.hucznyEnderChest.util.SoundUtil;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.entity.Entity;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;
import org.bukkit.plugin.Plugin;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

public class MenuManager {

    public static final String PERM_SEE_EXEMPT = "hucznyenderchest.others.exempt";
    public static final String PERM_MODIFY_EXEMPT = "hucznyenderchest.others.modify.exempt";

    private final Plugin plugin;
    private final ConfigManager configManager;
    private final DatabaseManager databaseManager;

    private final Map<String, Inventory> activeInventories = new ConcurrentHashMap<>();
    private final Map<String, CompletableFuture<Void>> pendingSaves = new ConcurrentHashMap<>();

    private final Set<UUID> pageSwitchingPlayers = ConcurrentHashMap.newKeySet();
    private final Set<UUID> transitioningPlayers = ConcurrentHashMap.newKeySet();
    private final Set<UUID> openMenuPlayers = ConcurrentHashMap.newKeySet();
    private final CooldownMap<UUID> openCooldowns = new CooldownMap<>();

    /** Offline permission snapshots are reused for a minute instead of hitting LuckPerms on every open. */
    private static final long PERMISSION_CACHE_TTL_MS = 60_000L;
    private static final int PERMISSION_CACHE_MAX_ENTRIES = 512;
    private final Map<UUID, CachedPermissions> permissionCache = new ConcurrentHashMap<>();

    /** Decorations never change, so one prototype per material is enough (cloned on use). */
    private static final Map<Material, ItemStack> DECORATION_CACHE = new ConcurrentHashMap<>();

    public MenuManager(Plugin plugin, ConfigManager configManager, DatabaseManager databaseManager) {
        this.plugin = plugin;
        this.configManager = configManager;
        this.databaseManager = databaseManager;
    }

    public boolean isPageSwitching(UUID playerUuid) {
        return pageSwitchingPlayers.contains(playerUuid);
    }

    public boolean isTransitioning(UUID playerUuid) {
        return transitioningPlayers.contains(playerUuid);
    }

    public void setTransitioning(UUID playerUuid) {
        transitioningPlayers.add(playerUuid);
    }

    public void clearTransitioning(UUID playerUuid) {
        transitioningPlayers.remove(playerUuid);
    }

    public void clearPlayerState(UUID playerUuid) {
        transitioningPlayers.remove(playerUuid);
        pageSwitchingPlayers.remove(playerUuid);
        openMenuPlayers.remove(playerUuid);
        openCooldowns.clear(playerUuid);
    }

    public void setMenuOpen(UUID playerUuid) {
        openMenuPlayers.add(playerUuid);
    }

    public void setMenuClosed(UUID playerUuid) {
        openMenuPlayers.remove(playerUuid);
    }

    public boolean hasOpenMenu(UUID playerUuid) {
        return openMenuPlayers.contains(playerUuid);
    }

    /**
     * Checks whether the player can open an enderchest menu right now under protect.open-cooldown.
     * Should only be called for direct entry points (/ec command or clicking an ENDER_CHEST block),
     * never for internal GUI page switches or mainmenu navigation.
     */
    public boolean checkAndSetOpenCooldown(Player player) {
        long cooldownMs = configManager.getOpenCooldownMs();
        if (cooldownMs <= 0L) {
            return true;
        }
        if (openCooldowns.tryAcquire(player.getUniqueId(), cooldownMs)) {
            return true;
        }
        ChatUtil.sendMessage(player, configManager.getMsgProtectCooldown());
        return false;
    }

    /**
     * Removes all active inventories belonging to ownerUuid WITHOUT saving them and closes
     * open GUIs (both chest inventories and selectors viewing this owner).
     *
     * <p>Every viewer is closed on its own region thread, so this is safe to call from any region
     * on Folia.</p>
     */
    public void clearLiveInventoriesForPlayer(UUID ownerUuid) {
        String prefix = ownerUuid.toString() + ":";
        List<Inventory> toClose = new ArrayList<>();
        Iterator<Map.Entry<String, Inventory>> it = activeInventories.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Inventory> entry = it.next();
            if (entry.getKey().startsWith(prefix)) {
                toClose.add(entry.getValue());
                it.remove();
            }
        }
        for (Inventory inv : toClose) {
            for (HumanEntity viewer : new ArrayList<>(inv.getViewers())) {
                closeViewer(viewer);
            }
        }
        for (UUID viewerId : new ArrayList<>(openMenuPlayers)) {
            Player p = Bukkit.getPlayer(viewerId);
            if (p == null) {
                continue;
            }
            runOnViewerThread(p, () -> {
                InventoryHolder topHolder = p.getOpenInventory().getTopInventory().getHolder();
                if (topHolder instanceof SelectorHolder
                        && ((SelectorHolder) topHolder).getTargetUuid().equals(ownerUuid)) {
                    p.closeInventory();
                } else if (topHolder instanceof EnderChestHolder
                        && ((EnderChestHolder) topHolder).getOwnerUuid().equals(ownerUuid)) {
                    p.closeInventory();
                }
            });
        }
    }

    /**
     * Removes all active inventories WITHOUT saving them and closes all open plugin GUIs.
     * Safe to call from any region (each viewer is closed on its own thread).
     */
    public void clearAllLiveInventories() {
        List<Inventory> toClose = new ArrayList<>(activeInventories.values());
        activeInventories.clear();
        for (Inventory inv : toClose) {
            for (HumanEntity viewer : new ArrayList<>(inv.getViewers())) {
                closeViewer(viewer);
            }
        }
        for (UUID viewerId : new ArrayList<>(openMenuPlayers)) {
            Player p = Bukkit.getPlayer(viewerId);
            if (p == null) {
                continue;
            }
            runOnViewerThread(p, () -> {
                InventoryHolder topHolder = p.getOpenInventory().getTopInventory().getHolder();
                if (topHolder instanceof SelectorHolder || topHolder instanceof EnderChestHolder) {
                    p.closeInventory();
                }
            });
        }
    }

    /**
     * Saves every open enderchest and closes all plugin GUIs.
     *
     * <p>Called before a configuration reload: chest sizes, item slots and action slots may
     * change, which would otherwise leave players looking at stale menus (and could silently
     * drop items that sit in slots which are no longer storage slots).</p>
     *
     * <p>On Folia the snapshot of an inventory is taken on the thread that owns the viewing
     * player, and a {@code alreadySaved} guard makes sure the chest is written exactly once even
     * when several viewers live in different regions.</p>
     */
    public void flushAndCloseAll() {
        final Set<String> alreadySaved = ConcurrentHashMap.newKeySet();
        for (Map.Entry<String, Inventory> entry : new ArrayList<>(activeInventories.entrySet())) {
            String key = entry.getKey();
            Inventory inv = entry.getValue();
            activeInventories.remove(key, inv);
            if (!(inv.getHolder() instanceof EnderChestHolder)) {
                continue;
            }
            EnderChestHolder holder = (EnderChestHolder) inv.getHolder();

            List<HumanEntity> viewers = new ArrayList<>(inv.getViewers());
            if (viewers.isEmpty()) {
                // Nobody is looking at it, so no region owns the inventory and reading it is safe
                snapshotAndSave(holder, inv, key, alreadySaved);
                continue;
            }
            for (HumanEntity viewer : viewers) {
                runOnViewerThread(viewer, () -> {
                    snapshotAndSave(holder, inv, key, alreadySaved);
                    closeViewer(viewer);
                });
            }
        }

        for (UUID viewerId : new ArrayList<>(openMenuPlayers)) {
            Player player = Bukkit.getPlayer(viewerId);
            if (player == null) {
                continue;
            }
            runOnViewerThread(player, () -> {
                InventoryHolder topHolder = player.getOpenInventory().getTopInventory().getHolder();
                if (topHolder instanceof EnderChestHolder || topHolder instanceof SelectorHolder) {
                    try {
                        player.closeInventory();
                    } catch (Exception ignored) {
                        // ignore
                    }
                }
            });
        }
        openMenuPlayers.clear();
        pageSwitchingPlayers.clear();
        transitioningPlayers.clear();
        openCooldowns.clearAll();
        permissionCache.clear();
    }

    /**
     * Runs {@code task} where {@code viewer} may be used safely: inline when the caller already
     * owns that player's thread (always true on Paper/Spigot), otherwise on the viewer's region.
     */
    private void runOnViewerThread(HumanEntity viewer, Runnable task) {
        if (!(viewer instanceof Entity)) {
            task.run();
            return;
        }
        Entity entity = (Entity) viewer;
        if (SchedulerUtil.isEntityThread(entity)) {
            task.run();
            return;
        }
        SchedulerUtil.runForEntity(plugin, entity, task, null);
    }

    /** Closes a viewer, never throwing when the player is disconnecting mid-close. */
    private void closeViewer(HumanEntity viewer) {
        runOnViewerThread(viewer, () -> {
            try {
                viewer.closeInventory();
            } catch (Exception ignored) {
                // A player disconnecting mid-close must not abort the caller
            }
        });
    }

    /**
     * Snapshots and queues the save of one open chest exactly once per flush.
     * The snapshot must happen on a thread that owns the inventory, hence the caller decides
     * where this runs.
     */
    private void snapshotAndSave(EnderChestHolder holder, Inventory inv, String key, Set<String> alreadySaved) {
        if (!alreadySaved.add(key)) {
            return;
        }
        ItemStack[] snapshot = EnderChestHolder.snapshotContents(holder, inv);
        scheduleChestSave(holder.getOwnerUuid(), holder.getOwnerName(), holder.getChestId(),
                inv.getSize() / 9, snapshot);
    }

    /**
     * Saves every open enderchest synchronously and closes the viewers.
     *
     * <p>Used on plugin shutdown where the scheduler is no longer available.</p>
     *
     * @return number of enderchests written to the database
     */
    public int saveAllSync() {
        List<Inventory> toClose = new ArrayList<>(activeInventories.values());
        activeInventories.clear();

        int saved = 0;
        for (Inventory inv : toClose) {
            if (!(inv.getHolder() instanceof EnderChestHolder)) {
                continue;
            }
            EnderChestHolder holder = (EnderChestHolder) inv.getHolder();
            ItemStack[] snapshot;
            try {
                snapshot = EnderChestHolder.snapshotContents(holder, inv);
            } catch (Exception e) {
                plugin.getLogger().severe("Could not read enderchest contents on shutdown for "
                        + holder.getOwnerName() + " (chest " + holder.getChestId() + "): " + e.getMessage());
                continue;
            }
            if (databaseManager.isFunctional()) {
                try {
                    databaseManager.saveChest(holder.getOwnerUuid(), holder.getOwnerName(), holder.getChestId(),
                            inv.getSize() / 9, snapshot);
                    saved++;
                } catch (Exception e) {
                    plugin.getLogger().severe("Error saving enderchest on shutdown for "
                            + holder.getOwnerName() + " (chest " + holder.getChestId() + "): " + e.getMessage());
                }
            }
            for (HumanEntity viewer : new ArrayList<>(inv.getViewers())) {
                try {
                    viewer.closeInventory();
                } catch (Exception ignored) {
                    // ignore
                }
            }
        }

        openMenuPlayers.clear();
        pageSwitchingPlayers.clear();
        transitioningPlayers.clear();
        openCooldowns.clearAll();
        permissionCache.clear();
        return saved;
    }

    // --- Open Selector ---

    public void openSelector(Player viewer, UUID targetUuid, String targetName, int pageIndex) {
        openSelector(viewer, targetUuid, targetName, pageIndex, false, null, false);
    }

    public void openSelector(Player viewer, UUID targetUuid, String targetName, int pageIndex, boolean unlockMode) {
        openSelector(viewer, targetUuid, targetName, pageIndex, unlockMode, null, false);
    }

    public void openSelector(Player viewer, UUID targetUuid, String targetName, int pageIndex, boolean unlockMode,
                             Map<String, Boolean> preloadedPermissions, boolean fromGuiSwitch) {
        if (configManager.isDisableCreative() && viewer.getGameMode() == GameMode.CREATIVE) {
            clearTransitioning(viewer.getUniqueId());
            ChatUtil.sendMessage(viewer, configManager.getMsgProtectDisableCreative());
            return;
        }
        if (!databaseManager.isFunctional()) {
            clearTransitioning(viewer.getUniqueId());
            ChatUtil.sendMessage(viewer, configManager.getMsgDatabaseNotLoaded());
            return;
        }

        if (!configManager.isSelectorEnabled()) {
            openDirectFirstChest(viewer, targetUuid, targetName, unlockMode, preloadedPermissions, fromGuiSwitch);
            return;
        }

        List<SelectorPageConfig> pages = configManager.getSelectorPages();
        if (pages.isEmpty()) {
            clearTransitioning(viewer.getUniqueId());
            plugin.getLogger().warning("No selector pages defined in config.yml!");
            return;
        }

        int clampedPage = Math.max(0, Math.min(pageIndex, pages.size() - 1));
        SelectorPageConfig pageConfig = pages.get(clampedPage);

        if (fromGuiSwitch) {
            transitioningPlayers.add(viewer.getUniqueId());
        }

        CompletableFuture<Void> pendingForPlayer = getPendingSavesForPlayer(targetUuid);
        awaitAndRunAsync(pendingForPlayer, () -> {
            Map<Integer, ItemStack[]> loadedChests;
            Map<String, Boolean> resolvedPerms;
            try {
                loadedChests = databaseManager.loadAllChests(targetUuid);
                resolvedPerms = (preloadedPermissions != null && !preloadedPermissions.isEmpty())
                        ? preloadedPermissions
                        : resolveAllTargetPermissions(targetUuid);
            } catch (Exception e) {
                SchedulerUtil.runForEntity(plugin, viewer, () -> {
                    clearTransitioning(viewer.getUniqueId());
                    ChatUtil.sendMessage(viewer, configManager.getMsgDatabaseNotLoaded());
                }, null);
                return;
            }

            SchedulerUtil.runForEntity(plugin, viewer, () -> {
                try {
                    if (!viewer.isOnline()) return;

                    if (fromGuiSwitch) {
                        InventoryHolder currentTopHolder = viewer.getOpenInventory().getTopInventory().getHolder();
                        if (!(currentTopHolder instanceof EnderChestHolder || currentTopHolder instanceof SelectorHolder)) {
                            return;
                        }
                    }

                    SelectorHolder holder = new SelectorHolder(
                            targetUuid, targetName, clampedPage,
                            !viewer.getUniqueId().equals(targetUuid),
                            unlockMode,
                            resolvedPerms
                    );
                    String rawTitle = pageConfig.getTitle().replace("{PLAYER}", targetName).replace("%player%", targetName);
                    Inventory inv = Bukkit.createInventory(holder, pageConfig.getInventorySize(), ChatUtil.color(rawTitle));
                    holder.setInventory(inv);

                    for (Map.Entry<Integer, Material> entry : pageConfig.getDecorationSlots().entrySet()) {
                        inv.setItem(entry.getKey(), createDecorationItem(entry.getValue()));
                    }

                    for (Map.Entry<Integer, String> entry : pageConfig.getActionSlots().entrySet()) {
                        int slot = entry.getKey();
                        String actType = entry.getValue();

                        if ("PREVIOUS".equalsIgnoreCase(actType)) {
                            if (clampedPage == 0) {
                                inv.setItem(slot, configManager.getSelectorBackFirst().createItemStack(null));
                            } else {
                                Map<String, String> p = Collections.singletonMap("%previous%", String.valueOf(clampedPage));
                                inv.setItem(slot, configManager.getSelectorBackDefault().createItemStack(p));
                            }
                        } else if ("NEXT".equalsIgnoreCase(actType)) {
                            if (clampedPage >= pages.size() - 1) {
                                inv.setItem(slot, configManager.getSelectorNextLast().createItemStack(null));
                            } else {
                                Map<String, String> p = Collections.singletonMap("%next%", String.valueOf(clampedPage + 2));
                                inv.setItem(slot, configManager.getSelectorNextDefault().createItemStack(p));
                            }
                        }
                    }

                    for (Map.Entry<Integer, Integer> entry : pageConfig.getEnderchestSlots().entrySet()) {
                        int slot = entry.getKey();
                        int chestId = entry.getValue();
                        EnderChestConfig chestConfig = configManager.getChestConfig(chestId);
                        if (chestConfig == null) continue;

                        boolean hasAccess = unlockMode
                                || hasLiveOrCachedPermission(targetUuid, resolvedPerms, chestConfig.getPermissionNode());

                        ItemStack[] chestItems = getChestItems(targetUuid, chestId, loadedChests);
                        int occupied = 0;
                        Set<Integer> itemSlots = chestConfig.getItemSlots();
                        if (chestItems != null) {
                            for (int s : itemSlots) {
                                if (s < chestItems.length && chestItems[s] != null && chestItems[s].getType() != Material.AIR) {
                                    occupied++;
                                }
                            }
                        }

                        String status;
                        if (occupied == 0) {
                            status = configManager.getStorageEmpty();
                        } else if (occupied >= itemSlots.size()) {
                            status = configManager.getStorageFull();
                        } else {
                            status = configManager.getStorageMid().replace("{COUNT}", String.valueOf(occupied));
                        }

                        ItemStack item = createEnderChestSelectorItem(chestConfig, chestId, targetName, hasAccess, status);
                        inv.setItem(slot, item);
                    }

                    viewer.openInventory(inv);
                    setMenuOpen(viewer.getUniqueId());
                } finally {
                    clearTransitioning(viewer.getUniqueId());
                }
            }, null);
        });
    }

    // --- Switch & Open Chest ---

    public void switchChest(Player viewer, EnderChestHolder currentHolder, Inventory currentInv, int targetChestId) {
        saveChestBeforeGuiSwitch(viewer, currentHolder, currentInv);
        openChest(viewer, currentHolder.getOwnerUuid(), currentHolder.getOwnerName(), targetChestId,
                true, currentHolder.isUnlockMode(), currentHolder.getCachedPermissions(), true);
    }

    public void switchToSelector(Player viewer, EnderChestHolder currentHolder, Inventory currentInv) {
        saveChestBeforeGuiSwitch(viewer, currentHolder, currentInv);
        openSelector(viewer, currentHolder.getOwnerUuid(), currentHolder.getOwnerName(), 0,
                currentHolder.isUnlockMode(), currentHolder.getCachedPermissions(), true);
    }

    private void openDirectFirstChest(Player viewer, UUID targetUuid, String targetName, boolean unlockMode,
                                      Map<String, Boolean> preloadedPermissions, boolean fromGuiSwitch) {
        int firstChestId = configManager.getFirstChestId();
        EnderChestConfig firstCfg = configManager.getChestConfig(firstChestId);
        if (firstCfg == null) {
            clearTransitioning(viewer.getUniqueId());
            plugin.getLogger().warning("No enderchest sections defined in config.yml!");
            return;
        }

        if (unlockMode || Bukkit.getPlayer(targetUuid) != null
                || (preloadedPermissions != null && !preloadedPermissions.isEmpty())) {
            boolean hasAccess = unlockMode
                    || hasLiveOrCachedPermission(targetUuid, preloadedPermissions, firstCfg.getPermissionNode());
            if (hasAccess) {
                openChest(viewer, targetUuid, targetName, firstChestId, false, unlockMode, preloadedPermissions, fromGuiSwitch);
            } else {
                clearTransitioning(viewer.getUniqueId());
                playCSound(viewer, configManager.getSoundClickLocked());
                ChatUtil.sendMessage(viewer, configManager.getMsgCantOpen());
            }
            return;
        }

        SchedulerUtil.runAsync(plugin, () -> {
            Map<String, Boolean> resolved = resolveAllTargetPermissions(targetUuid);
            boolean hasAccess = hasLiveOrCachedPermission(targetUuid, resolved, firstCfg.getPermissionNode());
            SchedulerUtil.runForEntity(plugin, viewer, () -> {
                if (!viewer.isOnline()) {
                    clearTransitioning(viewer.getUniqueId());
                    return;
                }
                if (hasAccess) {
                    openChest(viewer, targetUuid, targetName, firstChestId, false, false, resolved, fromGuiSwitch);
                } else {
                    clearTransitioning(viewer.getUniqueId());
                    playCSound(viewer, configManager.getSoundClickLocked());
                    ChatUtil.sendMessage(viewer, configManager.getMsgCantOpen());
                }
            }, null);
        });
    }

    public void saveChestBeforeGuiSwitch(Player viewer, EnderChestHolder holder, Inventory inv) {
        transitioningPlayers.add(viewer.getUniqueId());
        ItemStack[] snapshot = EnderChestHolder.snapshotContents(holder, inv);
        String currentKey = chestKey(holder.getOwnerUuid(), holder.getChestId());

        // Remove from activeInventories when last viewer switches out so InventoryCloseEvent won't save twice
        if (inv.getViewers().size() <= 1) {
            activeInventories.remove(currentKey, inv);
        }

        scheduleChestSave(holder.getOwnerUuid(), holder.getOwnerName(), holder.getChestId(), inv.getSize() / 9, snapshot);
    }

    public void openChest(Player viewer, UUID targetUuid, String targetName, int chestId) {
        openChest(viewer, targetUuid, targetName, chestId, false, false, null, false);
    }

    public void openChest(Player viewer, UUID targetUuid, String targetName, int chestId, boolean isPageSwitch) {
        openChest(viewer, targetUuid, targetName, chestId, isPageSwitch, false, null, isPageSwitch);
    }

    public void openChest(Player viewer, UUID targetUuid, String targetName, int chestId,
                          boolean isPageSwitch, boolean unlockMode) {
        openChest(viewer, targetUuid, targetName, chestId, isPageSwitch, unlockMode, null, false);
    }

    public void openChest(Player viewer, UUID targetUuid, String targetName, int chestId,
                          boolean isPageSwitch, boolean unlockMode,
                          Map<String, Boolean> preloadedPermissions, boolean fromGuiSwitch) {
        if (configManager.isDisableCreative() && viewer.getGameMode() == GameMode.CREATIVE) {
            clearTransitioning(viewer.getUniqueId());
            ChatUtil.sendMessage(viewer, configManager.getMsgProtectDisableCreative());
            return;
        }
        if (!databaseManager.isFunctional()) {
            clearTransitioning(viewer.getUniqueId());
            ChatUtil.sendMessage(viewer, configManager.getMsgDatabaseNotLoaded());
            return;
        }

        EnderChestConfig chestConfig = configManager.getChestConfig(chestId);
        if (chestConfig == null) {
            clearTransitioning(viewer.getUniqueId());
            return;
        }

        String key = chestKey(targetUuid, chestId);
        Inventory existing = activeInventories.get(key);
        if (existing != null) {
            openExistingInventory(viewer, existing, isPageSwitch);
            clearTransitioning(viewer.getUniqueId());
            return;
        }

        if (fromGuiSwitch || isPageSwitch) {
            transitioningPlayers.add(viewer.getUniqueId());
        }

        CompletableFuture<Void> pending = pendingSaves.get(key);
        awaitAndRunAsync(pending, () -> {
            ItemStack[] items;
            Map<String, Boolean> resolvedPerms;
            try {
                items = databaseManager.loadChest(targetUuid, chestId, chestConfig.getInventorySize());
                resolvedPerms = (preloadedPermissions != null && !preloadedPermissions.isEmpty())
                        ? preloadedPermissions
                        : resolveAllTargetPermissions(targetUuid);
            } catch (Exception e) {
                SchedulerUtil.runForEntity(plugin, viewer, () -> {
                    clearTransitioning(viewer.getUniqueId());
                    ChatUtil.sendMessage(viewer, configManager.getMsgDatabaseNotLoaded());
                }, null);
                return;
            }

            SchedulerUtil.runForEntity(plugin, viewer, () -> {
                try {
                    if (!viewer.isOnline()) return;

                    if (isPageSwitch || fromGuiSwitch) {
                        InventoryHolder currentTopHolder = viewer.getOpenInventory().getTopInventory().getHolder();
                        if (!(currentTopHolder instanceof EnderChestHolder || currentTopHolder instanceof SelectorHolder)) {
                            return;
                        }
                    }

                    // Re-check on main thread so concurrent opens of the same chest share one Inventory
                    Inventory raceInv = activeInventories.get(key);
                    if (raceInv != null) {
                        openExistingInventory(viewer, raceInv, isPageSwitch);
                        return;
                    }

                    boolean modifyExempt = hasLiveOrCachedPermission(targetUuid, resolvedPerms, PERM_MODIFY_EXEMPT);

                    EnderChestHolder holder = new EnderChestHolder(
                            targetUuid, targetName, chestId,
                            !viewer.getUniqueId().equals(targetUuid),
                            unlockMode,
                            modifyExempt,
                            resolvedPerms,
                            chestConfig.getItemSlots(),
                            chestConfig.getActionSlots(),
                            chestConfig.getDecorationSlots().keySet()
                    );

                    String rawTitle = chestConfig.getTitle().replace("{ID}", String.valueOf(chestId))
                            .replace("{PLAYER}", targetName).replace("%player%", targetName);
                    Inventory inv = Bukkit.createInventory(holder, chestConfig.getInventorySize(), ChatUtil.color(rawTitle));
                    holder.setInventory(inv);

                    for (int slot : chestConfig.getItemSlots()) {
                        if (slot < items.length && items[slot] != null) {
                            inv.setItem(slot, items[slot]);
                        }
                    }

                    for (Map.Entry<Integer, Material> entry : chestConfig.getDecorationSlots().entrySet()) {
                        inv.setItem(entry.getKey(), createDecorationItem(entry.getValue()));
                    }

                    for (Map.Entry<Integer, String> entry : chestConfig.getActionSlots().entrySet()) {
                        int slot = entry.getKey();
                        String act = entry.getValue();

                        if ("previous".equalsIgnoreCase(act)) {
                            if (chestId <= 1) {
                                inv.setItem(slot, configManager.getChestBackFirst().createItemStack(null));
                            } else {
                                Map<String, String> p = Collections.singletonMap("%previous%", String.valueOf(chestId - 1));
                                inv.setItem(slot, configManager.getChestBackDefault().createItemStack(p));
                            }
                        } else if ("next".equalsIgnoreCase(act)) {
                            if (chestId >= configManager.getMaxChestId()) {
                                inv.setItem(slot, configManager.getChestNextLast().createItemStack(null));
                            } else {
                                Map<String, String> p = Collections.singletonMap("%next%", String.valueOf(chestId + 1));
                                inv.setItem(slot, configManager.getChestNextDefault().createItemStack(p));
                            }
                        } else if ("mainmenu".equalsIgnoreCase(act)) {
                            inv.setItem(slot, configManager.getChestMainMenu().createItemStack(null));
                        } else if ("search".equalsIgnoreCase(act)) {
                            inv.setItem(slot, configManager.getChestSearch().createItemStack(null));
                        }
                    }

                    // Atomic registration: two regions may finish loading the same chest at once,
                    // the loser opens the inventory that won instead of creating a second copy.
                    Inventory registered = activeInventories.putIfAbsent(key, inv);
                    openExistingInventory(viewer, registered != null ? registered : inv, isPageSwitch);
                } finally {
                    clearTransitioning(viewer.getUniqueId());
                }
            }, null);
        });
    }

    private void openExistingInventory(Player viewer, Inventory inv, boolean isPageSwitch) {
        if (isPageSwitch) {
            pageSwitchingPlayers.add(viewer.getUniqueId());
        }
        try {
            viewer.openInventory(inv);
            setMenuOpen(viewer.getUniqueId());
        } finally {
            pageSwitchingPlayers.remove(viewer.getUniqueId());
        }
        if (!isPageSwitch) {
            playCSound(viewer, configManager.getSoundOpen());
        }
    }

    // --- Serialized Save Queue ---

    public void saveChestIfActive(EnderChestHolder holder, Inventory inv) {
        String key = chestKey(holder.getOwnerUuid(), holder.getChestId());
        if (activeInventories.remove(key, inv)) {
            ItemStack[] snapshot = EnderChestHolder.snapshotContents(holder, inv);
            scheduleChestSave(holder.getOwnerUuid(), holder.getOwnerName(), holder.getChestId(), inv.getSize() / 9, snapshot);
        }
    }

    public CompletableFuture<Void> scheduleChestSave(UUID ownerUuid, String ownerName, int chestId, int rows, ItemStack[] clonedContents) {
        String key = chestKey(ownerUuid, chestId);
        CompletableFuture<Void> nextSave = new CompletableFuture<>();
        CompletableFuture<Void> prev;

        synchronized (pendingSaves) {
            prev = pendingSaves.get(key);
            pendingSaves.put(key, nextSave);
        }

        Runnable writeTask = () -> {
            try {
                databaseManager.saveChest(ownerUuid, ownerName, chestId, rows, clonedContents);
            } catch (Exception ex) {
                plugin.getLogger().log(java.util.logging.Level.SEVERE,
                        "Error saving enderchest for " + ownerName + " (chest " + chestId + ")", ex);
            } finally {
                nextSave.complete(null);
                synchronized (pendingSaves) {
                    pendingSaves.remove(key, nextSave);
                }
            }
        };

        awaitAndRunAsync(prev, writeTask);
        return nextSave;
    }

    public void awaitPendingSaves() {
        List<CompletableFuture<Void>> futures;
        synchronized (pendingSaves) {
            futures = new ArrayList<>(pendingSaves.values());
        }
        if (futures.isEmpty()) return;

        try {
            CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).get(5, TimeUnit.SECONDS);
        } catch (Exception e) {
            plugin.getLogger().warning("Timed out or interrupted while waiting for pending database saves: " + e.getMessage());
        }
    }

    public CompletableFuture<Void> getPendingSavesForPlayer(UUID targetUuid) {
        String prefix = targetUuid.toString() + ":";
        List<CompletableFuture<Void>> playerSaves = new ArrayList<>();
        synchronized (pendingSaves) {
            for (Map.Entry<String, CompletableFuture<Void>> entry : pendingSaves.entrySet()) {
                if (entry.getKey().startsWith(prefix) && !entry.getValue().isDone()) {
                    playerSaves.add(entry.getValue());
                }
            }
        }
        if (playerSaves.isEmpty()) return null;
        return CompletableFuture.allOf(playerSaves.toArray(new CompletableFuture[0]));
    }

    private void awaitAndRunAsync(CompletableFuture<Void> waitFuture, Runnable asyncWork) {
        if (waitFuture == null || waitFuture.isDone()) {
            SchedulerUtil.runAsync(plugin, asyncWork);
        } else {
            waitFuture.whenComplete((v, err) -> SchedulerUtil.runAsync(plugin, asyncWork));
        }
    }

    private static String chestKey(UUID uuid, int chestId) {
        return uuid.toString() + ":" + chestId;
    }

    // --- Items & Formatting ---

    private ItemStack[] getChestItems(UUID targetUuid, int chestId, Map<Integer, ItemStack[]> loadedChests) {
        String key = chestKey(targetUuid, chestId);
        Inventory active = activeInventories.get(key);
        if (active != null) {
            return active.getContents();
        }
        return loadedChests.get(chestId);
    }

    private ItemStack createEnderChestSelectorItem(EnderChestConfig chestConfig, int chestId, String targetName, boolean hasAccess, String statusStorage) {
        ItemStack item = new ItemStack(Material.ENDER_CHEST);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            String name = chestConfig.getDisplayName().replace("{ID}", String.valueOf(chestId)).replace("{PLAYER}", targetName);
            meta.setDisplayName(ChatUtil.color(name));

            List<String> rawLore = hasAccess ? chestConfig.getLoreUnlocked() : chestConfig.getLoreLocked();
            List<String> coloredLore = new ArrayList<>();
            for (String line : rawLore) {
                String formatted = line.replace("{STATUS_STORAGE}", statusStorage)
                        .replace("{ID}", String.valueOf(chestId))
                        .replace("{PLAYER}", targetName);
                coloredLore.add(ChatUtil.color(formatted));
            }
            meta.setLore(coloredLore);
            item.setItemMeta(meta);
        }
        return item;
    }

    public static ItemStack createDecorationItem(Material material) {
        if (material == null || material == Material.AIR) return new ItemStack(Material.AIR);
        ItemStack cached = DECORATION_CACHE.get(material);
        if (cached == null) {
            ItemStack item = new ItemStack(material);
            ItemMeta meta = item.getItemMeta();
            if (meta != null) {
                meta.setDisplayName(" ");
                meta.addItemFlags(ItemFlag.values());
                item.setItemMeta(meta);
            }
            DECORATION_CACHE.put(material, item);
            cached = item;
        }
        return cached.clone();
    }

    // --- Permissions (non-blocking) ---

    public boolean hasLiveOrCachedPermission(UUID targetUuid, Map<String, Boolean> cachedPerms, String permission) {
        if (permission == null || permission.trim().isEmpty()) return true;
        Player onlinePlayer = Bukkit.getPlayer(targetUuid);
        if (onlinePlayer != null) {
            return onlinePlayer.hasPermission(permission);
        }
        return cachedPerms != null && cachedPerms.getOrDefault(permission, false);
    }

    /**
     * Resolves all configured chest permissions and exempt nodes for a target player.
     * MUST be called from an async thread when the target player is offline (calls LuckPerms loadUser once).
     */
    public Map<String, Boolean> resolveAllTargetPermissions(UUID targetUuid) {
        CachedPermissions cached = permissionCache.get(targetUuid);
        if (cached != null && cached.isFresh()) {
            return cached.permissions();
        }
        Map<String, Boolean> snapshot = Collections.unmodifiableMap(new HashMap<>(resolvePermissionsUncached(targetUuid)));
        if (permissionCache.size() >= PERMISSION_CACHE_MAX_ENTRIES) {
            permissionCache.entrySet().removeIf(entry -> !entry.getValue().isFresh());
        }
        permissionCache.put(targetUuid, new CachedPermissions(snapshot, System.currentTimeMillis()));
        return snapshot;
    }

    /**
     * Drops cached permission snapshots. Called on reload and whenever a player's permissions
     * may have changed (quit / permission plugin update).
     */
    public void invalidatePermissions(UUID targetUuid) {
        if (targetUuid == null) {
            permissionCache.clear();
        } else {
            permissionCache.remove(targetUuid);
        }
    }

    private Map<String, Boolean> resolvePermissionsUncached(UUID targetUuid) {
        Set<String> nodes = new LinkedHashSet<>();
        nodes.add(PERM_SEE_EXEMPT);
        nodes.add(PERM_MODIFY_EXEMPT);
        for (EnderChestConfig cfg : configManager.getChestConfigs().values()) {
            String node = cfg.getPermissionNode();
            if (node != null && !node.trim().isEmpty()) {
                nodes.add(node);
            }
        }

        Map<String, Boolean> result = new HashMap<>();
        Player onlinePlayer = Bukkit.getPlayer(targetUuid);
        if (onlinePlayer != null) {
            for (String node : nodes) {
                result.put(node, onlinePlayer.hasPermission(node));
            }
            return result;
        }

        try {
            Class<?> providerClass = Class.forName("net.luckperms.api.LuckPermsProvider");
            Object luckPerms = providerClass.getMethod("get").invoke(null);
            Object userManager = luckPerms.getClass().getMethod("getUserManager").invoke(luckPerms);
            Object user = userManager.getClass().getMethod("getUser", UUID.class).invoke(userManager, targetUuid);
            if (user == null) {
                CompletableFuture<?> future = (CompletableFuture<?>) userManager.getClass().getMethod("loadUser", UUID.class).invoke(userManager, targetUuid);
                user = future.join();
            }
            if (user != null) {
                Object cachedData = user.getClass().getMethod("getCachedData").invoke(user);
                Object permData = cachedData.getClass().getMethod("getPermissionData").invoke(cachedData);
                java.lang.reflect.Method checkMethod = permData.getClass().getMethod("checkPermission", String.class);
                for (String node : nodes) {
                    Object triState = checkMethod.invoke(permData, node);
                    boolean val = (boolean) triState.getClass().getMethod("asBoolean").invoke(triState);
                    result.put(node, val);
                }
                return result;
            }
        } catch (Throwable ignored) {}

        OfflinePlayer offline = Bukkit.getOfflinePlayer(targetUuid);
        boolean isOp = offline.isOp();
        for (String node : nodes) {
            Permission perm = Bukkit.getPluginManager().getPermission(node);
            if (perm != null) {
                if (perm.getDefault() == PermissionDefault.TRUE) {
                    result.put(node, true);
                } else if (perm.getDefault() == PermissionDefault.OP) {
                    result.put(node, isOp);
                } else {
                    result.put(node, false);
                }
            } else {
                result.put(node, false);
            }
        }
        return result;
    }

    public void playCSound(Player player, String soundName) {
        SoundUtil.play(player, soundName, configManager.getSoundVolume(), configManager.getSoundPitch());
    }

    /**
     * @return an immutable snapshot of the currently open chest inventories
     *         (a copy, so callers iterating it while players open/close chests are safe)
     */
    public Map<String, Inventory> getActiveInventories() {
        return Collections.unmodifiableMap(new HashMap<>(activeInventories));
    }

    /**
     * @return the inventory that is currently open for {@code ownerUuid}/{@code chestId}, or {@code null}
     */
    public Inventory getActiveInventory(UUID ownerUuid, int chestId) {
        if (ownerUuid == null) {
            return null;
        }
        return activeInventories.get(chestKey(ownerUuid, chestId));
    }

    /**
     * Represents a cached permission snapshot for an offline player.
     */
    private static final class CachedPermissions {
        private final Map<String, Boolean> permissions;
        private final long timestamp;

        private CachedPermissions(Map<String, Boolean> permissions, long timestamp) {
            this.permissions = permissions;
            this.timestamp = timestamp;
        }

        Map<String, Boolean> permissions() {
            return permissions;
        }

        boolean isFresh() {
            return System.currentTimeMillis() - timestamp < PERMISSION_CACHE_TTL_MS;
        }
    }
}
