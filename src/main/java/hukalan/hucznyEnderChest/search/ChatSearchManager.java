package hukalan.hucznyEnderChest.search;

import hukalan.hucznyEnderChest.config.ConfigManager;
import hukalan.hucznyEnderChest.gui.EnderChestHolder;
import hukalan.hucznyEnderChest.gui.MenuManager;
import hukalan.hucznyEnderChest.util.ChatUtil;
import hukalan.hucznyEnderChest.util.SchedulerHandle;
import hukalan.hucznyEnderChest.util.SchedulerUtil;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Chat based player search - the version independent counterpart of {@link SignSearchManager}.
 *
 * <p>Sign editing needs the 1.20+ sign API ({@link hukalan.hucznyEnderChest.util.SignCompat}), so
 * older (1.16 - 1.19) servers - and every server configured with
 * {@code settings.search-mode: "CHAT_ONLY"} - ask for the phrase in chat instead: the player gets a
 * looping title prompt and the next chat message is consumed as the phrase and never reaches the
 * public chat.</p>
 */
public class ChatSearchManager implements Listener {

    /** Same safety timeout as the sign editor (60 seconds). */
    private static final long PROMPT_TIMEOUT_TICKS = 1200L;

    private final Plugin plugin;
    private final ConfigManager configManager;
    private final MenuManager menuManager;
    private final SearchService searchService;

    // Armed from the menu click (player region) and consumed by the async chat event
    private final Map<UUID, ChatSession> pendingSearches = new ConcurrentHashMap<>();

    public ChatSearchManager(Plugin plugin, ConfigManager configManager, MenuManager menuManager, SearchService searchService) {
        this.plugin = plugin;
        this.configManager = configManager;
        this.menuManager = menuManager;
        this.searchService = searchService;
    }

    /**
     * Closes the chest menu and starts asking the player for the search phrase. The next chat
     * message is captured by {@link #onAsyncChat(AsyncPlayerChatEvent)}.
     */
    public void arm(Player player, EnderChestHolder sourceHolder, Inventory sourceInv) {
        // Save chest before closing it to avoid losing unsaved edits or triggering a duplicate save
        menuManager.saveChestBeforeGuiSwitch(player, sourceHolder, sourceInv);
        menuManager.clearTransitioning(player.getUniqueId());
        player.closeInventory();

        UUID playerUuid = player.getUniqueId();
        clearPending(playerUuid);

        ChatSession session = new ChatSession(
                sourceHolder.getOwnerUuid(),
                sourceHolder.getOwnerName(),
                sourceHolder.isUnlockMode(),
                sourceHolder.getCachedPermissions()
        );
        pendingSearches.put(playerUuid, session);

        // The prompt loops while waiting - the stay time doubles as the repeat interval
        int period = Math.max(1, configManager.getMsgSearchPlayerChatStay());
        renderPrompt(player);
        session.promptTask = SchedulerUtil.runForEntityTimer(plugin, player, () -> {
            if (pendingSearches.get(playerUuid) != session || !player.isOnline()) {
                return;
            }
            renderPrompt(player);
        }, null, period, period);

        session.timeoutTask = SchedulerUtil.runForEntityLater(plugin, player, () -> {
            if (pendingSearches.get(playerUuid) != session) {
                return;
            }
            clearPending(playerUuid);
            if (player.isOnline()) {
                resetPrompt(player);
            }
        }, null, PROMPT_TIMEOUT_TICKS);
    }

