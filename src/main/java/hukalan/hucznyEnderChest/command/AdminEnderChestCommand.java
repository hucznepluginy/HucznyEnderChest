package hukalan.hucznyEnderChest.command;

import hukalan.hucznyEnderChest.Main;
import hukalan.hucznyEnderChest.config.ConfigManager;
import hukalan.hucznyEnderChest.database.DatabaseType;
import hukalan.hucznyEnderChest.util.ChatUtil;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class AdminEnderChestCommand implements CommandExecutor, TabCompleter {

    private final Main plugin;
    private final ConfigManager configManager;

    private static final List<String> DB_TYPES = List.of("H2", "MySQL", "SQLite");

    public AdminEnderChestCommand(Main plugin, ConfigManager configManager) {
        this.plugin = plugin;
        this.configManager = configManager;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command cmd, @NotNull String label, @NotNull String[] args) {
        if (sender instanceof Player player && !player.hasPermission("hucznyenderchest.admin")) {
            ChatUtil.sendMessage(sender, configManager.getMsgCantUseCommands());
            return true;
        }

        // Read subcommand names from lang config
        String cmdHelp = configManager.getCmdHelp();
        String cmdReload = configManager.getCmdReload();
        String cmdMigration = configManager.getCmdMigration();

        if (args.length == 0 || args[0].equalsIgnoreCase(cmdHelp) || args[0].equalsIgnoreCase("help")) {
            ChatUtil.sendMessages(sender, configManager.getMsgHelp());
            return true;
        }

        if (args[0].equalsIgnoreCase(cmdReload) || args[0].equalsIgnoreCase("reload")) {
            plugin.reloadPluginConfig();
            ChatUtil.sendMessage(sender, configManager.getMsgReload());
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

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command cmd, @NotNull String label, @NotNull String[] args) {
        if (sender instanceof Player player && !player.hasPermission("hucznyenderchest.admin")) {
            return Collections.emptyList();
        }

        // Build dynamic subcommand list from lang config
        String cmdHelp = configManager.getCmdHelp();
        String cmdReload = configManager.getCmdReload();
        String cmdMigration = configManager.getCmdMigration();
        List<String> subCommands = List.of(cmdHelp, cmdMigration, cmdReload);

        if (args.length == 1) {
            List<String> matches = new ArrayList<>();
            String prefix = args[0].toLowerCase();
            for (String sub : subCommands) {
                if (sub.toLowerCase().startsWith(prefix)) {
                    matches.add(sub);
                }
            }
            return matches;
        }

        if (args.length == 2 && (args[0].equalsIgnoreCase(cmdMigration) || args[0].equalsIgnoreCase("migration"))) {
            List<String> matches = new ArrayList<>();
            String prefix = args[1].toLowerCase();
            for (String db : DB_TYPES) {
                if (db.toLowerCase().startsWith(prefix)) {
                    matches.add(db);
                }
            }
            return matches;
        }

        if (args.length == 3 && (args[0].equalsIgnoreCase(cmdMigration) || args[0].equalsIgnoreCase("migration"))) {
            List<String> matches = new ArrayList<>();
            String fromArg = args[1];
            String prefix = args[2].toLowerCase();
            for (String db : DB_TYPES) {
                if (!db.equalsIgnoreCase(fromArg) && db.toLowerCase().startsWith(prefix)) {
                    matches.add(db);
                }
            }
            return matches;
        }

        return Collections.emptyList();
    }
}
