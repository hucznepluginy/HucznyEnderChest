package hukalan.hucznyEnderChest.listener;

import hukalan.hucznyEnderChest.config.ConfigManager;
import hukalan.hucznyEnderChest.config.EnderChestConfig;
import hukalan.hucznyEnderChest.config.SelectorPageConfig;
import hukalan.hucznyEnderChest.gui.EnderChestHolder;
import hukalan.hucznyEnderChest.gui.MenuManager;
import hukalan.hucznyEnderChest.gui.SelectorHolder;
import hukalan.hucznyEnderChest.search.ChatSearchManager;
import hukalan.hucznyEnderChest.search.SignSearchManager;
import hukalan.hucznyEnderChest.util.ChatUtil;
import hukalan.hucznyEnderChest.util.CooldownMap;
import hukalan.hucznyEnderChest.util.SchedulerUtil;
import hukalan.hucznyEnderChest.util.SignCompat;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Vector;

import java.util.List;
import java.util.UUID;

public class EnderChestListener implements Listener {

    /**
     * Horizontal distance (squared, in blocks) a single move event has to cover before it counts
     * as "the player walked". Clients send sub-millimetre position corrections while standing
     * still, so anything below ~0.03 blocks is ignored (a sneaking walk is ~0.065 blocks/tick).
     */
    private static final double WALK_MIN_HORIZONTAL_DELTA_SQ = 0.0009d;

    /**
     * Server side horizontal velocity (squared) above which a move is treated as an external
     * force (knockback, explosion, piston, another entity pushing the player) instead of input.
     * Walking players have a near-zero server side velocity, a push adds ~0.05 blocks/tick.
     */
    private static final double EXTERNAL_FORCE_VELOCITY_SQ = 0.0004d;

    private final Plugin plugin;
    private final ConfigManager configManager;
    private final MenuManager menuManager;
    private final SignSearchManager signSearchManager;
    private final ChatSearchManager chatSearchManager;
    private final CooldownMap<UUID> clickCooldowns = new CooldownMap<>();

    public EnderChestListener(Plugin plugin, ConfigManager configManager, MenuManager menuManager) {
        this(plugin, configManager, menuManager, null, null);
    }

    public EnderChestListener(Plugin plugin, ConfigManager configManager, MenuManager menuManager, SignSearchManager signSearchManager) {
        this(plugin, configManager, menuManager, signSearchManager, null);
    }

