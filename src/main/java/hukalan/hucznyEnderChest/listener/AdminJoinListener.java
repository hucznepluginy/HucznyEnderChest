package hukalan.hucznyEnderChest.listener;

import hukalan.hucznyEnderChest.Main;
import hukalan.hucznyEnderChest.update.UpdateChecker;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

public class AdminJoinListener implements Listener {

    private final Main plugin;
    private final UpdateChecker updateChecker;

    public AdminJoinListener(Main plugin, UpdateChecker updateChecker) {
        this.plugin = plugin;
        this.updateChecker = updateChecker;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent e) {
        if (!e.getPlayer().hasPermission("hucznyenderchest.admin")) return;
        if (!plugin.getConfigManager().isUpdateCheckerNotify()) return;

        // Small delay so the player sees it after the join message
        org.bukkit.Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (e.getPlayer().isOnline()) {
                updateChecker.notifyPlayer(e.getPlayer(), plugin.getDescription().getVersion());
            }
        }, 40L); // 2 seconds
    }
}
