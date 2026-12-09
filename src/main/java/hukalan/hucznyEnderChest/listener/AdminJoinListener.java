package hukalan.hucznyEnderChest.listener;

import hukalan.hucznyEnderChest.Main;
import hukalan.hucznyEnderChest.update.UpdateChecker;
import hukalan.hucznyEnderChest.util.SchedulerUtil;
import org.bukkit.entity.Player;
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
        Player player = e.getPlayer();
        if (!player.hasPermission("hucznyenderchest.admin")) return;
        if (!plugin.getConfigManager().isUpdateCheckerNotify()) return;

        // Small delay so the player sees it after the join message. Runs on the player's own
        // thread because the notification touches the player (permission + chat).
        SchedulerUtil.runForEntityLater(plugin, player, () -> {
            if (player.isOnline()) {
                updateChecker.notifyPlayer(player, plugin.getDescription().getVersion());
            }
        }, null, 40L); // 2 seconds
    }
}
