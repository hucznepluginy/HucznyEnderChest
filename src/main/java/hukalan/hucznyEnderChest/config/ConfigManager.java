package hukalan.hucznyEnderChest.config;

import hukalan.hucznyEnderChest.util.RangeUtil;
import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.event.EventPriority;
import org.bukkit.plugin.Plugin;

import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;

public class ConfigManager {

    /**
     * How the player search receives the phrase to look for ({@code settings.search-mode}).
     */
    public enum SearchMode {
        /** Only the chat prompt is used - works on every server version. */
        CHAT_ONLY,
        /** Sign editor on servers with the 1.20+ sign API, chat prompt everywhere else. */
        CHAT_AND_SIGN
    }

    private final Plugin plugin;

    private long switchCooldownMs;
    private long openCooldownMs;
    private boolean disableCommands;
    private boolean disableChat;
    private boolean disableWalking;
    private boolean disableCreative;

    /**
     * Replaced atomically on every {@link #load()} so async tasks (searches, permission
     * resolution) never observe a half-rebuilt collection during {@code /aec reload}.
     */
    private volatile Set<Material> blacklist = Collections.emptySet();
    private volatile List<String> loadWarnings = Collections.emptyList();

    private boolean listenToBlock;
    private boolean metricsEnabled = true;
    private EventPriority commandPriority = EventPriority.HIGHEST;
    private String langFileName;

    // sounds (from sounds.yml)
    private String soundClickLocked;
    private String soundOpen;
    private String soundClose;
    private String soundNext;
    private String soundPrevious;
    private float soundVolume = 1.0f;
    private float soundPitch = 1.0f;

    // messages (from lang file)
    private String cmdBypass;
    private String cmdHelp;
    private String cmdMigration;
    private String cmdReload;

    private List<String> msgHelp;
    private String msgUnknownPlayer;
    private String msgUnknownArgument;
    private String msgDatabaseNotLoaded;
    private String msgBlacklist;
    private String msgReload;
    private String msgReloadWarnings;
    private String msgMigrationSuccess;
    private String msgMigrationFailed;
    private String msgMigrationUsage;
    private String msgMigrationSameDatabases;
    private String msgMigrationUnknown;
    private String msgCantSeeOthers;
    private String msgCantModifyOthers;
    private String msgCantSeeExempt;
    private String msgCantModifyExempt;
    private String msgCantOpen;
    private String msgCantUseFastCommand;
    private String msgCantUseCommands;
    private String msgCantUseUnlock;

    // v1.2 fields
    private List<String> msgUpdate;
    private boolean updateCheckerEnabled;
    private boolean updateCheckerNotify;

    // v1.3 fields
    private boolean selectorEnabled;
    private String cmdSearch;
    private String cmdSearchStrict;
    private String cmdSearchShulker;
    private List<String> msgSearchPlayerSign;
    private String msgSearchPlayerNotFound;
    private String msgSearchPlayerSuccessTitle;
    private String msgSearchPlayerSuccessResults;
    private String msgSearchPlayerSuccessFooter;
    private String msgSearchAdminUsage;
    private String msgSearchAdminNotFound;
    private String searchBossBarColor;
    private String searchBossBarType;
    private String searchBossBarValue;
    private String searchBossBarText;
    private String msgSearchAdminSuccessTitle;
    private String msgSearchAdminPerPlayerPattern;
    private String msgSearchAdminPerPlayerResults;
    private String msgSearchAdminSuccessFooter;

    // v1.4 fields
    private String cmdClear;
    private String msgProtectCooldown;
    private String msgProtectDisableCommands;
    private String msgProtectDisableChat;
    private String msgProtectDisableWalking;
    private String msgProtectDisableCreative;
    private String msgMigrationTypeOnlyFrom;
    private String msgMigrationNothingToMigrate;
    private String msgClearSuccess;
    private String msgClearSuccessAll;
    private String msgClearFailed;
    private String msgClearOnlyConsole;
    private String msgClearUsage;

    // v1.6 fields
    private SearchMode searchMode = SearchMode.CHAT_AND_SIGN;
    private String msgSearchPlayerChatTitle;
    private String msgSearchPlayerChatSubtitle;
    private String msgSearchPlayerChatActionbar;
    private int msgSearchPlayerChatFadeIn;
    private int msgSearchPlayerChatFadeOut;
    private int msgSearchPlayerChatStay = 30;

    private volatile ActionItemConfig selectorBackFirst;
    private volatile ActionItemConfig selectorBackDefault;
    private volatile ActionItemConfig selectorNextLast;
    private volatile ActionItemConfig selectorNextDefault;

    private volatile List<SelectorPageConfig> selectorPages = Collections.emptyList();

    private volatile ActionItemConfig chestBackFirst;
    private volatile ActionItemConfig chestBackDefault;
    private volatile ActionItemConfig chestNextLast;
    private volatile ActionItemConfig chestNextDefault;
    private volatile ActionItemConfig chestMainMenu;
    private volatile ActionItemConfig chestSearch;

    private String storageFull;
    private String storageMid;
    private String storageEmpty;

    private volatile Map<Integer, EnderChestConfig> chestConfigs = Collections.emptyMap();
    private volatile int maxChestId = 1;
    private volatile int firstChestId = 1;

    public ConfigManager(Plugin plugin) {
        this.plugin = plugin;
    }

