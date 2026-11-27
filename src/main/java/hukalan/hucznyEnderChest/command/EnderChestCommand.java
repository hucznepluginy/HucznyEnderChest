package hukalan.hucznyEnderChest.command;

import hukalan.hucznyEnderChest.Main;
import hukalan.hucznyEnderChest.config.ConfigManager;
import hukalan.hucznyEnderChest.gui.MenuManager;
import hukalan.hucznyEnderChest.util.ChatUtil;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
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
import java.util.UUID;

public class EnderChestCommand implements CommandExecutor, TabCompleter {

    private final Main plugin;
    private final ConfigManager configManager;
    private final MenuManager menuManager;

    public EnderChestCommand(Main plugin, ConfigManager configManager, MenuManager menuManager) {
        this.plugin = plugin;
        this.configManager = configManager;
        this.menuManager = menuManager;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command cmd, @NotNull String label, @NotNull String[] args) {
        if (!(sender instanceof Player player)) {
            sender.sendMessage("Tylko gracz moze uzyc tej komendy!");
            return true;
        }

        if (args.length == 0) {
            if (!player.hasPermission("hucznyenderchest.command")) {
                ChatUtil.sendMessage(player, configManager.getMsgCantUseFastCommand());
                return true;
            }
            menuManager.openSelector(player, player.getUniqueId(), player.getName(), 0);
            return true;
        }

        if (!player.hasPermission("hucznyenderchest.others")) {
            ChatUtil.sendMessage(player, configManager.getMsgCantSeeOthers());
            return true;
        }

        String targetName = args[0];
        Player target = Bukkit.getPlayer(targetName);
        UUID targetUuid = null;
        String resolvedName = targetName;

        if (target != null) {
            targetUuid = target.getUniqueId();
            resolvedName = target.getName();
        } else {
            @SuppressWarnings("deprecation")
            OfflinePlayer offline = Bukkit.getOfflinePlayer(targetName);
            if (offline.hasPlayedBefore() || offline.isOnline()) {
                targetUuid = offline.getUniqueId();
                if (offline.getName() != null) {
                    resolvedName = offline.getName();
                }
            } else if (plugin.getDatabaseManager().hasPlayer(targetName)) {
                targetUuid = plugin.getDatabaseManager().getPlayerUuid(targetName);
                resolvedName = targetName;
            } else if (plugin.getDatabaseManager().hasPlayerData(offline.getUniqueId())) {
                targetUuid = offline.getUniqueId();
                resolvedName = targetName;
            }
        }

        if (targetUuid == null) {
            ChatUtil.sendMessage(player, configManager.getMsgUnknowPlayer());
            return true;
        }

        // Read the bypass command from lang config
        String bypassCmd = configManager.getCmdBypass();

        if (args.length >= 2) {
            if (!bypassCmd.equalsIgnoreCase(args[1])) {
                ChatUtil.sendMessage(player, configManager.getMsgUnknowArgument());
                return true;
            }

            if (!player.hasPermission("hucznyenderchest.others.unlock")) {
                ChatUtil.sendMessage(player, configManager.getMsgCantUseUnlock());
                return true;
            }

            if ((target != null && target.hasPermission("hucznyenderchest.others.exempt"))
                    || menuManager.checkTargetPermission(targetUuid, "hucznyenderchest.others.exempt")) {
                ChatUtil.sendMessage(player, configManager.getMsgCantSeeExempt());
                return true;
            }

            menuManager.openSelector(player, targetUuid, resolvedName, 0, true);
            return true;
        }

        if ((target != null && target.hasPermission("hucznyenderchest.others.exempt"))
                || menuManager.checkTargetPermission(targetUuid, "hucznyenderchest.others.exempt")) {
            ChatUtil.sendMessage(player, configManager.getMsgCantSeeExempt());
            return true;
        }

        menuManager.openSelector(player, targetUuid, resolvedName, 0);
        return true;
    }

    @Override
    public @Nullable List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command cmd, @NotNull String label, @NotNull String[] args) {
        if (args.length == 1) {
            if (sender.hasPermission("hucznyenderchest.others")) {
                List<String> matches = new ArrayList<>();
                String prefix = args[0].toLowerCase();
                for (Player online : Bukkit.getOnlinePlayers()) {
                    if (online.getName().toLowerCase().startsWith(prefix)) {
                        matches.add(online.getName());
                    }
                }
                return matches;
            } else {
                return Collections.emptyList();
            }
        }
        if (args.length == 2) {
            if (sender.hasPermission("hucznyenderchest.others.unlock")) {
                String bypassCmd = configManager.getCmdBypass();
                String prefix = args[1].toLowerCase();
                if (bypassCmd.toLowerCase().startsWith(prefix)) {
                    return List.of(bypassCmd);
                }
            }
            return Collections.emptyList();
        }
        return Collections.emptyList();
    }
}