    public EnderChestListener(Plugin plugin, ConfigManager configManager, MenuManager menuManager,
                              SignSearchManager signSearchManager, ChatSearchManager chatSearchManager) {
        this.plugin = plugin;
        this.configManager = configManager;
        this.menuManager = menuManager;
        this.signSearchManager = signSearchManager;
        this.chatSearchManager = chatSearchManager;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInventoryClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player))
            return;
        Player player = (Player) e.getWhoClicked();
        Inventory topInv = e.getView().getTopInventory();

        if (topInv.getHolder() instanceof SelectorHolder) {
            SelectorHolder holder = (SelectorHolder) topInv.getHolder();
            e.setCancelled(true);
            if (configManager.isDisableCreative() && player.getGameMode() == GameMode.CREATIVE) {
                player.closeInventory();
                ChatUtil.sendMessage(player, configManager.getMsgProtectDisableCreative());
                return;
            }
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

        if (topInv.getHolder() instanceof EnderChestHolder) {
            EnderChestHolder holder = (EnderChestHolder) topInv.getHolder();
            if (configManager.isDisableCreative() && player.getGameMode() == GameMode.CREATIVE) {
                e.setCancelled(true);
                player.closeInventory();
                ChatUtil.sendMessage(player, configManager.getMsgProtectDisableCreative());
                return;
            }
            if (menuManager.isTransitioning(player.getUniqueId())) {
                e.setCancelled(true);
                return;
            }

            int rawSlot = e.getRawSlot();
            boolean isTopInv = rawSlot >= 0 && rawSlot < topInv.getSize();

            if (isTopInv && holder.getActionSlots().containsKey(rawSlot)) {
                e.setCancelled(true);
                String action = holder.getActionSlots().get(rawSlot);

                if (!clickCooldowns.tryAcquire(player.getUniqueId(), configManager.getSwitchCooldownMs())) {
                    return;
                }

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
                    openPlayerSearch(player, holder, topInv);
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
        if (!(e.getWhoClicked() instanceof Player))
            return;
        Player player = (Player) e.getWhoClicked();
        Inventory topInv = e.getView().getTopInventory();

        if (topInv.getHolder() instanceof SelectorHolder) {
            e.setCancelled(true);
            return;
        }

        if (topInv.getHolder() instanceof EnderChestHolder) {
            EnderChestHolder holder = (EnderChestHolder) topInv.getHolder();
            if (configManager.isDisableCreative() && player.getGameMode() == GameMode.CREATIVE) {
                e.setCancelled(true);
                player.closeInventory();
                ChatUtil.sendMessage(player, configManager.getMsgProtectDisableCreative());
                return;
            }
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
        // Closing a menu cancels a pending chat search prompt. The chat prompt itself closes the
        // menu before arming, so this never drops a freshly armed session.
        if (chatSearchManager != null && e.getPlayer() instanceof Player) {
            chatSearchManager.clearPending(((Player) e.getPlayer()).getUniqueId());
        }
        Inventory topInv = e.getInventory();
        if (topInv.getHolder() instanceof EnderChestHolder) {
            EnderChestHolder holder = (EnderChestHolder) topInv.getHolder();
            if (e.getPlayer() instanceof Player) {
                Player player = (Player) e.getPlayer();
                menuManager.setMenuClosed(player.getUniqueId());
                menuManager.clearTransitioning(player.getUniqueId());
                if (!menuManager.isPageSwitching(player.getUniqueId())) {
                    menuManager.playCSound(player, configManager.getSoundClose());
                }
            }

            if (topInv.getViewers().size() <= 1) {
                menuManager.saveChestIfActive(holder, topInv);
            }
        } else if (topInv.getHolder() instanceof SelectorHolder) {
            if (e.getPlayer() instanceof Player) {
                Player player = (Player) e.getPlayer();
                menuManager.setMenuClosed(player.getUniqueId());
                menuManager.clearTransitioning(player.getUniqueId());
            }
        }
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent e) {
        Player player = e.getPlayer();
        UUID uuid = player.getUniqueId();
        Inventory topInv = player.getOpenInventory().getTopInventory();
        if (topInv.getHolder() instanceof EnderChestHolder && topInv.getViewers().size() <= 1) {
            menuManager.saveChestIfActive((EnderChestHolder) topInv.getHolder(), topInv);
        }
        clickCooldowns.clear(uuid);
        // Permissions may change while the player is offline - never serve a stale snapshot
        menuManager.invalidatePermissions(uuid);
        menuManager.clearPlayerState(uuid);
    }

    /**
     * Starts the player search: the sign editor on servers with the 1.20+ sign API, the chat
     * prompt on older ones. {@code settings.search-mode} can force the chat prompt everywhere.
     */
    private void openPlayerSearch(Player player, EnderChestHolder holder, Inventory topInv) {
        boolean useSign = configManager.getSearchMode() == ConfigManager.SearchMode.CHAT_AND_SIGN
                && signSearchManager != null
                && SignCompat.supportsSignSides();
        if (useSign) {
            signSearchManager.openSearchSign(player, holder, topInv);
            return;
        }
        if (chatSearchManager != null) {
            chatSearchManager.arm(player, holder, topInv);
        }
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
        // A right-click fires once per hand: without this guard a player holding an item in the
        // off-hand opens the menu twice and burns the open cooldown.
        if (e.getHand() != EquipmentSlot.HAND) {
            return;
        }
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getClickedBlock() == null
                || e.getClickedBlock().getType() != Material.ENDER_CHEST) {
            return;
        }
        if (!configManager.isListenToBlock()) {
            return;
        }
        // Respect other plugins (protection/region/shop plugins) that already denied the click
        if (e.useInteractedBlock() == Event.Result.DENY) {
            return;
        }

        Player player = e.getPlayer();

        if (player.getOpenInventory().getTopInventory().getHolder() instanceof EnderChestHolder ||
                player.getOpenInventory().getTopInventory().getHolder() instanceof SelectorHolder) {
            return;
        }

        if (configManager.isDisableCreative() && player.getGameMode() == GameMode.CREATIVE) {
            e.setCancelled(true);
            ChatUtil.sendMessage(player, configManager.getMsgProtectDisableCreative());
            return;
        }
        if (!menuManager.checkAndSetOpenCooldown(player)) {
            e.setCancelled(true);
            return;
        }

        e.setCancelled(true);
        menuManager.openSelector(player, player.getUniqueId(), player.getName(), 0);
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onCommandWhileOpen(PlayerCommandPreprocessEvent e) {
        if (!configManager.isDisableCommands()) return;
        Player player = e.getPlayer();
        if (menuManager.hasOpenMenu(player.getUniqueId())) {
            e.setCancelled(true);
            ChatUtil.sendMessage(player, configManager.getMsgProtectDisableCommands());
        }
    }

    @SuppressWarnings("deprecation")
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onAsyncChat(AsyncPlayerChatEvent e) {
        if (!configManager.isDisableChat()) return;
        Player player = e.getPlayer();
        if (menuManager.hasOpenMenu(player.getUniqueId())) {
            e.setCancelled(true);
            // Chat events are async - hop to the player's thread (Folia: their region)
            SchedulerUtil.runForEntity(plugin, player, () -> {
                if (player.isOnline()) {
                    ChatUtil.sendMessage(player, configManager.getMsgProtectDisableChat());
                }
            }, null);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerMove(PlayerMoveEvent e) {
        if (!configManager.isDisableWalking()) return;
        // PlayerTeleportEvent extends PlayerMoveEvent - a teleport is never "walking"
        if (e instanceof PlayerTeleportEvent) return;

        Player player = e.getPlayer();
        if (!menuManager.hasOpenMenu(player.getUniqueId())) return;

        if (!isWalking(player, e.getFrom(), e.getTo())) return;

        player.closeInventory();
        ChatUtil.sendMessage(player, configManager.getMsgProtectDisableWalking());
    }

    /**
     * Decides whether a move event was caused by the player actually walking.
     *
     * <p>Vanilla already ignores movement input while a container GUI is open, so the only way to
     * walk around with an open menu is a client modification ("Inventory Move" and similar). This
     * option is meant to catch exactly that - not to freeze players who are pushed around,
     * knocked back, gliding with an elytra or simply falling down.</p>
     *
     * <p>Movements that are <b>not</b> treated as walking:</p>
     * <ul>
     *   <li>vertical only movement (falling, jumping in place, elevators, bubble columns),</li>
     *   <li>elytra gliding and riding a vehicle/entity,</li>
     *   <li>movement while the server applies an external velocity to the player (knockback,
     *       explosion, piston, another entity pushing the player),</li>
     *   <li>tiny corrections below {@link #WALK_MIN_HORIZONTAL_DELTA_SQ} blocks.</li>
     * </ul>
     */
    private boolean isWalking(Player player, Location from, Location to) {
        if (to == null) return false;

        double deltaX = to.getX() - from.getX();
        double deltaZ = to.getZ() - from.getZ();
        if (deltaX * deltaX + deltaZ * deltaZ < WALK_MIN_HORIZONTAL_DELTA_SQ) {
            // No horizontal progress: falling, jumping in place or sub-pixel packet noise
            return false;
        }
        if (player.isGliding() || player.getVehicle() != null) {
            // Elytra flight and boats/minecarts/horses keep moving without player input
            return false;
        }

        Vector velocity = player.getVelocity();
        double horizontalVelocitySq = velocity.getX() * velocity.getX() + velocity.getZ() * velocity.getZ();
        if (horizontalVelocitySq > EXTERNAL_FORCE_VELOCITY_SQ) {
            // Server driven movement: knockback, explosion, piston or a push from another entity
            return false;
        }
        return true;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGameModeChange(PlayerGameModeChangeEvent e) {
        if (!configManager.isDisableCreative() || e.getNewGameMode() != GameMode.CREATIVE) return;
        Player player = e.getPlayer();
        if (menuManager.hasOpenMenu(player.getUniqueId())) {
            SchedulerUtil.runForEntity(plugin, player, () -> {
                if (player.isOnline() && player.getGameMode() == GameMode.CREATIVE
                        && menuManager.hasOpenMenu(player.getUniqueId())) {
                    player.closeInventory();
                    ChatUtil.sendMessage(player, configManager.getMsgProtectDisableCreative());
                }
            }, null);
        }
    }
}
