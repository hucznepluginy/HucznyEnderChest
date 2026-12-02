package hukalan.hucznyEnderChest.command;

import hukalan.hucznyEnderChest.Main;
import hukalan.hucznyEnderChest.config.ConfigManager;
import hukalan.hucznyEnderChest.database.DatabaseType;
import hukalan.hucznyEnderChest.search.ItemMatcher;
import hukalan.hucznyEnderChest.search.SearchService;
import hukalan.hucznyEnderChest.util.ChatUtil;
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
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class AdminEnderChestCommand implements CommandExecutor, TabCompleter {

    private final Main plugin;
    private final ConfigManager configManager;
    private final SearchService searchService;

    private static final List<String> DB_TYPES = List.of("H2", "MySQL", "SQLite");

    public AdminEnderChestCommand(Main plugin, ConfigManager configManager, SearchService searchService) {
        this.plugin = plugin;
        this.configManager = configManager;
        this.searchService = searchService;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command cmd, @NotNull String label, @NotNull String[] args) {
        if (sender instanceof Player player && !player.hasPermission("hucznyenderchest.admin")) {
            ChatUtil.sendMessage(sender, configManager.getMsgCantUseCommands());
            return true;
        }

        String cmdHelp = configManager.getCmdHelp();
        String cmdReload = configManager.getCmdReload();
        String cmdMigration = configManager.getCmdMigration();
        String cmdSearch = configManager.getCmdSearch();

        if (args.length == 0 || args[0].equalsIgnoreCase(cmdHelp) || args[0].equalsIgnoreCase("help")) {
            ChatUtil.sendMessages(sender, configManager.getMsgHelp());
            return true;
        }

        if (args[0].equalsIgnoreCase(cmdReload) || args[0].equalsIgnoreCase("reload")) {
            plugin.reloadPluginConfig();
            ChatUtil.sendMessage(sender, configManager.getMsgReload());
            return true;
        }

        if (args[0].equalsIgnoreCase(cmdSearch) || args[0].equalsIgnoreCase("search")) {
            handleSearchCommand(sender, label, args);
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

            if (from == to) {
                ChatUtil.sendMessage(sender, configManager.getMsgMigrationSameDatabases());
                return true;
            }

            plugin.getDatabaseManager().migrate(from, to, (success) -> {
                if (success) {
                    String msg = configManager.getMsgMigrationSuccess()
                            .replace("%previous%", from.name())
                            .replace("%new%", to.name());
                    ChatUtil.sendMessage(sender, msg);
                } else {
                    ChatUtil.sendMessage(sender, configManager.getMsgMigrationFailed());
                }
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
            if (sender instanceof Player player) {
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

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command cmd, @NotNull String label, @NotNull String[] args) {
        if (sender instanceof Player player && !player.hasPermission("hucznyenderchest.admin")) {
            return Collections.emptyList();
        }

        String cmdHelp = configManager.getCmdHelp();
        String cmdReload = configManager.getCmdReload();
        String cmdMigration = configManager.getCmdMigration();
        String cmdSearch = configManager.getCmdSearch();
        List<String> subCommands = List.of(cmdHelp, cmdMigration, cmdSearch, cmdReload);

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

        if (args.length == 2 && (args[0].equalsIgnoreCase(cmdMigration) || args[0].equalsIgnoreCase("migration"))) {
            List<String> matches = new ArrayList<>();
            String prefix = args[1].toLowerCase(Locale.ROOT);
            for (String db : DB_TYPES) {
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
            for (String db : DB_TYPES) {
                if (!db.equalsIgnoreCase(fromArg) && db.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                    matches.add(db);
                }
            }
            return matches;
        }

        return Collections.emptyList();
    }
}
