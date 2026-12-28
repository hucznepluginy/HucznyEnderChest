package hukalan.hucznyEnderChest.command;

import hukalan.hucznyEnderChest.Main;
import hukalan.hucznyEnderChest.config.ConfigManager;
import hukalan.hucznyEnderChest.gui.MenuManager;
import hukalan.hucznyEnderChest.util.ChatUtil;
import hukalan.hucznyEnderChest.util.SchedulerUtil;
import hukalan.hucznyEnderChest.util.PlayerResolver;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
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
        if (!(sender instanceof Player)) {
            sender.sendMessage("Only players can use this command!");
            return true;
        }
        Player player = (Player) sender;

        if (args.length == 0) {
            if (!player.hasPermission("hucznyenderchest.command")) {
                ChatUtil.sendMessage(player, configManager.getMsgCantUseFastCommand());
                return true;
            }
            if (!canOpenDirectly(player)) {
                return true;
            }
            menuManager.openSelector(player, player.getUniqueId(), player.getName(), 0);
            return true;
        }

        // Opening your own enderchest by name must not require the "others" permission
        if (args.length == 1 && args[0].equalsIgnoreCase(player.getName())) {
            if (!player.hasPermission("hucznyenderchest.command") && !player.hasPermission("hucznyenderchest.others")) {
                ChatUtil.sendMessage(player, configManager.getMsgCantUseFastCommand());
                return true;
            }
            if (!canOpenDirectly(player)) {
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
            if (!canOpenDirectly(player)) {
                return true;
            }
            menuManager.openSelector(player, onlineTarget.getUniqueId(), onlineTarget.getName(), 0, unlockMode);
            return true;
        }

        if (!canOpenDirectly(player)) {
            return true;
        }

        // Offline player lookup and permission resolution run asynchronously to never block the main thread
        final boolean finalUnlockMode = unlockMode;
        SchedulerUtil.runAsync(plugin, () -> {
            PlayerResolver.ResolvedPlayer resolved =
                    PlayerResolver.resolve(targetName, plugin.getDatabaseManager());

            if (resolved == null) {
                SchedulerUtil.runForSender(player, plugin, () -> {
                    if (player.isOnline()) {
                        ChatUtil.sendMessage(player, configManager.getMsgUnknownPlayer());
                    }
                });
                return;
            }

            Map<String, Boolean> resolvedPerms = menuManager.resolveAllTargetPermissions(resolved.uuid());
            boolean isExempt = resolvedPerms.getOrDefault(MenuManager.PERM_SEE_EXEMPT, false);

            SchedulerUtil.runForSender(player, plugin, () -> {
                if (!player.isOnline()) return;
                if (isExempt) {
                    ChatUtil.sendMessage(player, configManager.getMsgCantSeeExempt());
                    return;
                }
                menuManager.openSelector(player, resolved.uuid(), resolved.name(), 0, finalUnlockMode, resolvedPerms, false);
            });
        });
        return true;
    }

    private boolean canOpenDirectly(Player player) {
        if (configManager.isDisableCreative() && player.getGameMode() == GameMode.CREATIVE) {
            ChatUtil.sendMessage(player, configManager.getMsgProtectDisableCreative());
            return false;
        }
        return menuManager.checkAndSetOpenCooldown(player);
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
                    return Collections.singletonList(bypassCmd);
                }
            }
            return Collections.emptyList();
        }
        return Collections.emptyList();
    }
}
