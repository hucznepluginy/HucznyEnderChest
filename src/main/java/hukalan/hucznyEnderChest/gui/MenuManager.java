package hukalan.hucznyEnderChest.gui;

import hukalan.hucznyEnderChest.Main;
import hukalan.hucznyEnderChest.config.ConfigManager;
import hukalan.hucznyEnderChest.config.EnderChestConfig;
import hukalan.hucznyEnderChest.config.SelectorPageConfig;
import hukalan.hucznyEnderChest.database.DatabaseManager;
import hukalan.hucznyEnderChest.util.ChatUtil;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.*;

public class MenuManager {

    private final Main plugin;
    private final ConfigManager configManager;
    private final DatabaseManager databaseManager;

    private final Map<String, Inventory> activeInventories = new HashMap<>();

    private final Set<UUID> pageSwitchingPlayers = Collections.synchronizedSet(new HashSet<>());

    public boolean isPageSwitching(UUID playerUuid) {
        return pageSwitchingPlayers.contains(playerUuid);
    }

    public MenuManager(Main plugin, ConfigManager configManager, DatabaseManager databaseManager) {
        this.plugin = plugin;
        this.configManager = configManager;
        this.databaseManager = databaseManager;
    }

    public void openSelector(Player viewer, UUID targetUuid, String targetName, int pageIndex) {
        openSelector(viewer, targetUuid, targetName, pageIndex, false);
    }

