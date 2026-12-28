package hukalan.hucznyEnderChest.config;

import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Handles automatic migration of config.yml when the plugin version changes.
 *
 * Logic:
 *  - No "version" key (v1.0/v1.1 -> "unknown") or version older than {@link #TARGET_VERSION}:
 *    -> back up current config/database/sounds/lang files into backups/<old>/
 *    -> apply missing v1.2 keys (settings.update-checker)
 *    -> apply missing v1.3 keys (pages.selector.enabled, pages.enderchests.actions.search)
 *       without modifying existing chest layouts (pages.enderchests.<id>)
 *    -> apply missing v1.4 keys (protect.open-cooldown/disable-*,
 *       settings.command-priority, settings.metrics)
 *    -> apply the missing v1.6 key (settings.search-mode)
 *    -> update the version header to {@link #TARGET_VERSION}
 *  - Every start (also when config.yml is already up to date) the standalone files are checked:
 *    -> sounds.yml gets the v1.4 "volume" / "pitch" playback modifiers when missing
 *
 * The key injection helpers are pure string operations (no file access) so they can be unit
 * tested without a running server.
 */
public class ConfigMigrator {

    private static final String TARGET_VERSION = "1.6";
    private final Plugin plugin;
    private final Logger log;

    public ConfigMigrator(Plugin plugin) {
        this.plugin = plugin;
        this.log = plugin.getLogger();
    }

    public void migrate() {
        File dataFolder = plugin.getDataFolder();
        File configFile = new File(dataFolder, "config.yml");
        if (!configFile.exists()) return; // saveDefaultConfig() will handle it

        String content;
        try {
            content = new String(Files.readAllBytes(configFile.toPath()), StandardCharsets.UTF_8)
                    .replace("\r\n", "\n");
        } catch (IOException e) {
            log.severe("[ConfigMigrator] Cannot read config.yml: " + e.getMessage());
            return;
        }

        String detectedVersion = detectVersion(content);
        if (detectedVersion != null && compareVersions(detectedVersion, TARGET_VERSION) >= 0) {
            // config.yml is up to date, but a hand edited sounds.yml may still miss the v1.4 keys
            migrateSoundsFile(dataFolder);
            return;
        }

        String oldLabel = detectedVersion == null ? "unknown" : detectedVersion;

        // --- Create backup in backups/<oldLabel>/ ---
        File backupSlot = new File(new File(dataFolder, "backups"), oldLabel);
        if (!backupSlot.exists()) backupSlot.mkdirs();

        backupFile(configFile, new File(backupSlot, "config.yml"));
        backupFileIfExists(new File(dataFolder, "database.yml"), new File(backupSlot, "database.yml"));
        backupFileIfExists(new File(dataFolder, "sounds.yml"), new File(backupSlot, "sounds.yml"));
        backupFileIfExists(new File(dataFolder, "lang/en.yml"), new File(backupSlot, "lang/en.yml"));
        backupFileIfExists(new File(dataFolder, "lang/pl.yml"), new File(backupSlot, "lang/pl.yml"));

        // Standalone file migration (after the backup, so backups/<old>/ holds the original file)
        migrateSoundsFile(dataFolder);

        boolean changed = false;

        // 1. Update or inject `version: 1.3`
        if (detectedVersion == null) {
            content = "version: " + TARGET_VERSION + " # Don't touch, it's so that the config can now auto-update\n" + content;
            changed = true;
        } else {
            content = content.replaceFirst(
                    "(?m)^version:.*$",
                    "version: " + TARGET_VERSION + " # Don't touch, it's so that the config can now auto-update"
            );
            changed = true;
        }

        // 2. v1.2: settings.update-checker
        if (!content.contains("update-checker:")) {
            String ucBlock =
                    "  # Update Checker section\n" +
                    "  update-checker:\n" +
                    "    # Should the plugin check if there's new version available at the start of the server?\n" +
                    "    check-startup: true\n" +
                    "    # Should the plugin send a notification to the admins (players with hucznyenderchest.admin permission) about the new version available?\n" +
                    "    # Otherwise, only the console will see a pop-up\n" +
                    "    notify: true";

            content = content.replaceFirst(
                    "(?m)(^  lang:.*$)",
                    "$1\n" + Matcher.quoteReplacement(ucBlock)
            );
            changed = true;
        }

        // 3. v1.3: pages.selector.enabled
        String afterSelector = injectSelectorEnabledIfMissing(content);
        if (!afterSelector.equals(content)) {
            content = afterSelector;
            changed = true;
        }

        // 4. v1.3: pages.enderchests.actions.search (does NOT modify pages.enderchests.<id>!)
        String afterSearchAction = injectChestSearchActionIfMissing(content);
        if (!afterSearchAction.equals(content)) {
            content = afterSearchAction;
            changed = true;
        }

        // 5. v1.4: protect.* (open-cooldown, disable-commands, disable-chat, disable-walking, disable-creative)
        String afterProtect = injectProtectV14IfMissing(content);
        if (!afterProtect.equals(content)) {
            content = afterProtect;
            changed = true;
        }

        // 6. v1.4: settings.command-priority
        String afterCmdPriority = injectCommandPriorityIfMissing(content);
        if (!afterCmdPriority.equals(content)) {
            content = afterCmdPriority;
            changed = true;
        }

        // 7. v1.4: settings.metrics (bStats opt-out)
        String afterMetrics = injectSettingsMetricsIfMissing(content);
        if (!afterMetrics.equals(content)) {
            content = afterMetrics;
            changed = true;
        }

        // 8. v1.6: settings.search-mode (sign editor or chat prompt)
        String afterSearchMode = injectSearchModeIfMissing(content);
        if (!afterSearchMode.equals(content)) {
            content = afterSearchMode;
            changed = true;
        }

        if (changed) {
            try {
                Files.write(configFile.toPath(), content.getBytes(StandardCharsets.UTF_8),
                        StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
            } catch (IOException e) {
                log.severe("[ConfigMigrator] Failed to save migrated config.yml: " + e.getMessage());
                return;
            }
            log.info("Migrated configuration from " + oldLabel + " to " + TARGET_VERSION);
        }
    }

    static String injectSelectorEnabledIfMissing(String content) {
        Matcher selectorMatcher = Pattern.compile("(?m)^  selector:\\s*(?:#.*)?$").matcher(content);
        if (!selectorMatcher.find()) return content;

        int sectionStart = selectorMatcher.end();
        // Selector section runs until the next 2-space-indented key under pages: (e.g. `  enderchests:`) or EOF
        Matcher nextSection = Pattern.compile("(?m)^  [a-zA-Z0-9_-]+:").matcher(content);
        int sectionEnd = content.length();
        if (nextSection.find(sectionStart)) {
            sectionEnd = nextSection.start();
        }

        String selectorBody = content.substring(sectionStart, sectionEnd);
        if (Pattern.compile("(?m)^    enabled:").matcher(selectorBody).find()) {
            return content;
        }

        String enabledBlock =
                "\n    # You can disable whole 'selector' thing so players will go directly to the enderchest\n" +
                "    # This is useful if you have only 1 enderchest or want to skip the selector menu if its ugly or something\n" +
                "    enabled: true";

        return content.substring(0, sectionStart) + enabledBlock + content.substring(sectionStart);
    }

    static String injectChestSearchActionIfMissing(String content) {
        Matcher enderchestsMatcher = Pattern.compile("(?m)^  enderchests:\\s*(?:#.*)?$").matcher(content);
        if (!enderchestsMatcher.find()) return content;

        Matcher actionsMatcher = Pattern.compile("(?m)^    actions:\\s*(?:#.*)?$").matcher(content);
        if (!actionsMatcher.find(enderchestsMatcher.end())) return content;

        int actionsStart = actionsMatcher.end();
        // Actions subsection runs until the next 4-space-indented line under `enderchests:` (key or 4-space comment like `# later...`) or 2-space section or EOF
        Matcher nextPeer = Pattern.compile("(?m)^(?:    [^ \\n]|  [a-zA-Z0-9_-]+:)").matcher(content);
        int actionsEnd = content.length();
        if (nextPeer.find(actionsStart)) {
            actionsEnd = nextPeer.start();
        }

        String actionsBody = content.substring(actionsStart, actionsEnd);
        if (Pattern.compile("(?m)^      search:").matcher(actionsBody).find()) {
            return content;
        }

        String searchBlock =
                "      # fourth action type \"search\"\n" +
                "      # opens a sign to search items inside your enderchests\n" +
                "      search:\n" +
                "        material: OAK_SIGN\n" +
                "        displayname: \"&eSearch Item\"\n" +
                "        lore:\n" +
                "        - \"&7You can search by &fitem name\"\n" +
                "        - \"\"\n" +
                "        - \"&7Click, to &ftype &7something to &fsearch&7!\"\n" +
                "        glowing: false\n";

        String prefix = content.substring(0, actionsEnd);
        if (!prefix.endsWith("\n")) {
            searchBlock = "\n" + searchBlock;
        }
        return prefix + searchBlock + content.substring(actionsEnd);
    }

    static String injectProtectV14IfMissing(String content) {
        Matcher protectMatcher = Pattern.compile("(?m)^protect:\\s*(?:#.*)?$").matcher(content);
        if (!protectMatcher.find()) return content;

        int sectionStart = protectMatcher.end();
        Matcher nextTop = Pattern.compile("(?m)^[a-zA-Z0-9_-]+:").matcher(content);
        int sectionEnd = nextTop.find(sectionStart) ? nextTop.start() : content.length();
        String protectBody = content.substring(sectionStart, sectionEnd);

        StringBuilder add = new StringBuilder();
        if (!Pattern.compile("(?m)^  open-cooldown:").matcher(protectBody).find()) {
            add.append("\n  # Cooldown between opening enderchest (using /enderchest or clicking the block with FastPlace or other tools)")
               .append("\n  open-cooldown: 1000");
        }
        if (!Pattern.compile("(?m)^  disable-commands:").matcher(protectBody).find()) {
            add.append("\n  # If player has an enderchest open, he can't use any commands")
               .append("\n  disable-commands: true");
        }
        if (!Pattern.compile("(?m)^  disable-chat:").matcher(protectBody).find()) {
            add.append("\n  # If player has an enderchest open, he can't use chat")
               .append("\n  # (only works if the event is not canceled)")
               .append("\n  disable-chat: true");
        }
        if (!Pattern.compile("(?m)^  disable-walking:").matcher(protectBody).find()) {
            add.append("\n  # If player has an enderchest open, and he tries to walk the enderchest closes")
               .append("\n  disable-walking: true");
        }
        if (!Pattern.compile("(?m)^  disable-creative:").matcher(protectBody).find()) {
            add.append("\n  # If player is in creative, he can't open any enderchests")
               .append("\n  # also works if player originaly opened the enderchest in survival, then switched to creative in some way")
               .append("\n  disable-creative: false");
        }

        if (add.length() == 0) return content;

        Matcher switchMatcher = Pattern.compile("(?m)^  switch-cooldown:.*$").matcher(protectBody);
        int insertAt = switchMatcher.find() ? sectionStart + switchMatcher.end() : sectionStart;
        return content.substring(0, insertAt) + add + content.substring(insertAt);
    }

    static String injectCommandPriorityIfMissing(String content) {
        Matcher settingsMatcher = Pattern.compile("(?m)^settings:\\s*(?:#.*)?$").matcher(content);
        if (!settingsMatcher.find()) return content;

        int sectionStart = settingsMatcher.end();
        Matcher nextTop = Pattern.compile("(?m)^[a-zA-Z0-9_-]+:").matcher(content);
        int sectionEnd = nextTop.find(sectionStart) ? nextTop.start() : content.length();
        String settingsBody = content.substring(sectionStart, sectionEnd);

        if (Pattern.compile("(?m)^  command-priority:").matcher(settingsBody).find()) {
            return content;
        }

        String block =
                "\n  # The bukkit priority of command /enderchest (if some other plugins are messing with it)" +
                "\n  command-priority: \"HIGHEST\"";

        Matcher listenMatcher = Pattern.compile("(?m)^  listen-to-block:.*$").matcher(settingsBody);
        int insertAt = listenMatcher.find() ? sectionStart + listenMatcher.end() : sectionStart;
        return content.substring(0, insertAt) + block + content.substring(insertAt);
    }

    /**
     * v1.4: adds {@code settings.metrics} (bStats opt-out) to configs created before the key
     * existed. Inserted right after {@code settings.lang} to mirror the shipped layout.
     */
    static String injectSettingsMetricsIfMissing(String content) {
        Matcher settingsMatcher = Pattern.compile("(?m)^settings:\\s*(?:#.*)?$").matcher(content);
        if (!settingsMatcher.find()) return content;

        int sectionStart = settingsMatcher.end();
        Matcher nextTop = Pattern.compile("(?m)^[a-zA-Z0-9_-]+:").matcher(content);
        int sectionEnd = nextTop.find(sectionStart) ? nextTop.start() : content.length();
        String settingsBody = content.substring(sectionStart, sectionEnd);

        if (Pattern.compile("(?m)^  metrics:").matcher(settingsBody).find()) {
            return content;
        }

        String block =
                "\n  # Should the plugin send anonymous usage statistics to bStats? (https://bstats.org/plugin/bukkit/HucznyEnderChest/35737)" +
                "\n  metrics: true";

        Matcher langMatcher = Pattern.compile("(?m)^  lang:.*$").matcher(settingsBody);
        int insertAt = langMatcher.find() ? sectionStart + langMatcher.end() : sectionStart;
        return content.substring(0, insertAt) + block + content.substring(insertAt);
    }

    /**
     * v1.6: adds {@code settings.search-mode} to configs created before the key existed. Inserted
     * right after {@code settings.metrics} to mirror the shipped layout; {@code CHAT_AND_SIGN}
     * keeps the sign editor wherever the server has the 1.20+ sign API and falls back to chat on
     * older servers.
     */
    static String injectSearchModeIfMissing(String content) {
        Matcher settingsMatcher = Pattern.compile("(?m)^settings:\\s*(?:#.*)?$").matcher(content);
        if (!settingsMatcher.find()) return content;

        int sectionStart = settingsMatcher.end();
        Matcher nextTop = Pattern.compile("(?m)^[a-zA-Z0-9_-]+:").matcher(content);
        int sectionEnd = nextTop.find(sectionStart) ? nextTop.start() : content.length();
        String settingsBody = content.substring(sectionStart, sectionEnd);

        if (Pattern.compile("(?m)^  search-mode:").matcher(settingsBody).find()) {
            return content;
        }

        String block =
                "\n  # How the player search takes the phrase from the player" +
                "\n  # \"CHAT_ONLY\" - always asks for the phrase in chat (works on every server version)" +
                "\n  # \"CHAT_AND_SIGN\" - uses the sign editor on 1.20+ servers, chat on older ones (1.16 - 1.19)" +
                "\n  search-mode: \"CHAT_AND_SIGN\"";

        Matcher anchorMatcher = Pattern.compile("(?m)^  metrics:.*$").matcher(settingsBody);
        boolean anchored = anchorMatcher.find();
        if (!anchored) {
            anchorMatcher = Pattern.compile("(?m)^  lang:.*$").matcher(settingsBody);
            anchored = anchorMatcher.find();
        }
        int insertAt = anchored ? sectionStart + anchorMatcher.end() : sectionStart;
        return content.substring(0, insertAt) + block + content.substring(insertAt);
    }

    /**
     * v1.4: makes sure an existing {@code sounds.yml} contains the global {@code volume} and
     * {@code pitch} playback modifiers (older files only stored the sound names).
     */
    private void migrateSoundsFile(File dataFolder) {
        File soundsFile = new File(dataFolder, "sounds.yml");
        if (!soundsFile.exists()) return;

        String content;
        try {
            content = new String(Files.readAllBytes(soundsFile.toPath()), StandardCharsets.UTF_8)
                    .replace("\r\n", "\n");
        } catch (IOException e) {
            log.severe("[ConfigMigrator] Cannot read sounds.yml: " + e.getMessage());
            return;
        }

        String migrated = addSoundsPlaybackModifiers(content);
        if (migrated.equals(content)) return;

        try {
            Files.write(soundsFile.toPath(), migrated.getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
            log.info("Migrated sounds.yml (added the 1.4 volume/pitch playback modifiers)");
        } catch (IOException e) {
            log.severe("[ConfigMigrator] Failed to save migrated sounds.yml: " + e.getMessage());
        }
    }

    static String addSoundsPlaybackModifiers(String content) {
        boolean hasVolume = Pattern.compile("(?m)^volume:").matcher(content).find();
        boolean hasPitch = Pattern.compile("(?m)^pitch:").matcher(content).find();
        if (hasVolume && hasPitch) return content;

        StringBuilder prefix = new StringBuilder();
        if (!content.contains("Global playback modifiers")) {
            prefix.append("# Global playback modifiers (1.0 = default). Values <= 0 fall back to 1.0\n");
        }
        if (!hasVolume) prefix.append("volume: 1.0\n");
        if (!hasPitch) prefix.append("pitch: 1.0\n");
        return prefix + content;
    }

    /** Reads the "version: X.Y" line from raw YAML text. Returns null if absent. */
    private String detectVersion(String content) {
        for (String line : content.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("version:")) {
                String val = trimmed.substring("version:".length()).trim();
                int commentIdx = val.indexOf('#');
                if (commentIdx >= 0) val = val.substring(0, commentIdx).trim();
                if (!val.isEmpty()) return val;
            }
        }
        return null;
    }

    private int compareVersions(String a, String b) {
        String[] pa = a.split("[.\\-]");
        String[] pb = b.split("[.\\-]");
        int len = Math.max(pa.length, pb.length);
        for (int i = 0; i < len; i++) {
            int ia = i < pa.length ? parseIntSafe(pa[i]) : 0;
            int ib = i < pb.length ? parseIntSafe(pb[i]) : 0;
            if (ia != ib) return ia - ib;
        }
        return 0;
    }

    private int parseIntSafe(String s) {
        try { return Integer.parseInt(s.replaceAll("[^0-9]", "")); }
        catch (NumberFormatException e) { return 0; }
    }

    private void backupFile(File src, File dst) {
        try {
            dst.getParentFile().mkdirs();
            Files.copy(src.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            log.warning("[ConfigMigrator] Could not back up " + src.getName() + ": " + e.getMessage());
        }
    }

    private void backupFileIfExists(File src, File dst) {
        if (src.exists()) backupFile(src, dst);
    }
}
