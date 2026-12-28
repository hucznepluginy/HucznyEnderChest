package hukalan.hucznyEnderChest.search;

import hukalan.hucznyEnderChest.config.ConfigManager;
import hukalan.hucznyEnderChest.config.EnderChestConfig;
import hukalan.hucznyEnderChest.database.DatabaseManager;
import hukalan.hucznyEnderChest.gui.EnderChestHolder;
import hukalan.hucznyEnderChest.gui.MenuManager;
import hukalan.hucznyEnderChest.util.ChatUtil;
import hukalan.hucznyEnderChest.util.SchedulerHandle;
import hukalan.hucznyEnderChest.util.SchedulerUtil;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

public class SearchService {

    private static final int BATCH_SIZE = 50;

    private final Plugin plugin;
    private final ConfigManager configManager;
    private final DatabaseManager databaseManager;
    private final MenuManager menuManager;

    public SearchService(Plugin plugin, ConfigManager configManager, DatabaseManager databaseManager, MenuManager menuManager) {
        this.plugin = plugin;
        this.configManager = configManager;
        this.databaseManager = databaseManager;
        this.menuManager = menuManager;
    }

    public static final class PlayerSearchResult {

        private final UUID uuid;
        private final String playerName;
        private final List<ItemMatcher.ItemMatch> matches;

        public PlayerSearchResult(UUID uuid, String playerName, List<ItemMatcher.ItemMatch> matches) {
            this.uuid = uuid;
            this.playerName = playerName;
            this.matches = matches;
        }

        public UUID uuid() {
            return uuid;
        }

        public String playerName() {
            return playerName;
        }

        public List<ItemMatcher.ItemMatch> matches() {
            return matches;
        }

        @Override
        public boolean equals(Object o) {
            if (this == o) return true;
            if (!(o instanceof PlayerSearchResult)) return false;
            PlayerSearchResult other = (PlayerSearchResult) o;
            return Objects.equals(uuid, other.uuid)
                    && Objects.equals(playerName, other.playerName)
                    && Objects.equals(matches, other.matches);
        }

        @Override
        public int hashCode() {
            return Objects.hash(uuid, playerName, matches);
        }

        @Override
        public String toString() {
            return "PlayerSearchResult[uuid=" + uuid + ", playerName=" + playerName
                    + ", matches=" + matches + "]";
        }
    }

