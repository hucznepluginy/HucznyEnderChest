package hukalan.hucznyEnderChest.config;

import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Checks existing lang files on disk and inserts any keys that were added
 * in newer plugin versions and are not yet present.
 *
 * Keys added per version:
 *  v1.2: messages.update  (list under messages:)
 *  v1.3: commands.search, commands.search-strict, commands.search-shulker, messages.search.*
 */
public class LangMigrator {

    private static final String MODRINTH_LINK = "[&aModrinth](https://modrinth.com/plugin/hucznyenderchest/version/{new})";
    private static final String GITHUB_LINK = "[&fGitHub](https://github.com/hxnrys/HucznyEnderChest/releases/tag/{new})";

    private final Plugin plugin;
    private final Logger log;

    public LangMigrator(Plugin plugin) {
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
            content = new String(Files.readAllBytes(langFile.toPath()), StandardCharsets.UTF_8)
                    .replace("\r\n", "\n");
        } catch (IOException e) {
            log.severe("[LangMigrator] Cannot read " + langFile.getName() + ": " + e.getMessage());
            return;
        }

        boolean changed = false;

        // --- v1.2: messages.update ---
        if (!hasKeyInSection(content, "messages:", "update:")) {
            String block = locale.equals("pl") ? UPDATE_BLOCK_PL : UPDATE_BLOCK_EN;
            int messagesIdx = content.indexOf("messages:");
            if (messagesIdx >= 0) {
                int migrationIdx = content.indexOf("  migration:", messagesIdx);
                if (migrationIdx >= 0) {
                    content = content.substring(0, migrationIdx) + block + "\n" + content.substring(migrationIdx);
                    changed = true;
                } else {
                    content = content + "\n" + block;
                    changed = true;
                }
            }
        } else if (!content.contains("](http")) {
            String updated = content
                    .replace("&aModrinth &7or &fGitHub", MODRINTH_LINK + " &7or " + GITHUB_LINK)
                    .replace("&aModrinth &7lub &fGitHub", MODRINTH_LINK + " &7lub " + GITHUB_LINK);
            if (!updated.equals(content)) {
                content = updated;
                changed = true;
            }
        }

        // --- v1.3: commands.search, commands.search-strict, commands.search-shulker ---
        String commandsAdd = buildMissingCommandLines(content, locale);
        if (!commandsAdd.isEmpty()) {
            String updated = insertAtEndOfCommandsSection(content, commandsAdd);
            if (!updated.equals(content)) {
                content = updated;
                changed = true;
            }
        }

