package hukalan.hucznyEnderChest.listener;

import hukalan.hucznyEnderChest.config.ConfigManager;
import hukalan.hucznyEnderChest.config.EnderChestConfig;
import hukalan.hucznyEnderChest.config.SelectorPageConfig;
import hukalan.hucznyEnderChest.gui.EnderChestHolder;
import hukalan.hucznyEnderChest.gui.MenuManager;
import hukalan.hucznyEnderChest.gui.SelectorHolder;
import hukalan.hucznyEnderChest.search.SignSearchManager;
import hukalan.hucznyEnderChest.util.ChatUtil;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class EnderChestListener implements Listener {

    private final Plugin plugin;
    private final ConfigManager configManager;
    private final MenuManager menuManager;
    private final SignSearchManager signSearchManager;
    private final Map<UUID, Long> clickCooldowns = new HashMap<>();

    public EnderChestListener(Plugin plugin, ConfigManager configManager, MenuManager menuManager) {
        this(plugin, configManager, menuManager, null);
    }

    public EnderChestListener(Plugin plugin, ConfigManager configManager, MenuManager menuManager, SignSearchManager signSearchManager) {
        this.plugin = plugin;
        this.configManager = configManager;
        this.menuManager = menuManager;
        this.signSearchManager = signSearchManager;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInventoryClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player player))
            return;
        Inventory topInv = e.getView().getTopInventory();

        if (topInv.getHolder() instanceof SelectorHolder holder) {
            e.setCancelled(true);
            if (menuManager.isTransitioning(player.getUniqueId()))
                return;

            int rawSlot = e.getRawSlot();
            if (rawSlot < 0 || rawSlot >= topInv.getSize())
                return;

            List<SelectorPageConfig> pages = configManager.getSelectorPages();
            if (holder.getPageIndex() >= pages.size())
                return;
            SelectorPageConfig pageConfig = pages.get(holder.getPageIndex());

            String actType = pageConfig.getActionSlots().get(rawSlot);
            if (actType != null) {
                if ("PREVIOUS".equalsIgnoreCase(actType)) {
                    if (holder.getPageIndex() > 0) {
                        menuManager.openSelector(player, holder.getTargetUuid(), holder.getTargetName(),
                                holder.getPageIndex() - 1, holder.isUnlockMode(), holder.getCachedPermissions(), true);
                        menuManager.playCSound(player, configManager.getSoundPrevious());
                    }
                } else if ("NEXT".equalsIgnoreCase(actType)) {
                    if (holder.getPageIndex() < pages.size() - 1) {
                        menuManager.openSelector(player, holder.getTargetUuid(), holder.getTargetName(),
                                holder.getPageIndex() + 1, holder.isUnlockMode(), holder.getCachedPermissions(), true);
                        menuManager.playCSound(player, configManager.getSoundNext());
                    }
                }
                return;
            }

            Integer chestId = pageConfig.getEnderchestSlots().get(rawSlot);
            if (chestId != null) {
                EnderChestConfig chestConfig = configManager.getChestConfig(chestId);
                if (chestConfig != null) {
                    boolean hasAccess = holder.isUnlockMode() || menuManager.hasLiveOrCachedPermission(
                            holder.getTargetUuid(), holder.getCachedPermissions(), chestConfig.getPermissionNode());
                    if (hasAccess) {
                        menuManager.openChest(player, holder.getTargetUuid(), holder.getTargetName(),
                                chestId, false, holder.isUnlockMode(), holder.getCachedPermissions(), true);
                    } else {
                        menuManager.playCSound(player, configManager.getSoundClickLocked());
                        ChatUtil.sendMessage(player, configManager.getMsgCantOpen());
                    }
                }
            }
            return;
        }

        if (topInv.getHolder() instanceof EnderChestHolder holder) {
            if (menuManager.isTransitioning(player.getUniqueId())) {
                e.setCancelled(true);
                return;
            }

            int rawSlot = e.getRawSlot();
            boolean isTopInv = rawSlot >= 0 && rawSlot < topInv.getSize();

            if (isTopInv && holder.getActionSlots().containsKey(rawSlot)) {
                e.setCancelled(true);
                String action = holder.getActionSlots().get(rawSlot);

                long now = System.currentTimeMillis();
                long cd = configManager.getSwitchCooldownMs();
                Long last = clickCooldowns.get(player.getUniqueId());
                if (last != null && now < last) {
                    return;
                }
                clickCooldowns.put(player.getUniqueId(), now + cd);

                if ("previous".equalsIgnoreCase(action)) {
                    if (holder.getChestId() > 1) {
                        int targetChest = holder.getChestId() - 1;
                        EnderChestConfig targetCfg = configManager.getChestConfig(targetChest);
                        if (targetCfg != null) {
                            boolean hasAccess = holder.isUnlockMode() || menuManager.hasLiveOrCachedPermission(
                                    holder.getOwnerUuid(), holder.getCachedPermissions(),
                                    targetCfg.getPermissionNode());
                            if (hasAccess) {
                                menuManager.switchChest(player, holder, topInv, targetChest);
                                menuManager.playCSound(player, configManager.getSoundPrevious());
                            } else {
                                menuManager.playCSound(player, configManager.getSoundClickLocked());
                                ChatUtil.sendMessage(player, configManager.getMsgCantOpen());
                            }
                        }
                    }
                } else if ("next".equalsIgnoreCase(action)) {
                    if (holder.getChestId() < configManager.getMaxChestId()) {
                        int targetChest = holder.getChestId() + 1;
                        EnderChestConfig targetCfg = configManager.getChestConfig(targetChest);
                        if (targetCfg != null) {
                            boolean hasAccess = holder.isUnlockMode() || menuManager.hasLiveOrCachedPermission(
                                    holder.getOwnerUuid(), holder.getCachedPermissions(),
                                    targetCfg.getPermissionNode());
                            if (hasAccess) {
                                menuManager.switchChest(player, holder, topInv, targetChest);
                                menuManager.playCSound(player, configManager.getSoundNext());
                            } else {
                                menuManager.playCSound(player, configManager.getSoundClickLocked());
                                ChatUtil.sendMessage(player, configManager.getMsgCantOpen());
                            }
                        }
                    }
                } else if ("mainmenu".equalsIgnoreCase(action)) {
                    if (!configManager.isSelectorEnabled()) {
                        player.closeInventory();
                    } else {
                        menuManager.switchToSelector(player, holder, topInv);
                    }
                } else if ("search".equalsIgnoreCase(action)) {
                    if (signSearchManager != null) {
                        signSearchManager.openSearchSign(player, holder, topInv);
                    }
                }
                return;
            }

            if (isTopInv && holder.getDecorationSlots().contains(rawSlot)) {
                e.setCancelled(true);
                return;
            }

            if (isTopInv && !holder.getItemSlots().contains(rawSlot)) {
                e.setCancelled(true);
                return;
            }

            boolean modifiesChest = false;
            if (isTopInv) {
                modifiesChest = true;
            } else if (e.isShiftClick()) {
                modifiesChest = true;
            } else if (e.getAction() == InventoryAction.COLLECT_TO_CURSOR) {
                modifiesChest = true;
            }

            if (modifiesChest && holder.isViewingOther()) {
                if (!player.hasPermission("hucznyenderchest.others.modify")) {
                    e.setCancelled(true);
                    ChatUtil.sendMessage(player, configManager.getMsgCantModifyOthers());
                    return;
                }
                if (isModifyExempt(holder)) {
                    e.setCancelled(true);
                    ChatUtil.sendMessage(player, configManager.getMsgCantModifyExempt());
                    return;
                }
            }

            if (isTopInv) {
                if (isBlacklisted(e.getCursor())) {
                    if (e.getAction() == InventoryAction.PLACE_ALL ||
                            e.getAction() == InventoryAction.PLACE_ONE ||
                            e.getAction() == InventoryAction.PLACE_SOME ||
                            e.getAction() == InventoryAction.SWAP_WITH_CURSOR) {
                        e.setCancelled(true);
                        ChatUtil.sendMessage(player, configManager.getMsgBlacklist());
                        return;
                    }
                }
                if (e.getClick() == ClickType.NUMBER_KEY) {
                    int hotbarSlot = e.getHotbarButton();
                    if (hotbarSlot >= 0 && hotbarSlot < 9) {
                        ItemStack hotbarItem = player.getInventory().getItem(hotbarSlot);
                        if (isBlacklisted(hotbarItem)) {
                            e.setCancelled(true);
                            ChatUtil.sendMessage(player, configManager.getMsgBlacklist());
                            return;
                        }
                    }
                }
                if (e.getClick() == ClickType.SWAP_OFFHAND) {
                    ItemStack offHandItem = player.getInventory().getItemInOffHand();
                    if (isBlacklisted(offHandItem)) {
                        e.setCancelled(true);
                        ChatUtil.sendMessage(player, configManager.getMsgBlacklist());
                        return;
                    }
                }
            } else {
                if (e.isShiftClick()) {
                    ItemStack current = e.getCurrentItem();
                    if (isBlacklisted(current)) {
                        e.setCancelled(true);
                        ChatUtil.sendMessage(player, configManager.getMsgBlacklist());
                        return;
                    }
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInventoryDrag(InventoryDragEvent e) {
        if (!(e.getWhoClicked() instanceof Player player))
            return;
        Inventory topInv = e.getView().getTopInventory();

        if (topInv.getHolder() instanceof SelectorHolder) {
            e.setCancelled(true);
            return;
        }

        if (topInv.getHolder() instanceof EnderChestHolder holder) {
            if (menuManager.isTransitioning(player.getUniqueId())) {
                e.setCancelled(true);
                return;
            }

            boolean affectsTop = false;
            for (int rawSlot : e.getRawSlots()) {
                if (rawSlot < topInv.getSize()) {
                    affectsTop = true;
                    if (!holder.getItemSlots().contains(rawSlot)) {
                        e.setCancelled(true);
                        return;
                    }
                }
            }

            if (affectsTop) {
                if (holder.isViewingOther()) {
                    if (!player.hasPermission("hucznyenderchest.others.modify")) {
                        e.setCancelled(true);
                        ChatUtil.sendMessage(player, configManager.getMsgCantModifyOthers());
                        return;
                    }
                    if (isModifyExempt(holder)) {
                        e.setCancelled(true);
                        ChatUtil.sendMessage(player, configManager.getMsgCantModifyExempt());
                        return;
                    }
                }

                if (isBlacklisted(e.getOldCursor())) {
                    e.setCancelled(true);
                    ChatUtil.sendMessage(player, configManager.getMsgBlacklist());
                }
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onInventoryClose(InventoryCloseEvent e) {
        Inventory topInv = e.getInventory();
        if (topInv.getHolder() instanceof EnderChestHolder holder) {
            if (e.getPlayer() instanceof Player player) {
                menuManager.clearTransitioning(player.getUniqueId());
                if (!menuManager.isPageSwitching(player.getUniqueId())) {
                    menuManager.playCSound(player, configManager.getSoundClose());
                }
            }

            if (topInv.getViewers().size() <= 1) {
                menuManager.saveChestIfActive(holder, topInv);
            }
        } else if (topInv.getHolder() instanceof SelectorHolder) {
            if (e.getPlayer() instanceof Player player) {
                menuManager.clearTransitioning(player.getUniqueId());
            }
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent e) {
        UUID uuid = e.getPlayer().getUniqueId();
        clickCooldowns.remove(uuid);
        menuManager.clearPlayerState(uuid);
    }

    private boolean isModifyExempt(EnderChestHolder holder) {
        Player onlineTarget = Bukkit.getPlayer(holder.getOwnerUuid());
        if (onlineTarget != null) {
            return onlineTarget.hasPermission(MenuManager.PERM_MODIFY_EXEMPT);
        }
        return holder.isModifyExempt();
    }

    private boolean isBlacklisted(ItemStack item) {
        if (item == null || item.getType() == Material.AIR)
            return false;
        return configManager.getBlacklist().contains(item.getType());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onBlockInteract(PlayerInteractEvent e) {
        if (e.getAction() == Action.RIGHT_CLICK_BLOCK && e.getClickedBlock() != null
                && e.getClickedBlock().getType() == Material.ENDER_CHEST) {
            if (!configManager.isListenToBlock())
                return;

            e.setCancelled(true);
            Player player = e.getPlayer();

            if (player.getOpenInventory().getTopInventory().getHolder() instanceof EnderChestHolder ||
                    player.getOpenInventory().getTopInventory().getHolder() instanceof SelectorHolder) {
                return;
            }

            menuManager.openSelector(player, player.getUniqueId(), player.getName(), 0);
        }
    }
}
