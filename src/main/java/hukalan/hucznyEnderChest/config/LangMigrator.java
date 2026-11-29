package hukalan.hucznyEnderChest.config;

import hukalan.hucznyEnderChest.Main;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks existing lang files on disk and inserts any keys that were added
 * in a newer plugin version and are not yet present.
 *
 * Keys added per version:
 *  v1.2: messages.update  (list under messages:)
 */
public class LangMigrator {

    private static final String MODRINTH_LINK = "[&aModrinth](https://modrinth.com/plugin/hucznyenderchest/version/{new})";
    private static final String GITHUB_LINK = "[&fGitHub](https://github.com/hxnrys/HucznyEnderChest/releases/tag/{new})";

    private final Main plugin;
    private final Logger log;

    public LangMigrator(Main plugin) {
        this.plugin = plugin;
        this.log = plugin.getLogger();
    }

    public void migrate() {
        File dataFolder = plugin.getDataFolder();
        migrateFile(new File(dataFolder, "lang/en.yml"), "en");
        migrateFile(new File(dataFolder, "lang/pl.yml"), "pl");
    }

    private void migrateFile(File langFile, String locale) {
        if (!langFile.exists()) return;

        String content;
        try {
            content = new String(Files.readAllBytes(langFile.toPath()), StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.severe("[LangMigrator] Cannot read " + langFile.getName() + ": " + e.getMessage());
            return;
        }

        boolean changed = false;

        // --- v1.2: messages.update ---
        if (!hasKeyUnderMessages(content, "update:")) {
            String block = locale.equals("pl") ? UPDATE_BLOCK_PL : UPDATE_BLOCK_EN;
            // Insert before the FIRST `  migration:` that appears AFTER `messages:`
            int messagesIdx = content.indexOf("messages:");
            if (messagesIdx >= 0) {
                int migrationIdx = content.indexOf("  migration:", messagesIdx);
                if (migrationIdx >= 0) {
                    content = content.substring(0, migrationIdx) + block + "\n" + content.substring(migrationIdx);
                    changed = true;
                } else {
                    // No migration block under messages — append at end
                    content = content + "\n" + block;
                    changed = true;
                }
            }
        } else if (!content.contains("](http")) {
            // Upgrade plain-text Modrinth / GitHub from earlier v1.2 test builds to clickable links
            String updated = content
                    .replace("&aModrinth &7or &fGitHub", MODRINTH_LINK + " &7or " + GITHUB_LINK)
                    .replace("&aModrinth &7lub &fGitHub", MODRINTH_LINK + " &7lub " + GITHUB_LINK);
            if (!updated.equals(content)) {
                content = updated;
                changed = true;
            }
        }

        if (changed) {
            try {
                Files.write(langFile.toPath(), content.getBytes(StandardCharsets.UTF_8),
                        StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
            } catch (IOException e) {
                log.severe("[LangMigrator] Failed to save " + langFile.getName() + ": " + e.getMessage());
            }
        }
    }

    /**
     * Check if a 2-space-indented key exists under the "messages:" section,
     * and NOT under "commands:" or other top-level sections.
     */
    private boolean hasKeyUnderMessages(String content, String key) {
        int messagesIdx = content.indexOf("messages:");
        if (messagesIdx < 0) return false;

        // Find the range of the messages section (until next top-level key or EOF)
        String afterMessages = content.substring(messagesIdx);
        // A top-level key is a line starting with a non-space character (excluding the first line)
        Pattern topLevel = Pattern.compile("(?m)^[a-zA-Z]");
        Matcher m = topLevel.matcher(afterMessages);
        // Skip the first match (which is "messages:" itself)
        int endIdx;
        if (m.find() && m.find()) {
            endIdx = m.start();
        } else {
            endIdx = afterMessages.length();
        }
        String messagesSection = afterMessages.substring(0, endIdx);
        return messagesSection.contains("  " + key);
    }

    // Raw YAML blocks — written exactly as they should appear in the lang file
    private static final String UPDATE_BLOCK_EN =
            "  update:\n" +
            "    - \"\"\n" +
            "    - \"\u00268\u00BB \u00267A new update is \u0026aavailable \u00267for \u0026eHucznyEnderChest\u00267!\"\n" +
            "    - \"\u00268\u00BB \u00267If you insist on staying on this version, \u0026cdisable \u00267this pop-up in \u0026fconfig.yml\u00267,\"\n" +
            "    - \"\u00268\u00BB \u00267Otherwise, install new version \u00268(\u0026a{new}\u00268) \u00267from " + MODRINTH_LINK + " \u00267or " + GITHUB_LINK + " \u00267instead of using an old one! \u00268(\u0026c{old}\u00268)\"\n" +
            "    - \"\"";

    private static final String UPDATE_BLOCK_PL =
            "  update:\n" +
            "    - \"\"\n" +
            "    - \"\u00268\u00BB \u00267Dost\u0119pna jest \u0026anowa aktualizacja \u00267dla \u0026eHucznyEnderChest\u00267!\"\n" +
            "    - \"\u00268\u00BB \u00267Je\u015Bli chcesz zosta\u0107 na tej wersji, \u0026cwy\u0142\u0105cz \u00267to powiadomienie w \u0026fconfig.yml\u00267,\"\n" +
            "    - \"\u00268\u00BB \u00267W przeciwnym razie zainstaluj now\u0105 wersj\u0119 \u00268(\u0026a{new}\u00268) \u00267z " + MODRINTH_LINK + " \u00267lub " + GITHUB_LINK + " \u00267zamiast u\u017Cywa\u0107 starej! \u00268(\u0026c{old}\u00268)\"\n" +
            "    - \"\"";
}