        // --- v1.3: messages.search ---
        if (!hasKeyInSection(content, "messages:", "search:")) {
            String searchBlock = locale.equals("pl") ? SEARCH_MESSAGES_BLOCK_PL : SEARCH_MESSAGES_BLOCK_EN;
            if (!content.endsWith("\n")) {
                content = content + "\n";
            }
            content = content + searchBlock;
            changed = true;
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

    private String buildMissingCommandLines(String content, String locale) {
        StringBuilder sb = new StringBuilder();
        boolean isPl = "pl".equals(locale);
        if (!hasKeyInSection(content, "commands:", "search:")) {
            sb.append("  search: \"").append(isPl ? "szukaj" : "search").append("\"\n");
        }
        if (!hasKeyInSection(content, "commands:", "search-strict:")) {
            sb.append("  search-strict: \"").append(isPl ? "-dokladnie" : "-strict").append("\"\n");
        }
        if (!hasKeyInSection(content, "commands:", "search-shulker:")
                && !hasKeyInSection(content, "commands:", "serach-shulker:")) {
            sb.append("  search-shulker: \"").append(isPl ? "-wshulkerach" : "-seeinsideshulker").append("\"\n");
        }
        return sb.toString();
    }

    private String insertAtEndOfCommandsSection(String content, String addition) {
        int cmdIdx = content.indexOf("commands:");
        if (cmdIdx < 0) return content;

        int msgIdx = content.indexOf("messages:", cmdIdx);
        int insertPos;
        if (msgIdx >= 0) {
            // Insert before `# Messages Settings` comment if present right above `messages:`
            int lineStart = msgIdx;
            int prevNewline = content.lastIndexOf('\n', msgIdx - 1);
            if (prevNewline >= cmdIdx) {
                String prevLine = content.substring(prevNewline + 1, msgIdx).trim();
                if (prevLine.startsWith("#")) {
                    lineStart = prevNewline + 1;
                }
            }
            insertPos = lineStart;
        } else {
            insertPos = content.length();
        }

        String before = content.substring(0, insertPos);
        if (!before.endsWith("\n")) {
            addition = "\n" + addition;
        }
        return before + addition + content.substring(insertPos);
    }

    private boolean hasKeyInSection(String content, String sectionHeader, String key) {
        int sectionIdx = content.indexOf(sectionHeader);
        if (sectionIdx < 0) return false;

        String afterSection = content.substring(sectionIdx);
        Pattern topLevel = Pattern.compile("(?m)^[a-zA-Z]");
        Matcher m = topLevel.matcher(afterSection);
        int endIdx;
        if (m.find() && m.find()) {
            endIdx = m.start();
        } else {
            endIdx = afterSection.length();
        }
        String sectionBody = afterSection.substring(0, endIdx);
        return Pattern.compile("(?m)^  " + Pattern.quote(key)).matcher(sectionBody).find();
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

    private static final String SEARCH_MESSAGES_BLOCK_EN =
            "  search:\n" +
            "    player:\n" +
            "      sign:\n" +
            "        - \"\"\n" +
            "        - \"^^^^^^^^\"\n" +
            "        - \"Enter phrase\"\n" +
            "        - \"To search\"\n" +
            "      not-found: \"\u00268\u00BB \u00267No items were found with that name.\"\n" +
            "      success:\n" +
            "        title: \"\u00267\\n\u00268----[ \u00266\u0026lSEARCH RESULTS:\u0026r \u00268]----\\n\u00267\"\n" +
            "        # %item_name%, %item_id%\n" +
            "        # %enderchest_id%, %enderchest_name%\n" +
            "        # %slot%\n" +
            "        results: \"\u00268\u00BB \u0026e%item_name% \u00268| \u0026eEnderchest: \u0026f%enderchest_id% \u0026eSlot\u00268: \u0026f%slot% \u00267\"\n" +
            "        footer: \"\u00267\"\n" +
            "    admin:\n" +
            "      usage: \"\u00268\u00BB \u00267Hold an item in your hand or provide a search phrase: \u0026c/aec search <item>\"\n" +
            "      not-found: \"\u00268\u00BB \u00267No items were found with that name.\"\n" +
            "      progress:\n" +
            "        bossbar:\n" +
            "          color: \"YELLOW\"\n" +
            "          type: \"PROGRESS\"\n" +
            "          value: \"%progress_percentage%\"\n" +
            "          text: \"\u00267Searching players... \u0026f%time_elapsed% \u00268| \u0026e%progress_searched%\u00267/%progress_total% \u0026e%progress_percentage%\u00267%\"\n" +
            "      success:\n" +
            "        title: \"\u00267\\n\u00268----[ \u00266\u0026lSEARCH RESULTS:\u0026r \u00268]----\\n\u00267\"\n" +
            "        per-player:\n" +
            "          pattern: \"\u00268* \u00266%player%:\\n%results%\"\n" +
            "          results: \"\u00268\u00BB \u0026e%item_name% \u00268| \u0026eEnderchest: \u0026f%enderchest_id% \u0026eSlot\u00268: \u0026f%slot% \u00267\\n\"\n" +
            "        footer: \"\u00267\"\n";

    private static final String SEARCH_MESSAGES_BLOCK_PL =
            "  search:\n" +
            "    player:\n" +
            "      sign:\n" +
            "        - \"\"\n" +
            "        - \"^^^^^^^^\"\n" +
            "        - \"Wprowad\u017A fraz\u0119\"\n" +
            "        - \"Do wyszukania\"\n" +
            "      not-found: \"\u00268\u00BB \u00267\u017Badne itemy nie zosta\u0142y znalezione.\"\n" +
            "      success:\n" +
            "        title: \"\u00267\\n\u00268----[ \u00266\u0026lWYNIKI WYSZUKIWANIA:\u0026r \u00268]----\\n\u00267\"\n" +
            "        # %item_name%, %item_id%\n" +
            "        # %enderchest_id%, %enderchest_name%\n" +
            "        # %slot%\n" +
            "        results: \"\u00268\u00BB \u0026e%item_name% \u00268| \u0026eEnderchest: \u0026f%enderchest_id% \u0026eSlot\u00268: \u0026f%slot% \u00267\"\n" +
            "        footer: \"\u00267\"\n" +
            "    admin:\n" +
            "      usage: \"\u00268\u00BB \u00267Trzymaj przedmiot w \u0142apce lub podaj fraz\u0119 do wyszukania: \u0026c/aec szukaj <item>\"\n" +
            "      not-found: \"\u00268\u00BB \u00267\u017Badne itemy z tak\u0105 nazw\u0105 nie zosta\u0142y znalezione.\"\n" +
            "      progress:\n" +
            "        bossbar:\n" +
            "          color: \"YELLOW\"\n" +
            "          type: \"PROGRESS\"\n" +
            "          value: \"%progress_percentage%\"\n" +
            "          text: \"\u00267Wyszukiwanie graczy... \u0026f%time_elapsed% \u00268| \u0026e%progress_searched%\u00267/%progress_total% \u0026e%progress_percentage%\u00267%\"\n" +
            "      success:\n" +
            "        title: \"\u00267\\n\u00268----[ \u00266\u0026lWYNIKI WYSZUKIWANIA:\u0026r \u00268]----\\n\u00267\"\n" +
            "        per-player:\n" +
            "          pattern: \"\u00268* \u00266%player%:\\n%results%\"\n" +
            "          results: \"\u00268\u00BB \u0026e%item_name% \u00268| \u0026eEnderchest: \u0026f%enderchest_id% \u0026eSlot\u00268: \u0026f%slot% \u00267\\n\"\n" +
            "        footer: \"\u00267\"\n";
}