    public void load() {
        plugin.reloadConfig();
        FileConfiguration config = plugin.getConfig();

        List<String> warnings = new ArrayList<>();

        this.switchCooldownMs = Math.max(0L, config.getLong("protect.switch-cooldown", 250L));
        this.openCooldownMs = Math.max(0L, config.getLong("protect.open-cooldown", 1000L));
        this.disableCommands = config.getBoolean("protect.disable-commands", true);
        this.disableChat = config.getBoolean("protect.disable-chat", true);
        this.disableWalking = config.getBoolean("protect.disable-walking", true);
        this.disableCreative = config.getBoolean("protect.disable-creative", false);

        Set<Material> blacklistLocal = new HashSet<>();
        for (String blName : config.getStringList("protect.blacklist")) {
            if (blName == null || blName.trim().isEmpty()) {
                continue;
            }
            Material mat = Material.matchMaterial(blName.trim().toUpperCase(Locale.ROOT));
            if (mat != null) {
                blacklistLocal.add(mat);
            } else {
                warnings.add("protect.blacklist: unknown material '" + blName + "' (ignored)");
            }
        }
        this.blacklist = Collections.unmodifiableSet(blacklistLocal);

        this.listenToBlock = config.getBoolean("settings.listen-to-block", true);
        this.metricsEnabled = config.getBoolean("settings.metrics", true);
        this.commandPriority = parseEventPriority(config.getString("settings.command-priority", "HIGHEST"));
        this.langFileName = config.getString("settings.lang", "en.yml");

        // v1.6: player search input (sign editor or chat prompt)
        String rawSearchMode = config.getString("settings.search-mode", "CHAT_AND_SIGN");
        this.searchMode = parseSearchMode(rawSearchMode);
        if (!isKnownSearchMode(rawSearchMode)) {
            warnings.add("settings.search-mode: unknown value '" + rawSearchMode
                    + "' (expected CHAT_ONLY or CHAT_AND_SIGN, using " + SearchMode.CHAT_AND_SIGN + ")");
        }

        // v1.2: update checker settings
        this.updateCheckerEnabled = config.getBoolean("settings.update-checker.check-startup", true);
        this.updateCheckerNotify = config.getBoolean("settings.update-checker.notify", true);

        // Load sounds from sounds.yml
        loadSounds();

        // Load messages from lang file
        loadLang();

        // Load GUI config
        warnings.addAll(loadPages(config));

        this.loadWarnings = Collections.unmodifiableList(new ArrayList<>(warnings));
        logWarnings();
    }

    private void logWarnings() {
        if (loadWarnings.isEmpty()) {
            plugin.getLogger().info("Configuration loaded without problems.");
            return;
        }
        plugin.getLogger().warning("Configuration loaded with " + loadWarnings.size() + " warning(s):");
        for (String warning : loadWarnings) {
            plugin.getLogger().warning("  - " + warning);
        }
    }

    private void loadSounds() {
        File soundsFile = new File(plugin.getDataFolder(), "sounds.yml");
        if (!soundsFile.exists()) {
            plugin.saveResource("sounds.yml", false);
        }
        FileConfiguration soundsCfg = YamlConfiguration.loadConfiguration(soundsFile);

        // Also load defaults from jar
        InputStream defStream = plugin.getResource("sounds.yml");
        if (defStream != null) {
            YamlConfiguration defCfg = YamlConfiguration.loadConfiguration(new InputStreamReader(defStream, StandardCharsets.UTF_8));
            soundsCfg.setDefaults(defCfg);
        }

        this.soundClickLocked = soundsCfg.getString("click-locked", "ENTITY_VILLAGER_NO");
        this.soundOpen = soundsCfg.getString("open", "BLOCK_ENDER_CHEST_OPEN");
        this.soundClose = soundsCfg.getString("close", "BLOCK_ENDER_CHEST_CLOSE");
        this.soundNext = soundsCfg.getString("next", "BLOCK_NOTE_BLOCK_BELL");
        this.soundPrevious = soundsCfg.getString("previous", "BLOCK_NOTE_BLOCK_BELL");

        // Optional global playback modifiers (missing keys fall back to 1.0 / 1.0)
        this.soundVolume = (float) soundsCfg.getDouble("volume", 1.0d);
        this.soundPitch = (float) soundsCfg.getDouble("pitch", 1.0d);
        if (soundVolume <= 0f) {
            soundVolume = 1.0f;
        }
        if (soundPitch <= 0f) {
            soundPitch = 1.0f;
        }
    }

