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
import java.util.Map;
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
            sender.sendMessage("Only players can use this command!");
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

        boolean unlockMode = false;
        if (args.length >= 2) {
            String bypassCmd = configManager.getCmdBypass();
            if (!bypassCmd.equalsIgnoreCase(args[1])) {
                ChatUtil.sendMessage(player, configManager.getMsgUnknownArgument());
                return true;
            }
            if (!player.hasPermission("hucznyenderchest.others.unlock")) {
                ChatUtil.sendMessage(player, configManager.getMsgCantUseUnlock());
                return true;
            }
            unlockMode = true;
        }

        String targetName = args[0];
        Player onlineTarget = Bukkit.getPlayer(targetName);
        if (onlineTarget != null) {
            if (onlineTarget.hasPermission(MenuManager.PERM_SEE_EXEMPT)) {
                ChatUtil.sendMessage(player, configManager.getMsgCantSeeExempt());
                return true;
            }
            menuManager.openSelector(player, onlineTarget.getUniqueId(), onlineTarget.getName(), 0, unlockMode);
            return true;
        }

        // Offline player lookup and permission resolution run asynchronously to never block the main thread
        final boolean finalUnlockMode = unlockMode;
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            UUID targetUuid = null;
            String resolvedName = targetName;

            @SuppressWarnings("deprecation")
            OfflinePlayer offline = Bukkit.getOfflinePlayer(targetName);
            if (offline.hasPlayedBefore() || offline.isOnline()) {
                targetUuid = offline.getUniqueId();
                if (offline.getName() != null) {
                    resolvedName = offline.getName();
                }
            } else {
                UUID dbUuid = plugin.getDatabaseManager().getPlayerUuid(targetName);
                if (dbUuid != null) {
                    targetUuid = dbUuid;
                } else if (plugin.getDatabaseManager().hasPlayerData(offline.getUniqueId())) {
                    targetUuid = offline.getUniqueId();
                }
            }

            if (targetUuid == null) {
                Bukkit.getScheduler().runTask(plugin, () -> {
                    if (player.isOnline()) {
                        ChatUtil.sendMessage(player, configManager.getMsgUnknownPlayer());
                    }
                });
                return;
            }

            Map<String, Boolean> resolvedPerms = menuManager.resolveAllTargetPermissions(targetUuid);
            boolean isExempt = resolvedPerms.getOrDefault(MenuManager.PERM_SEE_EXEMPT, false);

            final UUID finalUuid = targetUuid;
            final String finalName = resolvedName;
            Bukkit.getScheduler().runTask(plugin, () -> {
                if (!player.isOnline()) return;
                if (isExempt) {
                    ChatUtil.sendMessage(player, configManager.getMsgCantSeeExempt());
                    return;
                }
                menuManager.openSelector(player, finalUuid, finalName, 0, finalUnlockMode, resolvedPerms, false);
            });
        });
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
