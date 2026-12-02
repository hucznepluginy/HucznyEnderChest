package hukalan.hucznyEnderChest.gui;

import hukalan.hucznyEnderChest.config.ConfigManager;
import hukalan.hucznyEnderChest.config.EnderChestConfig;
import hukalan.hucznyEnderChest.config.SelectorPageConfig;
import hukalan.hucznyEnderChest.database.DatabaseManager;
import hukalan.hucznyEnderChest.util.ChatUtil;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Sound;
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
                Bukkit.getScheduler().runTask(plugin, () -> {
                    clearTransitioning(viewer.getUniqueId());
                    ChatUtil.sendMessage(viewer, configManager.getMsgDatabaseNotLoaded());
                });
                return;
            }

            Bukkit.getScheduler().runTask(plugin, () -> {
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
                                Map<String, String> p = Map.of("%previous%", String.valueOf(clampedPage));
                                inv.setItem(slot, configManager.getSelectorBackDefault().createItemStack(p));
                            }
                        } else if ("NEXT".equalsIgnoreCase(actType)) {
                            if (clampedPage >= pages.size() - 1) {
                                inv.setItem(slot, configManager.getSelectorNextLast().createItemStack(null));
                            } else {
                                Map<String, String> p = Map.of("%next%", String.valueOf(clampedPage + 2));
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
                } finally {
                    clearTransitioning(viewer.getUniqueId());
                }
            });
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

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            Map<String, Boolean> resolved = resolveAllTargetPermissions(targetUuid);
            boolean hasAccess = hasLiveOrCachedPermission(targetUuid, resolved, firstCfg.getPermissionNode());
            Bukkit.getScheduler().runTask(plugin, () -> {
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
            });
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
                Bukkit.getScheduler().runTask(plugin, () -> {
                    clearTransitioning(viewer.getUniqueId());
                    ChatUtil.sendMessage(viewer, configManager.getMsgDatabaseNotLoaded());
                });
                return;
            }

            Bukkit.getScheduler().runTask(plugin, () -> {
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
                                Map<String, String> p = Map.of("%previous%", String.valueOf(chestId - 1));
                                inv.setItem(slot, configManager.getChestBackDefault().createItemStack(p));
                            }
                        } else if ("next".equalsIgnoreCase(act)) {
                            if (chestId >= configManager.getMaxChestId()) {
                                inv.setItem(slot, configManager.getChestNextLast().createItemStack(null));
                            } else {
                                Map<String, String> p = Map.of("%next%", String.valueOf(chestId + 1));
                                inv.setItem(slot, configManager.getChestNextDefault().createItemStack(p));
                            }
                        } else if ("mainmenu".equalsIgnoreCase(act)) {
                            inv.setItem(slot, configManager.getChestMainMenu().createItemStack(null));
                        } else if ("search".equalsIgnoreCase(act)) {
                            inv.setItem(slot, configManager.getChestSearch().createItemStack(null));
                        }
                    }

                    activeInventories.put(key, inv);
                    openExistingInventory(viewer, inv, isPageSwitch);
                } finally {
                    clearTransitioning(viewer.getUniqueId());
                }
            });
        });
    }

    private void openExistingInventory(Player viewer, Inventory inv, boolean isPageSwitch) {
        if (isPageSwitch) {
            pageSwitchingPlayers.add(viewer.getUniqueId());
        }
        try {
            viewer.openInventory(inv);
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
                plugin.getLogger().severe("Error saving enderchest for " + ownerName + ": " + ex.getMessage());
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
            Bukkit.getScheduler().runTaskAsynchronously(plugin, asyncWork);
        } else {
            waitFuture.whenComplete((v, err) -> Bukkit.getScheduler().runTaskAsynchronously(plugin, asyncWork));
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
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        if (meta != null) {
            meta.setDisplayName(" ");
            meta.addItemFlags(ItemFlag.values());
            item.setItemMeta(meta);
        }
        return item;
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
                var checkMethod = permData.getClass().getMethod("checkPermission", String.class);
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
        if (soundName == null) return;
        String trimmed = soundName.trim();
        if (trimmed.isEmpty()) return;
        try {
            Sound sound = Sound.valueOf(trimmed.toUpperCase());
            player.playSound(player.getLocation(), sound, 1f, 1f);
        } catch (IllegalArgumentException ignored) {}
    }

    public Map<String, Inventory> getActiveInventories() {
        return activeInventories;
    }
}