    public void openSelector(Player viewer, UUID targetUuid, String targetName, int pageIndex, boolean unlockMode) {
        if (!databaseManager.isFunctional()) {
            ChatUtil.sendMessage(viewer, configManager.getMsgDatabaseNotLoaded());
            return;
        }

        List<SelectorPageConfig> pages = configManager.getSelectorPages();
        if (pages.isEmpty()) {
            plugin.getLogger().warning("Brak zdefiniowanych stron selektora w konfiguracji!");
            return;
        }

        int clampedPage = Math.max(0, Math.min(pageIndex, pages.size() - 1));
        SelectorPageConfig pageConfig = pages.get(clampedPage);

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            Map<Integer, ItemStack[]> loadedChests;
            try {
                loadedChests = databaseManager.loadAllChests(targetUuid);
            } catch (Exception e) {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    ChatUtil.sendMessage(viewer, configManager.getMsgDatabaseNotLoaded());
                });
                return;
            }

            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!viewer.isOnline()) return;

                SelectorHolder holder = new SelectorHolder(targetUuid, targetName, clampedPage, !viewer.getUniqueId().equals(targetUuid), unlockMode);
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

                    boolean hasAccess = unlockMode || checkTargetPermission(targetUuid, chestConfig.getPermissionNode());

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
            });
        });
    }

    public void openChest(Player viewer, UUID targetUuid, String targetName, int chestId) {
        openChest(viewer, targetUuid, targetName, chestId, false, false);
    }

    public void openChest(Player viewer, UUID targetUuid, String targetName, int chestId, boolean isPageSwitch) {
        openChest(viewer, targetUuid, targetName, chestId, isPageSwitch, false);
    }

    public void openChest(Player viewer, UUID targetUuid, String targetName, int chestId, boolean isPageSwitch, boolean unlockMode) {
        if (!databaseManager.isFunctional()) {
            ChatUtil.sendMessage(viewer, configManager.getMsgDatabaseNotLoaded());
            return;
        }

        EnderChestConfig chestConfig = configManager.getChestConfig(chestId);
        if (chestConfig == null) {
            return;
        }

        String key = targetUuid.toString() + ":" + chestId;
        if (activeInventories.containsKey(key)) {
            if (isPageSwitch) {
                pageSwitchingPlayers.add(viewer.getUniqueId());
            }
            try {
                viewer.openInventory(activeInventories.get(key));
            } finally {
                pageSwitchingPlayers.remove(viewer.getUniqueId());
            }
            if (!isPageSwitch) {
                playCSound(viewer, configManager.getSoundOpen());
            }
            return;
        }

        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            ItemStack[] items;
            try {
                items = databaseManager.loadChest(targetUuid, chestId, chestConfig.getInventorySize());
            } catch (Exception e) {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    ChatUtil.sendMessage(viewer, configManager.getMsgDatabaseNotLoaded());
                });
                return;
            }

            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!viewer.isOnline()) return;

                if (isPageSwitch) {
                    Inventory currentTop = viewer.getOpenInventory().getTopInventory();
                    if (!(currentTop.getHolder() instanceof EnderChestHolder)) {
                        return;
                    }
                }

                EnderChestHolder holder = new EnderChestHolder(
                        targetUuid, targetName, chestId,
                        !viewer.getUniqueId().equals(targetUuid),
                        unlockMode,
                        chestConfig.getItemSlots(),
                        chestConfig.getActionSlots(),
                        chestConfig.getDecorationSlots().keySet()
                );

                String rawTitle = chestConfig.getTitle().replace("{ID}", String.valueOf(chestId)).replace("{PLAYER}", targetName).replace("%player%", targetName);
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
                    }
                }

                activeInventories.put(key, inv);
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
            });
        });
    }

    private ItemStack[] getChestItems(UUID targetUuid, int chestId, Map<Integer, ItemStack[]> loadedChests) {
        String key = targetUuid.toString() + ":" + chestId;
        if (activeInventories.containsKey(key)) {
            return activeInventories.get(key).getContents();
        }
        return loadedChests.get(chestId);
    }

    private ItemStack createEnderChestSelectorItem(EnderChestConfig chestConfig, int chestId, String targetName, boolean hasAccess, String statusStorage) {
        Material mat = Material.ENDER_CHEST;
        ItemStack item = new ItemStack(mat);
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
            for (ItemFlag flag : ItemFlag.values()) {
                meta.addItemFlags(flag);
            }
            item.setItemMeta(meta);
        }
        return item;
    }

    public boolean checkTargetPermission(UUID targetUuid, String permission) {
        if (permission == null || permission.trim().isEmpty()) return true;
        Player onlinePlayer = Bukkit.getPlayer(targetUuid);
        if (onlinePlayer != null) {
            return onlinePlayer.hasPermission(permission);
        }

        try {
            Class<?> providerClass = Class.forName("net.luckperms.api.LuckPermsProvider");
            Object luckPerms = providerClass.getMethod("get").invoke(null);
            Object userManager = luckPerms.getClass().getMethod("getUserManager").invoke(luckPerms);
            Object user = userManager.getClass().getMethod("getUser", UUID.class).invoke(userManager, targetUuid);
            if (user == null) {
                java.util.concurrent.CompletableFuture<?> future = (java.util.concurrent.CompletableFuture<?>) userManager.getClass().getMethod("loadUser", UUID.class).invoke(userManager, targetUuid);
                user = future.join();
            }
            if (user != null) {
                Object cachedData = user.getClass().getMethod("getCachedData").invoke(user);
                Object permData = cachedData.getClass().getMethod("getPermissionData").invoke(cachedData);
                Object triState = permData.getClass().getMethod("checkPermission", String.class).invoke(permData, permission);
                return (boolean) triState.getClass().getMethod("asBoolean").invoke(triState);
            }
        } catch (Throwable ignored) {}

        org.bukkit.permissions.Permission perm = Bukkit.getPluginManager().getPermission(permission);
        if (perm != null) {
            if (perm.getDefault() == org.bukkit.permissions.PermissionDefault.TRUE) {
                return true;
            }
            if (perm.getDefault() == org.bukkit.permissions.PermissionDefault.OP) {
                org.bukkit.OfflinePlayer op = Bukkit.getOfflinePlayer(targetUuid);
                return op.isOp();
            }
        }
        return false;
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
