package hukalan.hucznyEnderChest.update;

import hukalan.hucznyEnderChest.Main;
import hukalan.hucznyEnderChest.util.ChatUtil;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

public class UpdateChecker {

    private static final String MODRINTH_API =
            "https://api.modrinth.com/v2/project/hucznyenderchest/version?loaders=[\"spigot\",\"paper\",\"bukkit\"]&game_versions=[]";

    private final Main plugin;
    private String latestVersion = null;
    private boolean updateAvailable = false;

    public UpdateChecker(Main plugin) {
        this.plugin = plugin;
    }

    /**
     * Runs the version check asynchronously.
     * If an update is found, notifies console (always) and online admins (if notify=true in config).
     */
    public void check(boolean notifyAdmins) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            String current = plugin.getDescription().getVersion();
            String latest = fetchLatestVersion();
            if (latest == null) {
                plugin.getLogger().warning("[UpdateChecker] Could not reach Modrinth API to check for updates.");
                return;
            }
            this.latestVersion = latest;
            if (isNewer(latest, current)) {
                this.updateAvailable = true;
                plugin.getLogger().info("[UpdateChecker] A new version is available: " + latest + " (you are on " + current + ")");
                plugin.getLogger().info("[UpdateChecker] Download: https://modrinth.com/plugin/hucznyenderchest/versions");

                if (notifyAdmins) {
                    Bukkit.getScheduler().runTask(plugin, () ->
                            notifyOnlinePlayers(current, latest));
                }
            } else {
                plugin.getLogger().info("[UpdateChecker] Plugin is up to date (" + current + ").");
            }
        });
    }

    /**
     * Called when an admin joins — sends the update notification if relevant.
     */
    public void notifyPlayer(Player player, String current) {
        if (!updateAvailable || latestVersion == null) return;
        sendUpdateMessages(player, current, latestVersion);
    }

    private void notifyOnlinePlayers(String current, String latest) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.hasPermission("hucznyenderchest.admin")) {
                sendUpdateMessages(p, current, latest);
            }
        }
    }

    private void sendUpdateMessages(Player player, String current, String latest) {
        List<String> lines = plugin.getConfigManager().getMsgUpdate();
        for (String line : lines) {
            String formatted = line
                    .replace("{new}", latest)
                    .replace("{old}", current);
            ChatUtil.sendMessage(player, formatted);
        }
    }

    private String fetchLatestVersion() {
        try {
            HttpClient client = HttpClient.newHttpClient();
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("https://api.modrinth.com/v2/project/hucznyenderchest/version"))
                    .header("User-Agent", "HucznyEnderChest/" + plugin.getDescription().getVersion())
                    .GET()
                    .build();
            HttpResponse<InputStream> response = client.send(request, HttpResponse.BodyHandlers.ofInputStream());
            if (response.statusCode() != 200) return null;
            String body = new String(response.body().readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            // Parse first version_number from JSON array
            // JSON looks like: [{"version_number":"1.2",...},...]
            int idx = body.indexOf("\"version_number\"");
            if (idx == -1) return null;
            int start = body.indexOf("\"", idx + 17) + 1;
            int end = body.indexOf("\"", start);
            if (start <= 0 || end <= 0) return null;
            return body.substring(start, end);
        } catch (IOException | InterruptedException e) {
            plugin.getLogger().warning("[UpdateChecker] Error checking for updates: " + e.getMessage());
            return null;
        }
    }

    /**
     * Compares two semver-style version strings (e.g. "1.2" vs "1.1").
     * Returns true if candidate is strictly newer than current.
     */
    private boolean isNewer(String candidate, String current) {
        try {
            String[] cParts = candidate.split("[.\\-]");
            String[] aParts = current.split("[.\\-]");
            int len = Math.max(cParts.length, aParts.length);
            for (int i = 0; i < len; i++) {
                int c = i < cParts.length ? Integer.parseInt(cParts[i].replaceAll("[^0-9]", "")) : 0;
                int a = i < aParts.length ? Integer.parseInt(aParts[i].replaceAll("[^0-9]", "")) : 0;
                if (c != a) return c > a;
            }
            return false;
        } catch (NumberFormatException e) {
            return !candidate.equals(current);
        }
    }

    public boolean isUpdateAvailable() {
        return updateAvailable;
    }

    public String getLatestVersion() {
        return latestVersion;
    }
}
