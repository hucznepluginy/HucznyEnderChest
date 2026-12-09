package hukalan.hucznyEnderChest.update;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import hukalan.hucznyEnderChest.Main;
import hukalan.hucznyEnderChest.util.ChatUtil;
import hukalan.hucznyEnderChest.util.SchedulerUtil;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;

public class UpdateChecker {

    private static final String MODRINTH_VERSIONS_URL = "https://api.modrinth.com/v2/project/hucznyenderchest/version";
    private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);
    private static final HttpClient HTTP_CLIENT = HttpClient.newBuilder()
            .connectTimeout(REQUEST_TIMEOUT)
            .build();

    private final Main plugin;
    private volatile String latestVersion = null;
    private volatile boolean updateAvailable = false;

    public UpdateChecker(Main plugin) {
        this.plugin = plugin;
    }

    /**
     * Runs the version check asynchronously.
     * If an update is found, notifies console (always) and online admins (if notify=true in config).
     */
    public void check(boolean notifyAdmins) {
        SchedulerUtil.runAsync(plugin, () -> {
            String current = plugin.getDescription().getVersion();
            String latest = fetchLatestVersion(current);
            if (latest == null) {
                plugin.getLogger().warning("[UpdateChecker] Could not reach Modrinth API to check for updates.");
                return;
            }
            this.latestVersion = latest;
            if (isNewer(latest, current)) {
                this.updateAvailable = true;
                plugin.getLogger().info("[UpdateChecker] A new version is available: " + latest + " (you are on " + current + ")");
                plugin.getLogger().info("[UpdateChecker] Download: https://modrinth.com/plugin/hucznyenderchest/version/" + latest);

                if (notifyAdmins) {
                    // Chat/permission checks are region bound on Folia, so each admin is notified
                    // on their own thread instead of on a single "main" thread.
                    SchedulerUtil.runGlobal(plugin, () -> notifyOnlinePlayers(current, latest));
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
            SchedulerUtil.runForEntity(plugin, p, () -> {
                if (p.isOnline() && p.hasPermission("hucznyenderchest.admin")) {
                    sendUpdateMessages(p, current, latest);
                }
            }, null);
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

    private String fetchLatestVersion(String currentVersion) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(MODRINTH_VERSIONS_URL))
                    .timeout(REQUEST_TIMEOUT)
                    .header("User-Agent", "HucznyEnderChest/" + currentVersion)
                    .GET()
                    .build();
            HttpResponse<String> response = HTTP_CLIENT.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            if (response.statusCode() != 200) return null;

            return parseLatestVersion(response.body());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            plugin.getLogger().warning("[UpdateChecker] Update check interrupted.");
            return null;
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().warning("[UpdateChecker] Error checking for updates: " + e.getMessage());
            return null;
        }
    }

    public static String parseLatestVersion(String jsonBody) {
        if (jsonBody == null || jsonBody.isEmpty()) return null;
        try {
            JsonElement parsed = JsonParser.parseString(jsonBody);
            if (!parsed.isJsonArray()) return null;
            JsonArray versions = parsed.getAsJsonArray();
            if (versions.isEmpty()) return null;

            JsonObject latestObj = versions.get(0).getAsJsonObject();
            JsonElement verElem = latestObj.get("version_number");
            return (verElem != null && !verElem.isJsonNull()) ? verElem.getAsString() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * Compares two semver-style version strings (e.g. "1.2" vs "1.1").
     * Returns true if candidate is strictly newer than current.
     */
    public static boolean isNewer(String candidate, String current) {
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
