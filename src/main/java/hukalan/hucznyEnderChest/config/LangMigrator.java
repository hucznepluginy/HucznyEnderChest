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
 *  v1.4: commands.clear, messages.protect.*, messages.clear.*,
 *        messages.migration.known-errors.type-only-from, messages.reload-warnings,
 *        messages.help entry for /aec clear
 *  v1.5: messages.migration.nothing-to-migrate
 *  v1.6: messages.search.player.chat.*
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

        String migrated = migrateContent(content, locale);
        if (migrated.equals(content)) return;

        try {
            Files.write(langFile.toPath(), migrated.getBytes(StandardCharsets.UTF_8),
                    StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING);
        } catch (IOException e) {
            log.severe("[LangMigrator] Failed to save " + langFile.getName() + ": " + e.getMessage());
        }
    }

    /**
     * Applies every version specific language migration to raw {@code lang/*.yml} text.
     *
     * <p>A pure string operation (no file access, no plugin instance), so the migration can be
     * unit tested. Returns the input unchanged when the file already contains every key.</p>
     *
     * @param content raw YAML text of a language file
     * @param locale  {@code "en"} or {@code "pl"} - decides the language of the inserted messages
     */
    static String migrateContent(String content, String locale) {
        // --- v1.2: messages.update ---
        if (!hasKeyInSection(content, "messages:", "update:")) {
            String block = locale.equals("pl") ? UPDATE_BLOCK_PL : UPDATE_BLOCK_EN;
            int messagesIdx = content.indexOf("messages:");
            if (messagesIdx >= 0) {
                int migrationIdx = content.indexOf("  migration:", messagesIdx);
                if (migrationIdx >= 0) {
                    content = content.substring(0, migrationIdx) + block + "\n" + content.substring(migrationIdx);
                } else {
                    content = content + "\n" + block;
                }
            }
        } else if (!content.contains("](http")) {
            content = content
                    .replace("&aModrinth &7or &fGitHub", MODRINTH_LINK + " &7or " + GITHUB_LINK)
                    .replace("&aModrinth &7lub &fGitHub", MODRINTH_LINK + " &7lub " + GITHUB_LINK);
        }

        // --- v1.3: commands.search, commands.search-strict, commands.search-shulker ---
        String commandsAdd = buildMissingCommandLines(content, locale);
        if (!commandsAdd.isEmpty()) {
            content = insertAtEndOfCommandsSection(content, commandsAdd);
        }

        // --- v1.3: messages.search ---
        if (!hasKeyInSection(content, "messages:", "search:")) {
            String searchBlock = locale.equals("pl") ? SEARCH_MESSAGES_BLOCK_PL : SEARCH_MESSAGES_BLOCK_EN;
            if (!content.endsWith("\n")) {
                content = content + "\n";
            }
            content = content + searchBlock;
        }

        // --- v1.4: messages.protect ---
        if (!hasKeyInSection(content, "messages:", "protect:")) {
            String protectBlock = locale.equals("pl") ? PROTECT_MESSAGES_BLOCK_PL : PROTECT_MESSAGES_BLOCK_EN;
            int messagesIdx = content.indexOf("messages:");
            if (messagesIdx >= 0) {
                int dbNotLoadedIdx = content.indexOf("  database-not-loaded:", messagesIdx);
                if (dbNotLoadedIdx >= 0) {
                    content = content.substring(0, dbNotLoadedIdx) + protectBlock + "\n" + content.substring(dbNotLoadedIdx);
                } else {
                    if (!content.endsWith("\n")) content += "\n";
                    content += protectBlock + "\n";
                }
            }
        }

        // --- v1.4: messages.migration.known-errors.type-only-from ---
        if (!content.contains("type-only-from:")) {
            String typeOnlyFromLine = locale.equals("pl")
                    ? "      type-only-from: \"&8» &7Ten typ bazy danych może jedynie zostać użyty jako &fźródło &7danych, nie jako &fdocelowy typ&7.\""
                    : "      type-only-from: \"&8» &7This database type can only be used as &fsource &7of data, not the &fdestination&7.\"";
            Matcher m = Pattern.compile("(?m)^      unknow:.*$").matcher(content);
            if (m.find()) {
                content = content.substring(0, m.end()) + "\n" + typeOnlyFromLine + content.substring(m.end());
            }
        }

        // --- v1.4: messages.clear ---
        if (!hasKeyInSection(content, "messages:", "clear:")) {
            String clearBlock = locale.equals("pl") ? CLEAR_MESSAGES_BLOCK_PL : CLEAR_MESSAGES_BLOCK_EN;
            int messagesIdx = content.indexOf("messages:");
            if (messagesIdx >= 0) {
                int permIdx = content.indexOf("  permission:", messagesIdx);
                if (permIdx >= 0) {
                    content = content.substring(0, permIdx) + clearBlock + "\n" + content.substring(permIdx);
                } else {
                    if (!content.endsWith("\n")) content += "\n";
                    content += clearBlock + "\n";
                }
            }
        }

        // --- v1.4: messages.reload-warnings ---
        content = addReloadWarningsIfMissing(content, locale);

        // --- v1.4: messages.help entry for /aec clear ---
        content = addClearHelpLineIfMissing(content, locale);

        // --- v1.5: messages.migration.nothing-to-migrate ---
        content = addMigrationNothingToMigrateIfMissing(content, locale);

        // --- v1.6: messages.search.player.chat ---
        content = addSearchChatPromptIfMissing(content, locale);

        return content;
    }

    /**
     * v1.6: adds {@code messages.search.player.chat} (the chat prompt shown while the player types
     * the search phrase) to language files that only describe the sign editor. The block is
     * inserted right before {@code messages.search.player.not-found} to mirror the shipped layout,
     * or at the end of the {@code player} section when that key is missing.
     */
    private static String addSearchChatPromptIfMissing(String content, String locale) {
        int messagesIdx = content.indexOf("messages:");
        if (messagesIdx < 0) return content;

        Matcher searchMatcher = Pattern.compile("(?m)^  search:").matcher(content);
        if (!searchMatcher.find(messagesIdx)) return content;

        Matcher playerMatcher = Pattern.compile("(?m)^    player:").matcher(content);
        if (!playerMatcher.find(searchMatcher.end())) return content;

        int playerStart = playerMatcher.end();
        Matcher nextKey = Pattern.compile("(?m)^(?:  |    )[a-zA-Z0-9_-]+:").matcher(content);
        int playerEnd = nextKey.find(playerStart) ? nextKey.start() : content.length();
        String playerBody = content.substring(playerStart, playerEnd);

        if (Pattern.compile("(?m)^      chat:").matcher(playerBody).find()) return content;

        String block = "pl".equals(locale) ? SEARCH_CHAT_BLOCK_PL : SEARCH_CHAT_BLOCK_EN;

        Matcher notFoundMatcher = Pattern.compile("(?m)^      not-found:").matcher(playerBody);
        if (notFoundMatcher.find()) {
            int insertAt = playerStart + notFoundMatcher.start();
            return content.substring(0, insertAt) + block + "\n" + content.substring(insertAt);
        }

        int insertAt = playerStart + stripTrailing(playerBody).length();
        return content.substring(0, insertAt) + "\n" + block + content.substring(insertAt);
    }

    /**
     * Java 8 compatible equivalent of {@code String#stripTrailing()} (which is Java 11+).
     * Everything after the last non-whitespace character is dropped.
     */
    static String stripTrailing(String value) {
        if (value == null) return "";
        int end = value.length();
        while (end > 0 && Character.isWhitespace(value.charAt(end - 1))) {
            end--;
        }
        return value.substring(0, end);
    }

    /**
     * v1.5: adds {@code messages.migration.nothing-to-migrate}, so a migration from an empty
     * source no longer reports a plain success. The key is inserted inside the
     * {@code messages.migration} section (after its last flat key), never into a neighbouring
     * section such as {@code messages.clear}.
     */
    private static String addMigrationNothingToMigrateIfMissing(String content, String locale) {
        if (content.contains("nothing-to-migrate:")) return content;

        int messagesIdx = content.indexOf("messages:");
        if (messagesIdx < 0) return content;

        Matcher migrationMatcher = Pattern.compile("(?m)^  migration:").matcher(content);
        if (!migrationMatcher.find(messagesIdx)) return content;

        // The section ends at the next two-space key (clear:, permission:, ...)
        Matcher nextKey = Pattern.compile("(?m)^  [a-zA-Z0-9_-]+:").matcher(content);
        int sectionEnd = nextKey.find(migrationMatcher.end()) ? nextKey.start() : content.length();
        String section = content.substring(migrationMatcher.end(), sectionEnd);

        Matcher anchor = Pattern.compile("(?m)^    (usage|success|failed):.*$").matcher(section);
        if (!anchor.find()) return content;
        int anchorEnd;
        do {
            anchorEnd = anchor.end();
        } while (anchor.find());

        String line = locale.equals("pl")
                ? "    nothing-to-migrate: \"&8» &7Nie ma czego migrować: źródło &c%previous% &7jest puste, więc &a%new% &7zostało bez zmian.\""
                : "    nothing-to-migrate: \"&8» &7Nothing to migrate: the &c%previous% &7source has no enderchest data, so &a%new% &7was left unchanged.\"";

        int insertAt = migrationMatcher.end() + anchorEnd;
        return content.substring(0, insertAt) + "\n" + line + content.substring(insertAt);
    }

    /**
     * v1.4: adds {@code messages.reload-warnings} right after {@code messages.reload}, so old
     * language files can report config warnings from {@code /aec reload}.
     */
    private static String addReloadWarningsIfMissing(String content, String locale) {
        if (hasKeyInSection(content, "messages:", "reload-warnings:")) return content;

        int messagesIdx = content.indexOf("messages:");
        if (messagesIdx < 0) return content;

        // commands.reload exists as well - only the messages one is the insertion anchor
        Matcher reloadMatcher = Pattern.compile("(?m)^  reload:.*$").matcher(content);
        if (!reloadMatcher.find(messagesIdx)) return content;

        String line = locale.equals("pl")
                ? "  reload-warnings: \"&8» &eKonfiguracja przeładowana, ale znaleziono &c%warnings% &eostrzeżeń - sprawdź konsolę.\""
                : "  reload-warnings: \"&8» &eConfiguration reloaded, but &c%warnings% warning(s) &ewere found - check the console.\"";

        return content.substring(0, reloadMatcher.end()) + "\n" + line + content.substring(reloadMatcher.end());
    }

    /**
     * v1.4: adds the {@code /aec clear} entry to {@code messages.help} when an old language file
     * still lists only the pre-1.4 commands. The command name is taken from
     * {@code commands.clear}, so a renamed command is respected.
     */
    private static String addClearHelpLineIfMissing(String content, String locale) {
        String clearCommand = readCommandsValue(content, "clear", locale.equals("pl") ? "wyczysc" : "clear");

        int messagesIdx = content.indexOf("messages:");
        if (messagesIdx < 0) return content;

        Matcher helpMatcher = Pattern.compile("(?m)^  help:").matcher(content);
        if (!helpMatcher.find(messagesIdx)) return content;

        int helpStart = helpMatcher.end();
        Matcher nextKey = Pattern.compile("(?m)^  [a-zA-Z0-9_-]+:").matcher(content);
        int helpEnd = nextKey.find(helpStart) ? nextKey.start() : content.length();
        String helpBody = content.substring(helpStart, helpEnd);

        if (Pattern.compile("(?i)" + Pattern.quote(clearCommand)).matcher(helpBody).find()) {
            return content;
        }

        String line = locale.equals("pl")
                ? "    - \"&7 &8» &e/aec &7" + clearCommand + " [gracz | *] &8- &fCzyści enderchest gracza (lub wszystkich graczy *)\""
                : "    - \"&7 &8» &e/aec &7" + clearCommand + " [player | *] &8- &fClears player's enderchest (or all players *)\"";

        Matcher entries = Pattern.compile("(?m)^    - .*$").matcher(helpBody);
        int lastEntryStart = -1;
        String lastEntry = null;
        while (entries.find()) {
            lastEntryStart = entries.start();
            lastEntry = entries.group();
        }
        if (lastEntryStart < 0 || lastEntry == null) return content;

        boolean lastIsSpacer = "- \"\"".equals(lastEntry.trim());
        if (lastIsSpacer) {
            int insertAt = helpStart + lastEntryStart;
            return content.substring(0, insertAt) + line + "\n" + content.substring(insertAt);
        }
        int insertAt = helpStart + lastEntryStart + lastEntry.length();
        return content.substring(0, insertAt) + "\n" + line + content.substring(insertAt);
    }

    /** Reads a command alias from the {@code commands:} section of a language file. */
    private static String readCommandsValue(String content, String key, String fallback) {
        int commandsIdx = content.indexOf("commands:");
        if (commandsIdx < 0) return fallback;

        int messagesIdx = content.indexOf("messages:", commandsIdx);
        String commandsBody = messagesIdx > commandsIdx
                ? content.substring(commandsIdx, messagesIdx)
                : content.substring(commandsIdx);

        Matcher m = Pattern.compile("(?m)^  " + Pattern.quote(key) + ":\\s*(.+)$").matcher(commandsBody);
        if (!m.find()) return fallback;

        String value = m.group(1).trim();
        if (value.length() > 1 && value.startsWith("\"") && value.endsWith("\"")) {
            value = value.substring(1, value.length() - 1);
        }
        value = value.trim();
        return value.isEmpty() ? fallback : value;
    }

    static String buildMissingCommandLines(String content, String locale) {
        StringBuilder sb = new StringBuilder();
        boolean isPl = "pl".equals(locale);
        if (!hasKeyInSection(content, "commands:", "search:")) {
            sb.append("  search: \"").append(isPl ? "szukaj" : "search").append("\"\n");
        }
        if (!hasKeyInSection(content, "commands:", "clear:")) {
            sb.append("  clear: \"").append(isPl ? "wyczysc" : "clear").append("\"\n");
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

    static String insertAtEndOfCommandsSection(String content, String addition) {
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

    static boolean hasKeyInSection(String content, String sectionHeader, String key) {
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
    private static final String SEARCH_CHAT_BLOCK_EN =
            "      chat:\n" +
            "        loop:\n" +
            "          title: \"\u00268\u2630 \u00266\u0026l\uA731\u1D07\u1D00\u0280\u1D04\u029C\u026A\u0274\u0262 \u00268\u2630\"\n" +
            "          subtitle: \"\u00267Type the phrase to search in chat...\"\n" +
            "          actionbar: \"\"\n" +
            "          duration:\n" +
            "            fade-in: 0\n" +
            "            fade-out: 0\n" +
            "            stay: 30";

    private static final String SEARCH_CHAT_BLOCK_PL =
            "      chat:\n" +
            "        loop:\n" +
            "          title: \"\u00268\u2630 \u00266\u0026l\u1D21\u028F\uA731\u1D22\u1D1C\u1D0B\u026A\u1D21\u1D00\u0274\u026A\u1D07 \u00268\u2630\"\n" +
            "          subtitle: \"\u00267Wpisz fraz\u0119 do wyszukania na czacie...\"\n" +
            "          actionbar: \"\"\n" +
            "          duration:\n" +
            "            fade-in: 0\n" +
            "            fade-out: 0\n" +
            "            stay: 30";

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

    private static final String PROTECT_MESSAGES_BLOCK_EN =
            "  protect:\n" +
            "    cooldown: \"&8» &7Wait a bit before opening that enderchest again!\"\n" +
            "    disable-commands: \"&8» &7You can't use commands while having an enderchest open.\"\n" +
            "    disable-chat: \"&8» &7You can't use chat while having an enderchest open.\"\n" +
            "    disable-walking: \"&8» &7You can't walk while having an enderchest open.\"\n" +
            "    disable-creative: \"&8» &7You can't open enderchest while in creative mode.\"";

    private static final String PROTECT_MESSAGES_BLOCK_PL =
            "  protect:\n" +
            "    cooldown: \"&8» &7Poczekaj chwilę, zanim ponownie otworzysz tego enderchesta!\"\n" +
            "    disable-commands: \"&8» &7Nie możesz używać komend mając otwartego enderchest.\"\n" +
            "    disable-chat: \"&8» &7Nie możesz pisać na czacie mając otwartego enderchest.\"\n" +
            "    disable-walking: \"&8» &7Nie możesz chodzić mając otwartego enderchest.\"\n" +
            "    disable-creative: \"&8» &7Nie możesz otwierać enderchest w trybie kreatywnym.\"";

    private static final String CLEAR_MESSAGES_BLOCK_EN =
            "  clear:\n" +
            "    success: \"&8» &7Succesfully cleared &f{player}'s &7all enderchests. &8(on currently active database)\"\n" +
            "    success-all: \"&8» &7Succesfully cleared &fall players' &7all enderchests. &8(on currently active database)\"\n" +
            "    failed: \"\"\n" +
            "    only-console: \"&8» &7For safety, only console can use &c/aec clear *\"\n" +
            "    usage: \"&8» &7Correct ussage: &c/aec clear [player | *]\"";

    private static final String CLEAR_MESSAGES_BLOCK_PL =
            "  clear:\n" +
            "    success: \"&8» &7Pomyślnie wyczyszczono wszystkie enderchesty gracza &f{player}&7. &8(na aktualnej bazie danych)\"\n" +
            "    success-all: \"&8» &7Pomyślnie wyczyszczono wszystkie enderchesty &fwszystkich graczy&7. &8(na aktualnej bazie danych)\"\n" +
            "    failed: \"\"\n" +
            "    only-console: \"&8» &7Dla bezpieczeństwa, tylko konsola może użyć &c/aec wyczysc *\"\n" +
            "    usage: \"&8» &7Poprawne użycie: &c/aec wyczysc [gracz | *]\"";
}
