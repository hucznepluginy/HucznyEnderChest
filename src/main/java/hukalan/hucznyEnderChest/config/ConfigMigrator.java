package hukalan.hucznyEnderChest.config;

import hukalan.hucznyEnderChest.Main;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.logging.Logger;

/**
 * Handles automatic migration of config.yml when the plugin version changes.
 *
 * Logic:
 *  - If config.yml has no "version" key → it was created by v1.0 or v1.1 (unknown)
 *    → back up into backups/unknown/, add missing v1.2 keys, set version: 1.2
 *  - If config.yml has version < 1.2 → back up into backups/v{ver}/, migrate
 *  - If config.yml has version >= 1.2 → nothing to do
 *
 * Future versions: add new else-if blocks for 1.2 → 1.3, etc.
 */
public class ConfigMigrator {

    private static final String TARGET_VERSION = "1.2";
    private final Main plugin;
    private final Logger log;

    public ConfigMigrator(Main plugin) {
        this.plugin = plugin;
        this.log = plugin.getLogger();
    }

    public void migrate() {
        File dataFolder = plugin.getDataFolder();
        File configFile = new File(dataFolder, "config.yml");
        if (!configFile.exists()) return; // saveDefaultConfig() will handle it

        String content;
        try {
            content = new String(Files.readAllBytes(configFile.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.severe("[ConfigMigrator] Cannot read config.yml: " + e.getMessage());
            return;
        }

        // Detect current version via simple string search
        String detectedVersion = detectVersion(content);

        // Compare versions; null means no version key (pre-1.2)
        if (detectedVersion != null && compareVersions(detectedVersion, TARGET_VERSION) >= 0) {
            return; // already up to date
        }

        String oldLabel = detectedVersion == null ? "unknown" : detectedVersion;

        // --- Create backup in backups/<oldLabel>/ ---
        File backupsDir = new File(dataFolder, "backups");
        File backupSlot = new File(backupsDir, oldLabel);
        if (!backupSlot.exists()) backupSlot.mkdirs();

        // Copy all current config files into backup folder
        backupFile(configFile, new File(backupSlot, "config.yml"));
        backupFileIfExists(new File(dataFolder, "database.yml"), new File(backupSlot, "database.yml"));
        backupFileIfExists(new File(dataFolder, "sounds.yml"), new File(backupSlot, "sounds.yml"));
        backupFileIfExists(new File(dataFolder, "lang/en.yml"), new File(backupSlot, "lang/en.yml"));
        backupFileIfExists(new File(dataFolder, "lang/pl.yml"), new File(backupSlot, "lang/pl.yml"));

        // --- Apply text-level patches to config.yml ---
        boolean changed = false;

        // 1. Inject `version: 1.2` at the very top if missing
        if (detectedVersion == null) {
            content = "version: " + TARGET_VERSION + " # Don't touch, it's so that the config can now auto-update\n" + content;
            changed = true;
        } else {
            // Replace the old version line
            content = content.replaceFirst(
                    "(?m)^version:.*$",
                    "version: " + TARGET_VERSION + " # Don't touch, it's so that the config can now auto-update"
            );
            changed = true;
        }

        // 2. Inject settings.update-checker block if missing
        if (!content.contains("update-checker:")) {
            String ucBlock =
                    "  # Update Checker section\n" +
                    "  update-checker:\n" +
                    "    # Should the plugin check if there's new version available at the start of the server?\n" +
                    "    check-startup: true\n" +
                    "    # Should the plugin send a notification to the admins (players with hucznyenderchest.admin permission) about the new version available?\n" +
                    "    # Otherwise, only the console will see a pop-up\n" +
                    "    notify: true\n";

            // Insert after the `lang:` line inside settings block
            content = content.replaceFirst(
                    "(?m)(^  lang:.*$)",
                    "$1\n" + ucBlock.stripTrailing()
            );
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

    // -------------------------------------------------------------------------

    /** Reads the "version: X.Y" line from raw YAML text. Returns null if absent. */
    private String detectVersion(String content) {
        for (String line : content.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.startsWith("version:")) {
                String val = trimmed.substring("version:".length()).trim();
                // Strip inline comment
                int commentIdx = val.indexOf('#');
                if (commentIdx >= 0) val = val.substring(0, commentIdx).trim();
                if (!val.isEmpty()) return val;
            }
        }
        return null;
    }

    /**
     * Compares two dot-separated version strings.
     * Returns negative if a < b, 0 if equal, positive if a > b.
     */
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
