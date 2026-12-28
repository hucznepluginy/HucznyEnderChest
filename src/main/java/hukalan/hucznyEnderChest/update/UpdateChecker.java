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

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.List;

public class UpdateChecker {

    private static final String MODRINTH_VERSIONS_URL = "https://api.modrinth.com/v2/project/hucznyenderchest/version";
    /**
     * Connect/read timeout in milliseconds. {@code HttpURLConnection} is used instead of the
     * Java 11 {@code java.net.http.HttpClient} so the same source also compiles for the Java 8
     * legacy artifact.
     */
    private static final int REQUEST_TIMEOUT_MS = 10_000;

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
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(MODRINTH_VERSIONS_URL).openConnection();
            connection.setConnectTimeout(REQUEST_TIMEOUT_MS);
            connection.setReadTimeout(REQUEST_TIMEOUT_MS);
            connection.setRequestMethod("GET");
            connection.setRequestProperty("User-Agent", "HucznyEnderChest/" + currentVersion);
            connection.setRequestProperty("Accept", "application/json");
            if (connection.getResponseCode() != 200) return null;

            return parseLatestVersion(readBody(connection.getInputStream()));
        } catch (IOException | RuntimeException e) {
            plugin.getLogger().warning("[UpdateChecker] Error checking for updates: " + e.getMessage());
            return null;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String readBody(InputStream stream) throws IOException {
        StringBuilder builder = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
            char[] buffer = new char[4096];
            int read;
            while ((read = reader.read(buffer)) != -1) {
                builder.append(buffer, 0, read);
            }
        }
        return builder.toString();
    }

    @SuppressWarnings("deprecation")
    public static String parseLatestVersion(String jsonBody) {
        if (jsonBody == null || jsonBody.isEmpty()) return null;
        try {
            // new JsonParser().parse(...) is the only variant available both in the gson 2.8
            // shipped with 1.16.5 servers and in the gson of modern servers.
            JsonElement parsed = new JsonParser().parse(jsonBody);
            if (!parsed.isJsonArray()) return null;
            JsonArray versions = parsed.getAsJsonArray();
            if (versions.size() == 0) return null;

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