    /**
     * Searches accessible enderchests of targetUuid (used by Sign search GUI).
     * Never checks inside Shulker Boxes.
     */
    public void executePlayerSearch(Player searcher, UUID targetUuid, String targetName,
                                    boolean unlockMode, Map<String, Boolean> cachedPerms, String phrase) {
        if (!databaseManager.isFunctional()) {
            ChatUtil.sendMessage(searcher, configManager.getMsgDatabaseNotLoaded());
            return;
        }

        ItemMatcher.SearchCriteria criteria = ItemMatcher.SearchCriteria.fromPhrase(phrase, false, false);

        // Snapshot currently open inventories & accessible chest configs on main thread
        Map<Integer, EnderChestConfig> chestConfigsSnapshot = new LinkedHashMap<>(configManager.getChestConfigs());
        Map<Integer, ItemStack[]> liveChests = new HashMap<>();
        Set<Integer> allowedChestIds = new LinkedHashSet<>();

        for (Map.Entry<Integer, EnderChestConfig> entry : chestConfigsSnapshot.entrySet()) {
            int chestId = entry.getKey();
            EnderChestConfig cfg = entry.getValue();
            boolean hasAccess = unlockMode || menuManager.hasLiveOrCachedPermission(targetUuid, cachedPerms, cfg.getPermissionNode());
            if (!hasAccess) continue;

            allowedChestIds.add(chestId);
            Inventory activeInv = menuManager.getActiveInventory(targetUuid, chestId);
            if (activeInv != null && activeInv.getHolder() instanceof EnderChestHolder) {
                EnderChestHolder holder = (EnderChestHolder) activeInv.getHolder();
                liveChests.put(chestId, EnderChestHolder.snapshotContents(holder, activeInv));
            }
        }

        CompletableFuture<Void> pendingForPlayer = menuManager.getPendingSavesForPlayer(targetUuid);
        Runnable asyncTask = () -> {
            List<ItemMatcher.ItemMatch> matches = new ArrayList<>();
            try {
                Map<Integer, ItemStack[]> dbChests = databaseManager.loadAllChests(targetUuid);
                for (int chestId : allowedChestIds) {
                    ItemStack[] contents = liveChests.containsKey(chestId)
                            ? liveChests.get(chestId)
                            : dbChests.get(chestId);
                    if (contents != null) {
                        EnderChestConfig cfg = chestConfigsSnapshot.get(chestId);
                        matches.addAll(ItemMatcher.scanChest(chestId, cfg, targetName, contents, criteria));
                    }
                }
            } catch (Exception e) {
                SchedulerUtil.runForEntity(plugin, searcher, () -> {
                    if (searcher.isOnline()) {
                        ChatUtil.sendMessage(searcher, configManager.getMsgDatabaseNotLoaded());
                    }
                }, null);
                return;
            }

            SchedulerUtil.runForEntity(plugin, searcher, () -> {
                if (!searcher.isOnline()) return;
                if (matches.isEmpty()) {
                    ChatUtil.sendMessage(searcher, configManager.getMsgSearchPlayerNotFound());
                    return;
                }

                ChatUtil.sendMessage(searcher, configManager.getMsgSearchPlayerSuccessTitle());
                String rowTemplate = configManager.getMsgSearchPlayerSuccessResults();
                for (ItemMatcher.ItemMatch match : matches) {
                    ChatUtil.sendMessage(searcher, ItemMatcher.applyMatchPlaceholders(rowTemplate, match));
                }
                ChatUtil.sendMessage(searcher, configManager.getMsgSearchPlayerSuccessFooter());
            }, null);
        };

        if (pendingForPlayer == null || pendingForPlayer.isDone()) {
            SchedulerUtil.runAsync(plugin, asyncTask);
        } else {
            pendingForPlayer.whenComplete((v, err) -> SchedulerUtil.runAsync(plugin, asyncTask));
        }
    }

