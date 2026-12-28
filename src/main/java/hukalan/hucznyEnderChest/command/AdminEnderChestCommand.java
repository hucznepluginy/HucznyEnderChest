package hukalan.hucznyEnderChest.command;

import hukalan.hucznyEnderChest.Main;
import hukalan.hucznyEnderChest.config.ConfigManager;
import hukalan.hucznyEnderChest.config.EnderChestConfig;
import hukalan.hucznyEnderChest.database.DatabaseType;
import hukalan.hucznyEnderChest.search.ItemMatcher;
import hukalan.hucznyEnderChest.search.SearchService;
import hukalan.hucznyEnderChest.util.ChatUtil;
import hukalan.hucznyEnderChest.util.PlayerResolver;
import hukalan.hucznyEnderChest.util.SchedulerUtil;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public class AdminEnderChestCommand implements CommandExecutor, TabCompleter {

    private final Main plugin;
    private final ConfigManager configManager;
    private final SearchService searchService;

    private static final List<String> DB_SOURCE_TYPES =
            Collections.unmodifiableList(Arrays.asList("H2", "MySQL", "SQLite", "Vanilla"));
    private static final List<String> DB_TARGET_TYPES =
            Collections.unmodifiableList(Arrays.asList("H2", "MySQL", "SQLite"));

    public AdminEnderChestCommand(Main plugin, ConfigManager configManager, SearchService searchService) {
        this.plugin = plugin;
        this.configManager = configManager;
        this.searchService = searchService;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command cmd, @NotNull String label, @NotNull String[] args) {
        if (sender instanceof Player && !((Player) sender).hasPermission("hucznyenderchest.admin")) {
            ChatUtil.sendMessage(sender, configManager.getMsgCantUseCommands());
            return true;
        }

        String cmdHelp = configManager.getCmdHelp();
        String cmdReload = configManager.getCmdReload();
        String cmdMigration = configManager.getCmdMigration();
        String cmdSearch = configManager.getCmdSearch();
        String cmdClear = configManager.getCmdClear();

        if (args.length == 0 || args[0].equalsIgnoreCase(cmdHelp) || args[0].equalsIgnoreCase("help")) {
            ChatUtil.sendMessages(sender, configManager.getMsgHelp());
            return true;
        }

        if (args[0].equalsIgnoreCase(cmdReload) || args[0].equalsIgnoreCase("reload")) {
            int warnings = plugin.reloadPluginConfig();
            String warningsMsg = configManager.getMsgReloadWarnings();
            if (warnings > 0 && warningsMsg != null && !warningsMsg.isEmpty()) {
                // Never send "reloaded successfully" together with warnings - pick one message
                ChatUtil.sendMessage(sender, warningsMsg.replace("%warnings%", String.valueOf(warnings)));
            } else {
                ChatUtil.sendMessage(sender, configManager.getMsgReload());
            }
            return true;
        }

        if (args[0].equalsIgnoreCase(cmdSearch) || args[0].equalsIgnoreCase("search")) {
            handleSearchCommand(sender, label, args);
            return true;
        }

        if (args[0].equalsIgnoreCase(cmdClear) || args[0].equalsIgnoreCase("clear")) {
            handleClearCommand(sender, args);
            return true;
        }

        if (args[0].equalsIgnoreCase(cmdMigration) || args[0].equalsIgnoreCase("migration")) {
            if (args.length < 3) {
                ChatUtil.sendMessage(sender, configManager.getMsgMigrationUsage());
                return true;
            }

            String fromStr = args[1];
            String toStr = args[2];
            DatabaseType from = DatabaseType.fromString(fromStr);
            DatabaseType to = DatabaseType.fromString(toStr);

            if (from == null) {
                ChatUtil.sendMessage(sender, configManager.getMsgMigrationUnknown().replace("{arg}", fromStr));
                return true;
            }

            if (to == null) {
                ChatUtil.sendMessage(sender, configManager.getMsgMigrationUnknown().replace("{arg}", toStr));
                return true;
            }

            if (to == DatabaseType.VANILLA) {
                ChatUtil.sendMessage(sender, configManager.getMsgMigrationTypeOnlyFrom());
                return true;
            }

            if (from == to) {
                ChatUtil.sendMessage(sender, configManager.getMsgMigrationSameDatabases());
                return true;
            }

            int firstChestId = configManager.getFirstChestId();
            EnderChestConfig firstCfg = configManager.getChestConfig(firstChestId);
            int targetRows = firstCfg != null ? firstCfg.getSize() : 3;

            plugin.getDatabaseManager().migrate(from, to, firstChestId, targetRows, (result) -> {
                // The database layer calls back on the global thread - hop to the sender's thread
                // so console/player messages are sent safely on Folia as well.
                SchedulerUtil.runForSender(sender, plugin, () -> {
                    if (!result.success()) {
                        ChatUtil.sendMessage(sender, configManager.getMsgMigrationFailed());
                        return;
                    }

                    if (result.sourceWasEmpty()) {
                        // A migration replaces the migrated players' data, but an empty source
                        // still leaves the destination untouched
                        ChatUtil.sendMessage(sender, configManager.getMsgMigrationNothingToMigrate()
                                .replace("%previous%", from.name())
                                .replace("%new%", to.name()));
                        return;
                    }

                    String msg = configManager.getMsgMigrationSuccess()
                            .replace("%previous%", from.name())
                            .replace("%new%", to.name())
                            .replace("%players%", String.valueOf(result.migratedPlayers()));
                    ChatUtil.sendMessage(sender, msg);
                });
            });
            return true;
        }

        ChatUtil.sendMessage(sender, configManager.getMsgUnknownArgument());
        return true;
    }

    private void handleSearchCommand(CommandSender sender, String label, String[] args) {
        boolean strict = false;
        boolean seeInsideShulker = false;
        String strictFlag = configManager.getCmdSearchStrict();
        String shulkerFlag = configManager.getCmdSearchShulker();
        List<String> queryParts = new ArrayList<>();

        for (int i = 1; i < args.length; i++) {
            String token = args[i];
            if (token.equalsIgnoreCase(strictFlag) || token.equalsIgnoreCase("-strict")) {
                strict = true;
            } else if (token.equalsIgnoreCase(shulkerFlag) || token.equalsIgnoreCase("-seeinsideshulker")) {
                seeInsideShulker = true;
            } else {
                queryParts.add(token);
            }
        }

        ItemMatcher.SearchCriteria criteria;
        if (queryParts.isEmpty()) {
            if (sender instanceof Player) {
                Player player = (Player) sender;
                ItemStack hand = player.getInventory().getItemInMainHand();
                if (hand == null || hand.getType() == Material.AIR) {
                    ChatUtil.sendMessage(sender, configManager.getMsgSearchAdminUsage());
                    return;
                }
                criteria = ItemMatcher.SearchCriteria.fromHandItem(hand, strict, seeInsideShulker);
            } else {
                ChatUtil.sendMessage(sender, configManager.getMsgSearchAdminUsage());
                return;
            }
        } else {
            String phrase = String.join(" ", queryParts);
            criteria = ItemMatcher.SearchCriteria.fromPhrase(phrase, strict, seeInsideShulker);
        }

        searchService.executeAdminSearch(sender, criteria);
    }

    private void handleClearCommand(CommandSender sender, String[] args) {
        if (args.length < 2) {
            ChatUtil.sendMessage(sender, configManager.getMsgClearUsage());
            return;
        }

        if (!plugin.getDatabaseManager().isFunctional()) {
            ChatUtil.sendMessage(sender, configManager.getMsgDatabaseNotLoaded());
            return;
        }

        String target = args[1];
        if ("*".equals(target)) {
            if (sender instanceof Player) {
                ChatUtil.sendMessage(sender, configManager.getMsgClearOnlyConsole());
                return;
            }
            plugin.getMenuManager().clearAllLiveInventories();
            SchedulerUtil.runAsync(plugin, () -> {
                try {
                    plugin.getDatabaseManager().clearAllPlayers();
                    SchedulerUtil.runForSender(sender, plugin, () ->
                            ChatUtil.sendMessage(sender, configManager.getMsgClearSuccessAll()));
                } catch (Exception e) {
                    plugin.getLogger().severe("Failed to clear all players' enderchests: " + e.getMessage());
                    SchedulerUtil.runForSender(sender, plugin, () -> sendClearFailed(sender));
                }
            });
            return;
        }

        Player onlineTarget = Bukkit.getPlayer(target);
        if (onlineTarget != null) {
            UUID targetUuid = onlineTarget.getUniqueId();
            String resolvedName = onlineTarget.getName();
            clearResolvedPlayer(sender, targetUuid, resolvedName);
            return;
        }

        SchedulerUtil.runAsync(plugin, () -> {
            PlayerResolver.ResolvedPlayer resolved =
                    PlayerResolver.resolve(target, plugin.getDatabaseManager());

            if (resolved == null) {
                SchedulerUtil.runForSender(sender, plugin, () ->
                        ChatUtil.sendMessage(sender, configManager.getMsgUnknownPlayer()));
                return;
            }

            SchedulerUtil.runForSender(sender, plugin, () -> clearResolvedPlayer(sender, resolved.uuid(), resolved.name()));
        });
    }

    private void clearResolvedPlayer(CommandSender sender, UUID targetUuid, String resolvedName) {
        plugin.getMenuManager().clearLiveInventoriesForPlayer(targetUuid);
        SchedulerUtil.runAsync(plugin, () -> {
            try {
                plugin.getDatabaseManager().clearPlayer(targetUuid);
                SchedulerUtil.runForSender(sender, plugin, () ->
                        ChatUtil.sendMessage(sender, configManager.getMsgClearSuccess().replace("{player}", resolvedName)));
            } catch (Exception e) {
                plugin.getLogger().severe("Failed to clear enderchests for " + resolvedName + ": " + e.getMessage());
                SchedulerUtil.runForSender(sender, plugin, () -> sendClearFailed(sender));
            }
        });
    }

    private void sendClearFailed(CommandSender sender) {
        String failedMsg = configManager.getMsgClearFailed();
        if (failedMsg != null && !failedMsg.isEmpty()) {
            ChatUtil.sendMessage(sender, failedMsg);
        }
    }

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command cmd, @NotNull String label, @NotNull String[] args) {
        if (sender instanceof Player && !((Player) sender).hasPermission("hucznyenderchest.admin")) {
            return Collections.emptyList();
        }

        String cmdHelp = configManager.getCmdHelp();
        String cmdReload = configManager.getCmdReload();
        String cmdMigration = configManager.getCmdMigration();
        String cmdSearch = configManager.getCmdSearch();
        String cmdClear = configManager.getCmdClear();
        List<String> subCommands = Collections.unmodifiableList(
                Arrays.asList(cmdHelp, cmdMigration, cmdSearch, cmdReload, cmdClear));

        if (args.length == 1) {
            List<String> matches = new ArrayList<>();
            String prefix = args[0].toLowerCase(Locale.ROOT);
            for (String sub : subCommands) {
                if (sub.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                    matches.add(sub);
                }
            }
            return matches;
        }

        if (args.length >= 2 && (args[0].equalsIgnoreCase(cmdSearch) || args[0].equalsIgnoreCase("search"))) {
            String strictFlag = configManager.getCmdSearchStrict();
            String shulkerFlag = configManager.getCmdSearchShulker();
            boolean hasStrict = false;
            boolean hasShulker = false;
            for (int i = 1; i < args.length - 1; i++) {
                if (args[i].equalsIgnoreCase(strictFlag) || args[i].equalsIgnoreCase("-strict")) hasStrict = true;
                if (args[i].equalsIgnoreCase(shulkerFlag) || args[i].equalsIgnoreCase("-seeinsideshulker")) hasShulker = true;
            }

            List<String> matches = new ArrayList<>();
            String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
            if (!hasStrict && strictFlag.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                matches.add(strictFlag);
            }
            if (!hasShulker && shulkerFlag.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                matches.add(shulkerFlag);
            }
            if (!prefix.startsWith("-")) {
                for (Material mat : Material.values()) {
                    if (!mat.isLegacy() && mat.isItem() && mat != Material.AIR) {
                        String key = mat.getKey().getKey();
                        if (key.startsWith(prefix)) {
                            matches.add(key);
                            if (matches.size() >= 25) break;
                        }
                    }
                }
            }
            return matches;
        }

        if (args.length == 2 && (args[0].equalsIgnoreCase(cmdClear) || args[0].equalsIgnoreCase("clear"))) {
            List<String> matches = new ArrayList<>();
            String prefix = args[1].toLowerCase(Locale.ROOT);
            if (!(sender instanceof Player) && "*".startsWith(prefix)) {
                matches.add("*");
            }
            for (Player p : Bukkit.getOnlinePlayers()) {
                if (p.getName().toLowerCase(Locale.ROOT).startsWith(prefix)) {
                    matches.add(p.getName());
                }
            }
            return matches;
        }

        if (args.length == 2 && (args[0].equalsIgnoreCase(cmdMigration) || args[0].equalsIgnoreCase("migration"))) {
            List<String> matches = new ArrayList<>();
            String prefix = args[1].toLowerCase(Locale.ROOT);
            for (String db : DB_SOURCE_TYPES) {
                if (db.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                    matches.add(db);
                }
            }
            return matches;
        }

        if (args.length == 3 && (args[0].equalsIgnoreCase(cmdMigration) || args[0].equalsIgnoreCase("migration"))) {
            List<String> matches = new ArrayList<>();
            String fromArg = args[1];
            String prefix = args[2].toLowerCase(Locale.ROOT);
            for (String db : DB_TARGET_TYPES) {
                if (!db.equalsIgnoreCase(fromArg) && db.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                    matches.add(db);
                }
            }
            return matches;
        }

        return Collections.emptyList();
    }
}