    /**
     * Consumes the next chat message of a player who is searching. Runs before the
     * {@code protect.disable-chat} guard in {@code EnderChestListener}, so the phrase is taken even
     * when chatting is blocked while a menu is open.
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onAsyncChat(AsyncPlayerChatEvent e) {
        Player player = e.getPlayer();
        UUID playerUuid = player.getUniqueId();
        ChatSession session = pendingSearches.get(playerUuid);
        if (session == null) return;

        // The phrase is consumed - the message never reaches the public chat
        e.setCancelled(true);
        clearPending(playerUuid);

        String phrase = e.getMessage() == null ? "" : e.getMessage().trim();
        if (phrase.isEmpty()) {
            SchedulerUtil.runForEntity(plugin, player, () -> {
                if (player.isOnline()) {
                    resetPrompt(player);
                }
            }, null);
            return;
        }

        // Chat events are async - hop to the player's thread (Folia: their region), the search
        // reads the chests that belong to the player's region.
        SchedulerUtil.runForEntity(plugin, player, () -> {
            if (!player.isOnline()) return;
            resetPrompt(player);
            searchService.executePlayerSearch(
                    player,
                    session.targetUuid,
                    session.targetName,
                    session.unlockMode,
                    session.cachedPermissions,
                    phrase
            );
        }, null);
    }

    /**
     * A command typed instead of a phrase cancels the pending search, so a later chat message is
     * not swallowed silently.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent e) {
        clearPending(e.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent e) {
        clearPending(e.getPlayer().getUniqueId());
    }

    /** Stops every prompt - called on plugin shutdown so no timer outlives the plugin. */
    public void cleanupAll() {
        for (UUID uuid : new ArrayList<>(pendingSearches.keySet())) {
            clearPending(uuid);
        }
    }

    /** Cancels the prompt and its timers of one player. */
    public void clearPending(UUID playerUuid) {
        ChatSession session = pendingSearches.remove(playerUuid);
        if (session == null) return;
        cancel(session.promptTask);
        cancel(session.timeoutTask);
    }

    /** @return {@code true} while the player is expected to type the search phrase in chat */
    public boolean hasPendingSearch(UUID playerUuid) {
        return pendingSearches.containsKey(playerUuid);
    }

    @SuppressWarnings("deprecation")
    private void renderPrompt(Player player) {
        int fadeIn = Math.max(0, configManager.getMsgSearchPlayerChatFadeIn());
        int stay = Math.max(1, configManager.getMsgSearchPlayerChatStay());
        int fadeOut = Math.max(0, configManager.getMsgSearchPlayerChatFadeOut());

        player.sendTitle(
                ChatUtil.color(configManager.getMsgSearchPlayerChatTitle()),
                ChatUtil.color(configManager.getMsgSearchPlayerChatSubtitle()),
                fadeIn, stay, fadeOut
        );

        String actionbar = configManager.getMsgSearchPlayerChatActionbar();
        if (actionbar != null && !actionbar.trim().isEmpty()) {
            sendActionBar(player, ChatUtil.color(actionbar));
        }
    }

    @SuppressWarnings("deprecation")
    private void resetPrompt(Player player) {
        player.resetTitle();
        String actionbar = configManager.getMsgSearchPlayerChatActionbar();
        if (actionbar != null && !actionbar.trim().isEmpty()) {
            sendActionBar(player, "");
        }
    }

    /**
     * Sends an action bar message through the Spigot chat API.
     *
     * <p>{@code Player#sendActionBar(String)} only exists on Paper/Spigot 1.17+ builds, while
     * {@code Player.Spigot#sendMessage(ChatMessageType, BaseComponent...)} works on every server
     * from 1.16 up to Folia, so the plugin keeps a single code path.</p>
     */
    @SuppressWarnings("deprecation")
    private static void sendActionBar(Player player, String message) {
        player.spigot().sendMessage(ChatMessageType.ACTION_BAR, new TextComponent(message));
    }

    private static void cancel(SchedulerHandle handle) {
        if (handle == null) return;
        try {
            handle.cancel();
        } catch (Exception ignored) {
        }
    }

    private static class ChatSession {
        final UUID targetUuid;
        final String targetName;
        final boolean unlockMode;
        final Map<String, Boolean> cachedPermissions;
        SchedulerHandle promptTask;
        SchedulerHandle timeoutTask;

        ChatSession(UUID targetUuid, String targetName, boolean unlockMode, Map<String, Boolean> cachedPermissions) {
            this.targetUuid = targetUuid;
            this.targetName = targetName;
            this.unlockMode = unlockMode;
            this.cachedPermissions = cachedPermissions;
        }
    }
}