    private void loadLang() {
        // Ensure lang directory and files exist
        File langDir = new File(plugin.getDataFolder(), "lang");
        if (!langDir.exists()) {
            langDir.mkdirs();
        }

        // Save default lang files if they don't exist
        saveLangResource("lang/en.yml");
        saveLangResource("lang/pl.yml");

        // Load the selected language file
        File langFile = new File(langDir, langFileName);
        if (!langFile.exists()) {
            plugin.getLogger().warning("Language file not found: " + langFileName + ", falling back to en.yml");
            langFile = new File(langDir, "en.yml");
            if (!langFile.exists()) {
                saveLangResource("lang/en.yml");
            }
        }

        FileConfiguration lang = YamlConfiguration.loadConfiguration(langFile);

        // Load defaults from jar for the selected lang
        InputStream defStream = plugin.getResource("lang/" + langFileName);
        if (defStream != null) {
            YamlConfiguration defCfg = YamlConfiguration.loadConfiguration(new InputStreamReader(defStream, StandardCharsets.UTF_8));
            lang.setDefaults(defCfg);
        }

        // Commands settings from lang
        this.cmdBypass = lang.getString("commands.bypass", "-unlock");
        this.cmdHelp = lang.getString("commands.help", "help");
        this.cmdMigration = lang.getString("commands.migration", "migration");
        this.cmdReload = lang.getString("commands.reload", "reload");
        this.cmdSearch = lang.getString("commands.search", "search");
        this.cmdClear = lang.getString("commands.clear", "clear");
        this.cmdSearchStrict = lang.getString("commands.search-strict", "-strict");
        String shulkerFlag = lang.getString("commands.search-shulker");
        if (shulkerFlag == null) {
            shulkerFlag = lang.getString("commands.serach-shulker", "-seeinsideshulker");
        }
        this.cmdSearchShulker = shulkerFlag;

        // Messages from lang
        this.msgHelp = lang.getStringList("messages.help");
        this.msgUnknownPlayer = lang.getString("messages.usage.unknow-player", "§8» §7This player has not been found in the database!");
        this.msgUnknownArgument = lang.getString("messages.usage.unknow-argument", "§8» §7Unknown argument. Type §c/aec help §7to see some more info.");
        this.msgDatabaseNotLoaded = lang.getString("messages.database-not-loaded", "§8» §7Database is configured wrong, we cant access your enderchest, sorry.");
        this.msgBlacklist = lang.getString("messages.blacklist", "§8» §7You can't put this item in the enderchest.");
        this.msgReload = lang.getString("messages.reload", "§8» §7Successfully reloaded the plugin §f§lHucznyEnderchest§r§7.");
        this.msgReloadWarnings = lang.getString("messages.reload-warnings",
                "§8» §eConfiguration reloaded, but §c%warnings% warning(s) §ewere found - check the console.");

        this.msgMigrationSuccess = lang.getString("messages.migration.success", "§8» §7Successfully migrated files from §c%previous% format §7to §a%new% format");
        this.msgMigrationFailed = lang.getString("messages.migration.failed", "§8» §7While doing the migration something went wrong.. check the console for more info!");
        this.msgMigrationUsage = lang.getString("messages.migration.usage", "§8» §7Correct usage: §c/aec migration [old format] [new format]");

        String sameDb = lang.getString("messages.migration.known-errors.same_databases");
        if (sameDb == null) sameDb = lang.getString("messages.migration.known-errors.same-database", "§8» §7The database formats you typed as §cold §7and §cnew §7are §cthe same§7!");
        this.msgMigrationSameDatabases = sameDb;

        this.msgMigrationUnknown = lang.getString("messages.migration.known-errors.unknow", "§8» §7The database format you typed §f{arg} §7has not been found!");
        this.msgMigrationTypeOnlyFrom = lang.getString("messages.migration.known-errors.type-only-from", "§8» §7This database type can only be used as §fsource §7of data, not the §fdestination§7.");
        this.msgMigrationNothingToMigrate = lang.getString("messages.migration.nothing-to-migrate",
                "§8» §7Nothing to migrate: the §c%previous% §7source has no enderchest data, so §a%new% §7was left unchanged.");

        // v1.4: protect & clear messages
        this.msgProtectCooldown = lang.getString("messages.protect.cooldown", "§8» §7Wait a bit before opening that enderchest again!");
        this.msgProtectDisableCommands = lang.getString("messages.protect.disable-commands", "§8» §7You can't use commands while having an enderchest open.");
        this.msgProtectDisableChat = lang.getString("messages.protect.disable-chat", "§8» §7You can't use chat while having an enderchest open.");
        this.msgProtectDisableWalking = lang.getString("messages.protect.disable-walking", "§8» §7You can't walk while having an enderchest open.");
        this.msgProtectDisableCreative = lang.getString("messages.protect.disable-creative", "§8» §7You can't open enderchest while in creative mode.");

        this.msgClearSuccess = lang.getString("messages.clear.success", "§8» §7Succesfully cleared §f{player}'s §7all enderchests. §8(on currently active database)");
        this.msgClearSuccessAll = lang.getString("messages.clear.success-all", "§8» §7Succesfully cleared §fall players' §7all enderchests. §8(on currently active database)");
        this.msgClearFailed = lang.getString("messages.clear.failed", "");
        this.msgClearOnlyConsole = lang.getString("messages.clear.only-console", "§8» §7For safety, only console can use §c/aec clear *");
        this.msgClearUsage = lang.getString("messages.clear.usage", "§8» §7Correct usage: §c/aec clear [player | *]");

        this.msgCantSeeOthers = lang.getString("messages.permission.cant-see-others", "§8» §7You can't open enderchests that aren't yours.");
        this.msgCantModifyOthers = lang.getString("messages.permission.cant-modify-others", "§8» §7You can't modify enderchests that aren't yours.");
        this.msgCantSeeExempt = lang.getString("messages.permission.cant-see-exempt", "§8» §7You can't open this player's enderchests.");
        this.msgCantModifyExempt = lang.getString("messages.permission.cant-modify-exempt", "§8» §7You can't modify this player's enderchests.");
        this.msgCantOpen = lang.getString("messages.permission.cant-open", "§8» §7You don't have access to this enderchest.");
        this.msgCantUseFastCommand = lang.getString("messages.permission.cant-use-fast-command", "§8» §7You don't have access to use the §f/enderchest §7command.");
        this.msgCantUseCommands = lang.getString("messages.permission.cant-use-commands", "§8» §7You don't have access to use this command.");
        this.msgCantUseUnlock = lang.getString("messages.permission.cant-use-unlock", "§8» §7You don't have access to use this function.");

        // v1.2: update message
        this.msgUpdate = lang.getStringList("messages.update");

        // v1.3: search messages
        List<String> signLines = lang.getStringList("messages.search.player.sign");
        if (signLines.isEmpty()) {
            signLines = Collections.unmodifiableList(Arrays.asList("", "^^^^^^^^", "Enter phrase", "To search"));
        }
        this.msgSearchPlayerSign = signLines;
        this.msgSearchPlayerNotFound = lang.getString("messages.search.player.not-found", "§8» §7No items were found with that name.");
        this.msgSearchPlayerSuccessTitle = lang.getString("messages.search.player.success.title", "§7\n§8----[ §6§lSEARCH RESULTS:§r §8]----\n§7");
        this.msgSearchPlayerSuccessResults = lang.getString("messages.search.player.success.results", "§8» §e%item_name% §8| §eEnderchest: §f%enderchest_id% §eSlot§8: §f%slot% §7");
        this.msgSearchPlayerSuccessFooter = lang.getString("messages.search.player.success.footer", "§7");

        this.msgSearchAdminUsage = lang.getString("messages.search.admin.usage", "§8» §7Hold an item in your hand or provide a search phrase: §c/aec search <item>");
        this.msgSearchAdminNotFound = lang.getString("messages.search.admin.not-found", "§8» §7No items were found with that name.");
        this.searchBossBarColor = lang.getString("messages.search.admin.progress.bossbar.color", "YELLOW");
        this.searchBossBarType = lang.getString("messages.search.admin.progress.bossbar.type", "PROGRESS");
        this.searchBossBarValue = lang.getString("messages.search.admin.progress.bossbar.value", "%progress_percentage%");
        this.searchBossBarText = lang.getString("messages.search.admin.progress.bossbar.text", "§7Searching players... §f%time_elapsed% §8| §e%progress_searched%§7/%progress_total% §e%progress_percentage%§7%");
        this.msgSearchAdminSuccessTitle = lang.getString("messages.search.admin.success.title", "§7\n§8----[ §6§lSEARCH RESULTS:§r §8]----\n§7");
        this.msgSearchAdminPerPlayerPattern = lang.getString("messages.search.admin.success.per-player.pattern", "§8* §6%player%:\n%results%");
        this.msgSearchAdminPerPlayerResults = lang.getString("messages.search.admin.success.per-player.results", "§8» §e%item_name% §8| §eEnderchest: §f%enderchest_id% §eSlot§8: §f%slot% §7\n");
        this.msgSearchAdminSuccessFooter = lang.getString("messages.search.admin.success.footer", "§7");

        // v1.6: chat based player search prompt (used when the sign editor is unavailable)
        this.msgSearchPlayerChatTitle = lang.getString("messages.search.player.chat.loop.title", "§8☰ §6§lSEARCHING §8☰");
        this.msgSearchPlayerChatSubtitle = lang.getString("messages.search.player.chat.loop.subtitle", "§7Type the phrase to search in chat...");
        this.msgSearchPlayerChatActionbar = lang.getString("messages.search.player.chat.loop.actionbar", "");
        this.msgSearchPlayerChatFadeIn = Math.max(0, lang.getInt("messages.search.player.chat.loop.duration.fade-in", 0));
        this.msgSearchPlayerChatFadeOut = Math.max(0, lang.getInt("messages.search.player.chat.loop.duration.fade-out", 0));
        this.msgSearchPlayerChatStay = Math.max(1, lang.getInt("messages.search.player.chat.loop.duration.stay", 30));
    }