    /**
     * Asynchronously searches all players' enderchests across the database and live inventories.
     * Shows a BossBar with progress if the search takes longer than 250ms.
     */
    public void executeAdminSearch(CommandSender sender, ItemMatcher.SearchCriteria criteria) {
        if (!databaseManager.isFunctional()) {
            ChatUtil.sendMessage(sender, configManager.getMsgDatabaseNotLoaded());
            return;
        }

        // Snapshot open inventories and config on main thread
        Map<Integer, EnderChestConfig> chestConfigsSnapshot = new LinkedHashMap<>(configManager.getChestConfigs());
        Map<UUID, Map<Integer, ItemStack[]>> liveByPlayer = new HashMap<>();
        Map<UUID, String> liveOwnerNames = new HashMap<>();

        for (Inventory inv : menuManager.getActiveInventories().values()) {
            if (inv.getHolder() instanceof EnderChestHolder) {
                EnderChestHolder holder = (EnderChestHolder) inv.getHolder();
                UUID owner = holder.getOwnerUuid();
                liveByPlayer.computeIfAbsent(owner, k -> new HashMap<>())
                        .put(holder.getChestId(), EnderChestHolder.snapshotContents(holder, inv));
                if (holder.getOwnerName() != null) {
                    liveOwnerNames.putIfAbsent(owner, holder.getOwnerName());
                }
            }
        }

        final long startMs = System.currentTimeMillis();
        final AtomicBoolean finished = new AtomicBoolean(false);
        final AtomicInteger searchedCount = new AtomicInteger(0);
        final AtomicInteger totalCount = new AtomicInteger(0);

        final BossBar[] bossBarHolder = new BossBar[1];
        final SchedulerHandle[] bossBarTask = new SchedulerHandle[1];

        if (sender instanceof Player) {
            Player adminPlayer = (Player) sender;
            BarColor color = parseBarColor(configManager.getSearchBossBarColor());
            BarStyle style = parseBarStyle(configManager.getSearchBossBarType());
            // Entity timer: boss bars belong to the player, so they must be updated from the
            // region that owns that player.
            bossBarTask[0] = SchedulerUtil.runForEntityTimer(plugin, adminPlayer, () -> {
                if (finished.get() || !adminPlayer.isOnline() || !plugin.isEnabled()) {
                    cleanupBossBar(bossBarHolder[0], bossBarTask[0]);
                    return;
                }
                int total = totalCount.get();
                int done = searchedCount.get();
                if (bossBarHolder[0] == null) {
                    bossBarHolder[0] = Bukkit.createBossBar("", color, style);
                    bossBarHolder[0].addPlayer(adminPlayer);
                }
                updateBossBar(bossBarHolder[0], done, total, startMs);
            }, null, 5L, 2L); // Only appears if search takes >250ms, then updates every 100ms
        }

        SchedulerUtil.runAsync(plugin, () -> {
            List<PlayerSearchResult> allResults = new ArrayList<>();
            boolean dbError = false;

            try {
                menuManager.awaitPendingSaves();

                Map<UUID, String> playerNames = databaseManager.loadAllPlayerNames();
                playerNames.putAll(liveOwnerNames);

                Set<UUID> allOwners = databaseManager.getAllChestOwnerUuids();
                allOwners.addAll(liveByPlayer.keySet());

                List<UUID> ownerList = new ArrayList<>(allOwners);
                totalCount.set(ownerList.size());

                for (int offset = 0; offset < ownerList.size(); offset += BATCH_SIZE) {
                    if (!plugin.isEnabled()) break;
                    int end = Math.min(offset + BATCH_SIZE, ownerList.size());
                    List<UUID> batch = ownerList.subList(offset, end);

                    Map<UUID, Map<Integer, ItemStack[]>> batchChests = databaseManager.loadChestsForBatch(batch);

                    for (UUID ownerUuid : batch) {
                        String ownerName = resolveOwnerName(ownerUuid, playerNames);
                        Map<Integer, ItemStack[]> mergedChests = new TreeMap<>();

                        Map<Integer, ItemStack[]> dbMap = batchChests.get(ownerUuid);
                        if (dbMap != null) mergedChests.putAll(dbMap);

                        Map<Integer, ItemStack[]> liveMap = liveByPlayer.get(ownerUuid);
                        if (liveMap != null) mergedChests.putAll(liveMap);

                        List<ItemMatcher.ItemMatch> playerMatches = new ArrayList<>();
                        for (Map.Entry<Integer, ItemStack[]> chestEntry : mergedChests.entrySet()) {
                            int chestId = chestEntry.getKey();
                            EnderChestConfig cfg = chestConfigsSnapshot.get(chestId);
                            playerMatches.addAll(ItemMatcher.scanChest(chestId, cfg, ownerName, chestEntry.getValue(), criteria));
                        }

                        if (!playerMatches.isEmpty()) {
                            allResults.add(new PlayerSearchResult(ownerUuid, ownerName, playerMatches));
                        }
                        searchedCount.incrementAndGet();
                    }
                }
            } catch (Exception e) {
                dbError = true;
                plugin.getLogger().severe("Error during global enderchest search: " + e.getMessage());
            } finally {
                finished.set(true);
            }

            final boolean hadError = dbError;
            SchedulerUtil.runForSender(sender, plugin, () -> {
                cleanupBossBar(bossBarHolder[0], bossBarTask[0]);

                if (sender instanceof Player && !((Player) sender).isOnline()) return;

                if (hadError) {
                    ChatUtil.sendMessage(sender, configManager.getMsgDatabaseNotLoaded());
                    return;
                }

                if (allResults.isEmpty()) {
                    ChatUtil.sendMessage(sender, configManager.getMsgSearchAdminNotFound());
                    return;
                }

                ChatUtil.sendMessage(sender, configManager.getMsgSearchAdminSuccessTitle());

                String pattern = configManager.getMsgSearchAdminPerPlayerPattern();
                String rowTemplate = configManager.getMsgSearchAdminPerPlayerResults();

                for (PlayerSearchResult res : allResults) {
                    StringBuilder rows = new StringBuilder();
                    for (ItemMatcher.ItemMatch match : res.matches()) {
                        rows.append(ItemMatcher.applyMatchPlaceholders(rowTemplate, match));
                    }
                    String joinedRows = rows.toString();
                    if (joinedRows.endsWith("\n")) {
                        joinedRows = joinedRows.substring(0, joinedRows.length() - 1);
                    }
                    String formattedPlayer = pattern
                            .replace("%player%", res.playerName())
                            .replace("%results%", joinedRows);
                    ChatUtil.sendMessage(sender, formattedPlayer);
                }

                ChatUtil.sendMessage(sender, configManager.getMsgSearchAdminSuccessFooter());
            });
        });
    }

