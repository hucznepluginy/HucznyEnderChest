package hukalan.hucznyEnderChest.listener;

import hukalan.hucznyEnderChest.command.AdminEnderChestCommand;
import hukalan.hucznyEnderChest.command.EnderChestCommand;
import org.bukkit.command.PluginCommand;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.server.TabCompleteEvent;

import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Intercepts /ec, /enderchest, /aec, /aenderchest (and aliases, including hucznyenderchest:* prefix).
 * PlayerCommandPreprocessEvent is registered dynamically in Main with settings.command-priority.
 */
public class CommandOverrideListener implements Listener {

    private static final Set<String> PLAYER_ALIASES = Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(
            "ec", "enderchest", "hucznyec", "hucznyenderchest",
            "hucznyenderchest:ec", "hucznyenderchest:enderchest",
            "hucznyenderchest:hucznyec", "hucznyenderchest:hucznyenderchest"
    )));
    private static final Set<String> ADMIN_ALIASES = Collections.unmodifiableSet(new LinkedHashSet<>(Arrays.asList(
            "aec", "aenderchest", "ahucznyec", "ahucznyenderchest",
            "hucznyenderchest:aec", "hucznyenderchest:aenderchest",
            "hucznyenderchest:ahucznyec", "hucznyenderchest:ahucznyenderchest"
    )));

    private final EnderChestCommand enderChestCommand;
    private final PluginCommand enderChestPluginCmd;
    private final AdminEnderChestCommand adminEnderChestCommand;
    private final PluginCommand adminEnderChestPluginCmd;

    public CommandOverrideListener(EnderChestCommand enderChestCommand,
                                   PluginCommand enderChestPluginCmd,
                                   AdminEnderChestCommand adminEnderChestCommand,
                                   PluginCommand adminEnderChestPluginCmd) {
        this.enderChestCommand = enderChestCommand;
        this.enderChestPluginCmd = enderChestPluginCmd;
        this.adminEnderChestCommand = adminEnderChestCommand;
        this.adminEnderChestPluginCmd = adminEnderChestPluginCmd;
    }

    public void onPlayerCommandPreprocess(PlayerCommandPreprocessEvent e) {
        String raw = e.getMessage();
        if (raw.length() <= 1 || raw.charAt(0) != '/') return;

        String trimmed = raw.substring(1).trim();
        if (trimmed.isEmpty()) return;

        String[] tokens = trimmed.split("\\s+");
        String label = tokens[0].toLowerCase(Locale.ROOT);
        String[] args = Arrays.copyOfRange(tokens, 1, tokens.length);

        if (PLAYER_ALIASES.contains(label)) {
            e.setCancelled(true);
            e.setMessage("/hucznyec");
            enderChestCommand.onCommand(e.getPlayer(), enderChestPluginCmd, label, args);
        } else if (ADMIN_ALIASES.contains(label)) {
            e.setCancelled(true);
            e.setMessage("/ahucznyec");
            adminEnderChestCommand.onCommand(e.getPlayer(), adminEnderChestPluginCmd, label, args);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = false)
    public void onTabComplete(TabCompleteEvent e) {
        String buffer = e.getBuffer();
        if (buffer == null || !buffer.contains(" ")) return;

        String noSlash = buffer.startsWith("/") ? buffer.substring(1) : buffer;
        int firstSpace = noSlash.indexOf(' ');
        if (firstSpace < 0) return;

        String label = noSlash.substring(0, firstSpace).toLowerCase(Locale.ROOT);
        String rest = noSlash.substring(firstSpace + 1);
        String[] args = rest.split(" ", -1);

        if (PLAYER_ALIASES.contains(label)) {
            List<String> completions = enderChestCommand.onTabComplete(e.getSender(), enderChestPluginCmd, label, args);
            if (completions != null) {
                e.setCompletions(completions);
                e.setCancelled(false);
            }
        } else if (ADMIN_ALIASES.contains(label)) {
            List<String> completions = adminEnderChestCommand.onTabComplete(e.getSender(), adminEnderChestPluginCmd, label, args);
            if (completions != null) {
                e.setCompletions(completions);
                e.setCancelled(false);
            }
        }
    }
}