    private void saveLangResource(String resourcePath) {
        File file = new File(plugin.getDataFolder(), resourcePath);
        if (!file.exists()) {
            plugin.saveResource(resourcePath, false);
        }
    }

    private List<String> loadPages(FileConfiguration config) {
        List<String> warnings = new ArrayList<>();

        this.selectorEnabled = config.getBoolean("pages.selector.enabled", true);
        this.selectorBackFirst = ActionItemConfig.fromSection(config.getConfigurationSection("pages.selector.actions.back.first"), Material.BARRIER, "&cThis is the first page!");
        this.selectorBackDefault = ActionItemConfig.fromSection(config.getConfigurationSection("pages.selector.actions.back.default"), Material.ARROW, "&cPrevious page!");
        this.selectorNextLast = ActionItemConfig.fromSection(config.getConfigurationSection("pages.selector.actions.next.last"), Material.BARRIER, "&cThis is the last page!");
        this.selectorNextDefault = ActionItemConfig.fromSection(config.getConfigurationSection("pages.selector.actions.next.default"), Material.ARROW, "&aNext page!");

        List<SelectorPageConfig> pagesLocal = new ArrayList<>();
        List<?> rawPagesList = config.getList("pages.selector.pages");
        if (rawPagesList != null) {
            for (int i = 0; i < rawPagesList.size(); i++) {
                Object entry = rawPagesList.get(i);
                if (entry instanceof Map<?, ?>) {
                    Map<?, ?> pageMap = (Map<?, ?>) entry;
                    if (pageMap.get("title") == null && pageMap.get("page") instanceof Map<?, ?>) {
                        pageMap = (Map<?, ?>) pageMap.get("page");
                    }
                    String path = "pages.selector.pages[" + i + "]";
                    String title = pageMap.get("title") != null ? pageMap.get("title").toString() : "§8Enderchest Page (#" + (i + 1) + ")";
                    int size = 3;
                    if (pageMap.get("size") != null) {
                        try {
                            size = Integer.parseInt(pageMap.get("size").toString());
                        } catch (NumberFormatException ignored) {
                            warnings.add(path + ".size: '" + pageMap.get("size") + "' is not a number, using 3");
                        }
                    }
                    if (size < 1 || size > 6) {
                        warnings.add(path + ".size: " + size + " is out of range (1-6), using 3");
                        size = 3;
                    }
                    int inventorySize = size * 9;

                    Map<Integer, String> actionSlots = new HashMap<>();
                    Map<Integer, Material> decorationSlots = new HashMap<>();
                    Map<Integer, Integer> enderchestSlots = new HashMap<>();

                    Object rawSlots = pageMap.get("slots");
                    if (rawSlots instanceof ConfigurationSection) {
                        rawSlots = ((ConfigurationSection) rawSlots).getValues(false);
                    }
                    if (rawSlots instanceof Map<?, ?>) {
                        Map<?, ?> slotsMap = (Map<?, ?>) rawSlots;
                        parseActionSlots(slotsMap.get("actions"), actionSlots);

                        Object rawDeco = slotsMap.get("decoration");
                        if (rawDeco == null) rawDeco = slotsMap.get("decorations");
                        parseDecorationSlots(rawDeco, decorationSlots);

                        parseEnderchestSlots(slotsMap.get("enderchests"), enderchestSlots);
                    }

                    // Slots outside the inventory would make Inventory#setItem throw at runtime
                    dropOutOfRange(actionSlots, inventorySize, path + ".slots.actions", warnings);
                    dropOutOfRange(decorationSlots, inventorySize, path + ".slots.decoration", warnings);
                    dropOutOfRange(enderchestSlots, inventorySize, path + ".slots.enderchests", warnings);
                    dropUnsupportedActions(actionSlots, new HashSet<>(Arrays.asList("PREVIOUS", "NEXT")), path + ".slots.actions", warnings);
                    for (int slot : actionSlots.keySet()) {
                        if (decorationSlots.containsKey(slot)) {
                            warnings.add(path + ": slot " + slot + " is used by both an action and a decoration (action wins)");
                        }
                    }

                    pagesLocal.add(new SelectorPageConfig(pagesLocal.size(), title, size, actionSlots, decorationSlots, enderchestSlots));
                }
            }
        }
        if (pagesLocal.isEmpty()) {
            warnings.add("pages.selector.pages: no selector page could be loaded");
        }

        this.chestBackFirst = ActionItemConfig.fromSection(config.getConfigurationSection("pages.enderchests.actions.back.first"), Material.BARRIER, "&cThis is the first page!");
        this.chestBackDefault = ActionItemConfig.fromSection(config.getConfigurationSection("pages.enderchests.actions.back.default"), Material.ARROW, "&cPrevious page!");

        ConfigurationSection nextLastSec = config.getConfigurationSection("pages.enderchests.actions.next.last");
        if (nextLastSec == null) nextLastSec = config.getConfigurationSection("pages.enderchests.actions.next.first");
        this.chestNextLast = ActionItemConfig.fromSection(nextLastSec, Material.BARRIER, "&cThis is the last page!");
        this.chestNextDefault = ActionItemConfig.fromSection(config.getConfigurationSection("pages.enderchests.actions.next.default"), Material.ARROW, "&aNext page!");
        this.chestMainMenu = ActionItemConfig.fromSection(config.getConfigurationSection("pages.enderchests.actions.mainmenu"), Material.NETHER_STAR, "&eMain menu");
        this.chestSearch = ActionItemConfig.fromSection(config.getConfigurationSection("pages.enderchests.actions.search"), Material.OAK_SIGN, "&eSearch Item");

        this.storageFull = config.getString("pages.enderchests.placeholders.status.storage.full", "&cFULL");
        this.storageMid = config.getString("pages.enderchests.placeholders.status.storage.mid", "&e{COUNT}x ITEM(S)");
        this.storageEmpty = config.getString("pages.enderchests.placeholders.status.storage.empty", "&aEMPTY");

        Map<Integer, EnderChestConfig> chestsLocal = new LinkedHashMap<>();
        ConfigurationSection ecSection = config.getConfigurationSection("pages.enderchests");
        if (ecSection != null) {
            for (String key : ecSection.getKeys(false)) {
                if (key.equalsIgnoreCase("actions") || key.equalsIgnoreCase("placeholders")) {
                    continue;
                }
                ConfigurationSection sec = ecSection.getConfigurationSection(key);
                if (sec == null) continue;

                String path = "pages.enderchests." + key;
                List<Integer> ids = RangeUtil.parseRange(key);
                if (ids.isEmpty()) {
                    warnings.add(path + ": '" + key + "' is not a valid id/id range (expected e.g. '1' or '1;3')");
                    continue;
                }

                String displayname = sec.getString("displayname", "§7Enderchest");
                String title = sec.getString("title", "§7Opened: Enderchest #{ID}");
                List<String> loreUnlocked = sec.getStringList("lore.unlocked");
                List<String> loreLocked = sec.getStringList("lore.locked");
                String permissionNode = sec.getString("permission-node", "");
                int size = sec.getInt("size", 6);
                if (size < 1 || size > 6) {
                    warnings.add(path + ".size: " + size + " is out of range (1-6), using 6");
                    size = 6;
                }
                int inventorySize = size * 9;

                Set<Integer> itemSlots = new LinkedHashSet<>();
                Object rawItems = sec.get("slots.items");
                if (rawItems instanceof List<?>) {
                    for (Object itemObj : (List<?>) rawItems) {
                        if (itemObj != null) {
                            itemSlots.addAll(RangeUtil.parseRange(itemObj.toString()));
                        }
                    }
                } else if (rawItems != null) {
                    itemSlots.addAll(RangeUtil.parseRange(rawItems.toString()));
                }

                Map<Integer, Material> decoSlots = new HashMap<>();
                Object rawDeco = sec.get("slots.decoration");
                if (rawDeco == null) rawDeco = sec.get("slots.decorations");
                parseDecorationSlots(rawDeco, decoSlots);

                Map<Integer, String> actSlots = new HashMap<>();
                Object rawAct = sec.get("slots.actions");
                parseActionSlots(rawAct, actSlots);

                dropOutOfRange(decoSlots, inventorySize, path + ".slots.decoration", warnings);
                dropOutOfRange(actSlots, inventorySize, path + ".slots.actions", warnings);
                dropUnsupportedActions(actSlots, new HashSet<>(Arrays.asList("PREVIOUS", "NEXT", "MAINMENU", "SEARCH")), path + ".slots.actions", warnings);

                itemSlots.removeIf(slot -> {
                    if (slot == null || slot < 0 || slot >= inventorySize) {
                        warnings.add(path + ".slots.items: slot " + slot + " is outside of the inventory (" + inventorySize + " slots) - ignored");
                        return true;
                    }
                    if (decoSlots.containsKey(slot) || actSlots.containsKey(slot)) {
                        warnings.add(path + ".slots.items: slot " + slot + " is also an action/decoration slot, "
                                + "items placed there would be invisible - slot removed from storage");
                        return true;
                    }
                    return false;
                });

                if (itemSlots.isEmpty()) {
                    for (int s = 0; s < inventorySize; s++) {
                        if (!decoSlots.containsKey(s) && !actSlots.containsKey(s)) {
                            itemSlots.add(s);
                        }
                    }
                }
                if (itemSlots.isEmpty()) {
                    warnings.add(path + ": no storage slot left - players cannot store anything in this enderchest");
                }

                Set<Integer> frozenItemSlots = Collections.unmodifiableSet(itemSlots);
                Map<Integer, Material> frozenDecoSlots = Collections.unmodifiableMap(decoSlots);
                Map<Integer, String> frozenActSlots = Collections.unmodifiableMap(actSlots);

                for (int id : ids) {
                    if (chestsLocal.containsKey(id)) {
                        warnings.add(path + ": enderchest id " + id + " is defined more than once (the last definition wins)");
                    }
                    chestsLocal.put(id, new EnderChestConfig(id, displayname, title, loreUnlocked, loreLocked,
                            permissionNode, size, frozenItemSlots, frozenDecoSlots, frozenActSlots));
                }
            }
        }
        if (chestsLocal.isEmpty()) {
            warnings.add("pages.enderchests: no enderchest configured - players cannot open anything");
        }

        // Cross-validate: every entry in the selector has to point to an existing enderchest
        for (SelectorPageConfig page : pagesLocal) {
            for (Map.Entry<Integer, Integer> entry : page.getEnderchestSlots().entrySet()) {
                if (!chestsLocal.containsKey(entry.getValue())) {
                    warnings.add("pages.selector.pages[" + page.getPageIndex() + "].slots.enderchests: slot "
                            + entry.getKey() + " points to enderchest id " + entry.getValue() + " which is not configured");
                }
            }
        }

        this.selectorPages = Collections.unmodifiableList(new ArrayList<>(pagesLocal));
        this.chestConfigs = Collections.unmodifiableMap(chestsLocal);
        this.maxChestId = chestsLocal.keySet().stream().max(Integer::compareTo).orElse(1);
        this.firstChestId = chestsLocal.isEmpty() ? 1 : chestsLocal.keySet().iterator().next();
        return warnings;
    }