    private String resolveOwnerName(UUID uuid, Map<UUID, String> playerNames) {
        String name = playerNames.get(uuid);
        if (name != null && !name.isEmpty()) return name;
        Player online = Bukkit.getPlayer(uuid);
        if (online != null) return online.getName();
        OfflinePlayer offline = Bukkit.getOfflinePlayer(uuid);
        if (offline.getName() != null) return offline.getName();
        return uuid.toString().substring(0, 8);
    }

    private void updateBossBar(BossBar bar, int searched, int total, long startMs) {
        int pct = total <= 0 ? 100 : Math.min(100, (int) Math.round((searched * 100.0) / total));
        double fraction = total <= 0 ? 1.0 : Math.max(0.0, Math.min(1.0, searched / (double) total));

        String valueCfg = configManager.getSearchBossBarValue();
        if (valueCfg != null && !valueCfg.contains("%progress_percentage%")) {
            try {
                double parsed = Double.parseDouble(valueCfg);
                fraction = parsed > 1.0 ? Math.min(1.0, parsed / 100.0) : Math.max(0.0, parsed);
            } catch (NumberFormatException ignored) {}
        }

        double elapsedSec = (System.currentTimeMillis() - startMs) / 1000.0;
        String timeElapsed = String.format(Locale.US, "%.1fs", elapsedSec);

        String title = configManager.getSearchBossBarText()
                .replace("%time_elapsed%", timeElapsed)
                .replace("%progress_searched%", String.valueOf(searched))
                .replace("%progress_total%", String.valueOf(total))
                .replace("%progress_percentage%", String.valueOf(pct));

        bar.setProgress(fraction);
        bar.setTitle(ChatUtil.color(title));
    }

    private static void cleanupBossBar(BossBar bar, SchedulerHandle task) {
        if (task != null) {
            try { task.cancel(); } catch (Exception ignored) {}
        }
        if (bar != null) {
            try { bar.removeAll(); } catch (Exception ignored) {}
        }
    }

    private static BarColor parseBarColor(String raw) {
        if (raw == null) return BarColor.YELLOW;
        try {
            return BarColor.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return BarColor.YELLOW;
        }
    }

    private static BarStyle parseBarStyle(String raw) {
        if (raw == null) return BarStyle.SOLID;
        String upper = raw.trim().toUpperCase(Locale.ROOT);
        if ("PROGRESS".equals(upper)) return BarStyle.SOLID;
        try {
            return BarStyle.valueOf(upper);
        } catch (IllegalArgumentException e) {
            return BarStyle.SOLID;
        }
    }
}