    /**
     * Removes slots that would make {@code Inventory#setItem} throw at runtime.
     */
    private static <V> void dropOutOfRange(Map<Integer, V> slots, int inventorySize, String path, List<String> warnings) {
        Iterator<Map.Entry<Integer, V>> iterator = slots.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Integer, V> entry = iterator.next();
            if (entry.getKey() == null || entry.getKey() < 0 || entry.getKey() >= inventorySize) {
                warnings.add(path + ": slot " + entry.getKey() + " is outside of the inventory (" + inventorySize + " slots) - ignored");
                iterator.remove();
            }
        }
    }

    /**
     * Drops action types the GUI never handles (usually a typo in config.yml).
     */
    private static void dropUnsupportedActions(Map<Integer, String> actionSlots, Set<String> supported, String path,
                                               List<String> warnings) {
        Iterator<Map.Entry<Integer, String>> iterator = actionSlots.entrySet().iterator();
        while (iterator.hasNext()) {
            Map.Entry<Integer, String> entry = iterator.next();
            if (!supported.contains(entry.getValue().toUpperCase(Locale.ROOT))) {
                warnings.add(path + ": slot " + entry.getKey() + " uses unknown action '" + entry.getValue()
                        + "' (supported: " + String.join(", ", supported) + ")");
                iterator.remove();
            }
        }
    }

    // --- Getters ---

    public long getSwitchCooldownMs() {
        return switchCooldownMs;
    }

    public long getOpenCooldownMs() {
        return openCooldownMs;
    }

    public boolean isDisableCommands() {
        return disableCommands;
    }

    public boolean isDisableChat() {
        return disableChat;
    }

    public boolean isDisableWalking() {
        return disableWalking;
    }

    public boolean isDisableCreative() {
        return disableCreative;
    }

    public EventPriority getCommandPriority() {
        return commandPriority;
    }

    private static EventPriority parseEventPriority(String raw) {
        if (raw == null || raw.trim().isEmpty()) return EventPriority.HIGHEST;
        try {
            return EventPriority.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return EventPriority.HIGHEST;
        }
    }

    public SearchMode getSearchMode() {
        return searchMode;
    }

    /**
     * v1.6: parses {@code settings.search-mode}. Missing or unknown values fall back to
     * {@link SearchMode#CHAT_AND_SIGN}, so an existing setup keeps the sign editor.
     * Static and free of Bukkit calls so the parsing can be unit tested without a server.
     */
    public static SearchMode parseSearchMode(String raw) {
        if (raw == null || raw.trim().isEmpty()) return SearchMode.CHAT_AND_SIGN;
        try {
            return SearchMode.valueOf(raw.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return SearchMode.CHAT_AND_SIGN;
        }
    }

    private static boolean isKnownSearchMode(String raw) {
        if (raw == null) return false;
        for (SearchMode mode : SearchMode.values()) {
            if (mode.name().equalsIgnoreCase(raw.trim())) return true;
        }
        return false;
    }

    public String getCmdClear() {
        return cmdClear;
    }

    public String getMsgProtectCooldown() {
        return msgProtectCooldown;
    }

    public String getMsgProtectDisableCommands() {
        return msgProtectDisableCommands;
    }

    public String getMsgProtectDisableChat() {
        return msgProtectDisableChat;
    }

    public String getMsgProtectDisableWalking() {
        return msgProtectDisableWalking;
    }

    public String getMsgProtectDisableCreative() {
        return msgProtectDisableCreative;
    }

    public String getMsgMigrationTypeOnlyFrom() {
        return msgMigrationTypeOnlyFrom;
    }

    /** Shown when a migration ran successfully but the source contained no enderchest data. */
    public String getMsgMigrationNothingToMigrate() {
        return msgMigrationNothingToMigrate;
    }

    public String getMsgClearSuccess() {
        return msgClearSuccess;
    }

    public String getMsgClearSuccessAll() {
        return msgClearSuccessAll;
    }

    public String getMsgClearFailed() {
        return msgClearFailed;
    }

    public String getMsgClearOnlyConsole() {
        return msgClearOnlyConsole;
    }

    public String getMsgClearUsage() {
        return msgClearUsage;
    }

    public Set<Material> getBlacklist() {
        return blacklist;
    }

    public boolean isListenToBlock() {
        return listenToBlock;
    }

    public boolean isMetricsEnabled() {
        return metricsEnabled;
    }

    public String getLangFileName() {
        return langFileName;
    }

    public String getCmdBypass() {
        return cmdBypass;
    }

    public String getCmdHelp() {
        return cmdHelp;
    }

    public String getCmdMigration() {
        return cmdMigration;
    }

    public String getCmdReload() {
        return cmdReload;
    }

    public String getSoundClickLocked() {
        return soundClickLocked;
    }

    public String getSoundOpen() {
        return soundOpen;
    }

    public String getSoundClose() {
        return soundClose;
    }

    public String getSoundNext() {
        return soundNext;
    }

    public String getSoundPrevious() {
        return soundPrevious;
    }

    public float getSoundVolume() {
        return soundVolume;
    }

    public float getSoundPitch() {
        return soundPitch;
    }

    /**
     * @return human-readable configuration problems found during the last {@link #load()}
     */
    public List<String> getLoadWarnings() {
        return loadWarnings;
    }

    public List<String> getMsgHelp() {
        return msgHelp;
    }

    public String getMsgUnknownPlayer() {
        return msgUnknownPlayer;
    }

    public String getMsgUnknownArgument() {
        return msgUnknownArgument;
    }

    public String getMsgDatabaseNotLoaded() {
        return msgDatabaseNotLoaded;
    }

    public String getMsgBlacklist() {
        return msgBlacklist;
    }

    public String getMsgReload() {
        return msgReload;
    }

    public String getMsgReloadWarnings() {
        return msgReloadWarnings;
    }

    public String getMsgMigrationSuccess() {
        return msgMigrationSuccess;
    }

    public String getMsgMigrationFailed() {
        return msgMigrationFailed;
    }

    public String getMsgMigrationUsage() {
        return msgMigrationUsage;
    }

    public String getMsgMigrationSameDatabases() {
        return msgMigrationSameDatabases;
    }

    public String getMsgMigrationUnknown() {
        return msgMigrationUnknown;
    }

    public String getMsgCantSeeOthers() {
        return msgCantSeeOthers;
    }

    public String getMsgCantModifyOthers() {
        return msgCantModifyOthers;
    }

    public String getMsgCantSeeExempt() {
        return msgCantSeeExempt;
    }

    public String getMsgCantModifyExempt() {
        return msgCantModifyExempt;
    }

    public String getMsgCantOpen() {
        return msgCantOpen;
    }

    public String getMsgCantUseFastCommand() {
        return msgCantUseFastCommand;
    }

    public String getMsgCantUseCommands() {
        return msgCantUseCommands;
    }

    public String getMsgCantUseUnlock() {
        return msgCantUseUnlock;
    }

    // --- v1.2 getters ---

    public List<String> getMsgUpdate() {
        return msgUpdate != null ? msgUpdate : java.util.Collections.emptyList();
    }

    public boolean isUpdateCheckerEnabled() {
        return updateCheckerEnabled;
    }

    public boolean isUpdateCheckerNotify() {
        return updateCheckerNotify;
    }

    public ActionItemConfig getSelectorBackFirst() {
        return selectorBackFirst;
    }

    public ActionItemConfig getSelectorBackDefault() {
        return selectorBackDefault;
    }

    public ActionItemConfig getSelectorNextLast() {
        return selectorNextLast;
    }

    public ActionItemConfig getSelectorNextDefault() {
        return selectorNextDefault;
    }

    public List<SelectorPageConfig> getSelectorPages() {
        return selectorPages;
    }

    public ActionItemConfig getChestBackFirst() {
        return chestBackFirst;
    }

    public ActionItemConfig getChestBackDefault() {
        return chestBackDefault;
    }

    public ActionItemConfig getChestNextLast() {
        return chestNextLast;
    }

    public ActionItemConfig getChestNextDefault() {
        return chestNextDefault;
    }

    public ActionItemConfig getChestMainMenu() {
        return chestMainMenu;
    }

    public ActionItemConfig getChestSearch() {
        return chestSearch;
    }

    public boolean isSelectorEnabled() {
        return selectorEnabled;
    }

    public String getCmdSearch() {
        return cmdSearch;
    }

    public String getCmdSearchStrict() {
        return cmdSearchStrict;
    }

    public String getCmdSearchShulker() {
        return cmdSearchShulker;
    }

    public List<String> getMsgSearchPlayerSign() {
        return msgSearchPlayerSign;
    }

    public String getMsgSearchPlayerNotFound() {
        return msgSearchPlayerNotFound;
    }

    public String getMsgSearchPlayerSuccessTitle() {
        return msgSearchPlayerSuccessTitle;
    }

    public String getMsgSearchPlayerSuccessResults() {
        return msgSearchPlayerSuccessResults;
    }

    public String getMsgSearchPlayerSuccessFooter() {
        return msgSearchPlayerSuccessFooter;
    }

    public String getMsgSearchPlayerChatTitle() {
        return msgSearchPlayerChatTitle;
    }

    public String getMsgSearchPlayerChatSubtitle() {
        return msgSearchPlayerChatSubtitle;
    }

    public String getMsgSearchPlayerChatActionbar() {
        return msgSearchPlayerChatActionbar;
    }

    public int getMsgSearchPlayerChatFadeIn() {
        return msgSearchPlayerChatFadeIn;
    }

    public int getMsgSearchPlayerChatFadeOut() {
        return msgSearchPlayerChatFadeOut;
    }

    public int getMsgSearchPlayerChatStay() {
        return msgSearchPlayerChatStay;
    }

    public String getMsgSearchAdminUsage() {
        return msgSearchAdminUsage;
    }

    public String getMsgSearchAdminNotFound() {
        return msgSearchAdminNotFound;
    }

    public String getSearchBossBarColor() {
        return searchBossBarColor;
    }

    public String getSearchBossBarType() {
        return searchBossBarType;
    }

    public String getSearchBossBarValue() {
        return searchBossBarValue;
    }

    public String getSearchBossBarText() {
        return searchBossBarText;
    }

    public String getMsgSearchAdminSuccessTitle() {
        return msgSearchAdminSuccessTitle;
    }

    public String getMsgSearchAdminPerPlayerPattern() {
        return msgSearchAdminPerPlayerPattern;
    }

    public String getMsgSearchAdminPerPlayerResults() {
        return msgSearchAdminPerPlayerResults;
    }

    public String getMsgSearchAdminSuccessFooter() {
        return msgSearchAdminSuccessFooter;
    }

    public String getStorageFull() {
        return storageFull;
    }

    public String getStorageMid() {
        return storageMid;
    }

    public String getStorageEmpty() {
        return storageEmpty;
    }

    public Map<Integer, EnderChestConfig> getChestConfigs() {
        return chestConfigs;
    }

    public EnderChestConfig getChestConfig(int chestId) {
        return chestConfigs.get(chestId);
    }

    public int getMaxChestId() {
        return maxChestId;
    }

    public int getFirstChestId() {
        return firstChestId;
    }

    // --- Static parsers ---

    public static void parseEnderchestSlots(Object rawEcs, Map<Integer, Integer> enderchestSlots) {
        if (rawEcs == null) return;
        if (rawEcs instanceof ConfigurationSection) {
            rawEcs = ((ConfigurationSection) rawEcs).getValues(false);
        }

        if (rawEcs instanceof Map<?, ?>) {
            Map<?, ?> ecMap = (Map<?, ?>) rawEcs;
            for (Map.Entry<?, ?> ecEntry : ecMap.entrySet()) {
                if (ecEntry.getKey() == null || ecEntry.getValue() == null) continue;
                parseSlotToIdPair(ecEntry.getKey().toString(), ecEntry.getValue().toString(), enderchestSlots);
            }
        } else if (rawEcs instanceof String) {
            parseEnderchestSlotsFromString((String) rawEcs, enderchestSlots);
        } else if (rawEcs instanceof List<?>) {
            for (Object item : (List<?>) rawEcs) {
                if (item instanceof ConfigurationSection) {
                    item = ((ConfigurationSection) item).getValues(false);
                }
                if (item instanceof Map<?, ?>) {
                    Map<?, ?> itemMap = (Map<?, ?>) item;
                    for (Map.Entry<?, ?> ecEntry : itemMap.entrySet()) {
                        if (ecEntry.getKey() == null || ecEntry.getValue() == null) continue;
                        parseSlotToIdPair(ecEntry.getKey().toString(), ecEntry.getValue().toString(), enderchestSlots);
                    }
                } else if (item != null) {
                    parseEnderchestSlotsFromString(item.toString(), enderchestSlots);
                }
            }
        }
    }

    private static void parseEnderchestSlotsFromString(String str, Map<Integer, Integer> enderchestSlots) {
        if (str == null) return;
        String[] tokens = str.trim().split("[\\s,]+");
        for (String token : tokens) {
            token = token.trim();
            if (token.isEmpty()) continue;
            String[] parts = token.split("[:=]", 2);
            if (parts.length == 2) {
                parseSlotToIdPair(parts[0], parts[1], enderchestSlots);
            }
        }
    }

    private static void parseSlotToIdPair(String slotStr, String idStr, Map<Integer, Integer> enderchestSlots) {
        List<Integer> sList = RangeUtil.parseRange(slotStr);
        List<Integer> idList = RangeUtil.parseRange(idStr);
        if (sList.size() == idList.size()) {
            for (int k = 0; k < sList.size(); k++) {
                enderchestSlots.put(sList.get(k), idList.get(k));
            }
        } else if (!idList.isEmpty()) {
            int singleId = idList.get(0);
            for (int slot : sList) {
                enderchestSlots.put(slot, singleId);
            }
        }
    }

    public static void parseActionSlots(Object rawActions, Map<Integer, String> actionSlots) {
        if (rawActions == null) return;
        if (rawActions instanceof ConfigurationSection) {
            rawActions = ((ConfigurationSection) rawActions).getValues(false);
        }

        if (rawActions instanceof Map<?, ?>) {
            Map<?, ?> actMap = (Map<?, ?>) rawActions;
            for (Map.Entry<?, ?> entry : actMap.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) continue;
                String slotStr = entry.getKey().toString();
                String actType = entry.getValue().toString().trim().toUpperCase();
                for (int slot : RangeUtil.parseRange(slotStr)) {
                    actionSlots.put(slot, actType);
                }
            }
        } else if (rawActions instanceof String) {
            parseActionSlotsFromString((String) rawActions, actionSlots);
        } else if (rawActions instanceof List<?>) {
            for (Object item : (List<?>) rawActions) {
                if (item instanceof ConfigurationSection) {
                    item = ((ConfigurationSection) item).getValues(false);
                }
                if (item instanceof Map<?, ?>) {
                    Map<?, ?> itemMap = (Map<?, ?>) item;
                    for (Map.Entry<?, ?> entry : itemMap.entrySet()) {
                        if (entry.getKey() == null || entry.getValue() == null) continue;
                        String slotStr = entry.getKey().toString();
                        String actType = entry.getValue().toString().trim().toUpperCase();
                        for (int slot : RangeUtil.parseRange(slotStr)) {
                            actionSlots.put(slot, actType);
                        }
                    }
                } else if (item != null) {
                    parseActionSlotsFromString(item.toString(), actionSlots);
                }
            }
        }
    }

    private static void parseActionSlotsFromString(String str, Map<Integer, String> actionSlots) {
        if (str == null) return;
        String[] tokens = str.trim().split("[\\s,]+");
        for (String token : tokens) {
            token = token.trim();
            if (token.isEmpty()) continue;
            String[] parts = token.split("[:=]", 2);
            if (parts.length == 2) {
                String actType = parts[1].trim().toUpperCase();
                for (int slot : RangeUtil.parseRange(parts[0])) {
                    actionSlots.put(slot, actType);
                }
            }
        }
    }

    public static void parseDecorationSlots(Object rawDeco, Map<Integer, Material> decorationSlots) {
        if (rawDeco == null) return;
        if (rawDeco instanceof ConfigurationSection) {
            rawDeco = ((ConfigurationSection) rawDeco).getValues(false);
        }

        if (rawDeco instanceof Map<?, ?>) {
            Map<?, ?> decoMap = (Map<?, ?>) rawDeco;
            for (Map.Entry<?, ?> entry : decoMap.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) continue;
                String slotStr = entry.getKey().toString();
                Material mat = Material.matchMaterial(entry.getValue().toString().trim().toUpperCase());
                if (mat == null) mat = Material.BLACK_STAINED_GLASS_PANE;
                for (int slot : RangeUtil.parseRange(slotStr)) {
                    decorationSlots.put(slot, mat);
                }
            }
        } else if (rawDeco instanceof String) {
            parseDecorationSlotsFromString((String) rawDeco, decorationSlots);
        } else if (rawDeco instanceof List<?>) {
            for (Object item : (List<?>) rawDeco) {
                if (item instanceof ConfigurationSection) {
                    item = ((ConfigurationSection) item).getValues(false);
                }
                if (item instanceof Map<?, ?>) {
                    Map<?, ?> itemMap = (Map<?, ?>) item;
                    for (Map.Entry<?, ?> entry : itemMap.entrySet()) {
                        if (entry.getKey() == null || entry.getValue() == null) continue;
                        String slotStr = entry.getKey().toString();
                        Material mat = Material.matchMaterial(entry.getValue().toString().trim().toUpperCase());
                        if (mat == null) mat = Material.BLACK_STAINED_GLASS_PANE;
                        for (int slot : RangeUtil.parseRange(slotStr)) {
                            decorationSlots.put(slot, mat);
                        }
                    }
                } else if (item != null) {
                    parseDecorationSlotsFromString(item.toString(), decorationSlots);
                }
            }
        }
    }

    private static void parseDecorationSlotsFromString(String str, Map<Integer, Material> decorationSlots) {
        if (str == null) return;
        String[] tokens = str.trim().split("[\\s,]+");
        for (String token : tokens) {
            token = token.trim();
            if (token.isEmpty()) continue;
            String[] parts = token.split("[:=]", 2);
            if (parts.length == 2) {
                Material mat = Material.matchMaterial(parts[1].trim().toUpperCase());
                if (mat == null) mat = Material.BLACK_STAINED_GLASS_PANE;
                for (int slot : RangeUtil.parseRange(parts[0])) {
                    decorationSlots.put(slot, mat);
                }
            }
        }
    }
}
