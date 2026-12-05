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

    private final Plugin plugin;

    private long switchCooldownMs;
    private long openCooldownMs;
    private boolean disableCommands;
    private boolean disableChat;
    private boolean disableWalking;
    private boolean disableCreative;
    private final Set<Material> blacklist = new HashSet<>();

    private boolean listenToBlock;
    private EventPriority commandPriority = EventPriority.HIGHEST;
    private String langFileName;

    // sounds (from sounds.yml)
    private String soundClickLocked;
    private String soundOpen;
    private String soundClose;
    private String soundNext;
    private String soundPrevious;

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
    private String msgClearSuccess;
    private String msgClearSuccessAll;
    private String msgClearFailed;
    private String msgClearOnlyConsole;
    private String msgClearUsage;

    private ActionItemConfig selectorBackFirst;
    private ActionItemConfig selectorBackDefault;
    private ActionItemConfig selectorNextLast;
    private ActionItemConfig selectorNextDefault;

    private final List<SelectorPageConfig> selectorPages = new ArrayList<>();

    private ActionItemConfig chestBackFirst;
    private ActionItemConfig chestBackDefault;
    private ActionItemConfig chestNextLast;
    private ActionItemConfig chestNextDefault;
    private ActionItemConfig chestMainMenu;
    private ActionItemConfig chestSearch;

    private String storageFull;
    private String storageMid;
    private String storageEmpty;

    private final Map<Integer, EnderChestConfig> chestConfigs = new LinkedHashMap<>();

    public ConfigManager(Plugin plugin) {
        this.plugin = plugin;
    }

    public void load() {
        plugin.reloadConfig();
        FileConfiguration config = plugin.getConfig();

        this.switchCooldownMs = config.getLong("protect.switch-cooldown", 250L);
        this.openCooldownMs = config.getLong("protect.open-cooldown", 1000L);
        this.disableCommands = config.getBoolean("protect.disable-commands", true);
        this.disableChat = config.getBoolean("protect.disable-chat", true);
        this.disableWalking = config.getBoolean("protect.disable-walking", true);
        this.disableCreative = config.getBoolean("protect.disable-creative", false);
        this.blacklist.clear();
        List<String> blList = config.getStringList("protect.blacklist");
        for (String blName : blList) {
            Material mat = Material.matchMaterial(blName.trim().toUpperCase());
            if (mat != null) {
                blacklist.add(mat);
            }
        }

        this.listenToBlock = config.getBoolean("settings.listen-to-block", true);
        this.commandPriority = parseEventPriority(config.getString("settings.command-priority", "HIGHEST"));
        this.langFileName = config.getString("settings.lang", "en.yml");

        // v1.2: update checker settings
        this.updateCheckerEnabled = config.getBoolean("settings.update-checker.check-startup", true);
        this.updateCheckerNotify = config.getBoolean("settings.update-checker.notify", true);

        // Load sounds from sounds.yml
        loadSounds();

        // Load messages from lang file
        loadLang();

        // Load GUI config
        loadPages(config);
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

        this.msgMigrationSuccess = lang.getString("messages.migration.success", "§8» §7Successfully migrated files from §c%previous% format §7to §a%new% format");
        this.msgMigrationFailed = lang.getString("messages.migration.failed", "§8» §7While doing the migration something went wrong.. check the console for more info!");
        this.msgMigrationUsage = lang.getString("messages.migration.usage", "§8» §7Correct usage: §c/aec migration [old format] [new format]");

        String sameDb = lang.getString("messages.migration.known-errors.same_databases");
        if (sameDb == null) sameDb = lang.getString("messages.migration.known-errors.same-database", "§8» §7The database formats you typed as §cold §7and §cnew §7are §cthe same§7!");
        this.msgMigrationSameDatabases = sameDb;

        this.msgMigrationUnknown = lang.getString("messages.migration.known-errors.unknow", "§8» §7The database format you typed §f{arg} §7has not been found!");
        this.msgMigrationTypeOnlyFrom = lang.getString("messages.migration.known-errors.type-only-from", "§8» §7This database type can only be used as §fsource §7of data, not the §fdestination§7.");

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
            signLines = List.of("", "^^^^^^^^", "Enter phrase", "To search");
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
    }

    private void saveLangResource(String resourcePath) {
        File file = new File(plugin.getDataFolder(), resourcePath);
        if (!file.exists()) {
            plugin.saveResource(resourcePath, false);
        }
    }

    private void loadPages(FileConfiguration config) {
        this.selectorEnabled = config.getBoolean("pages.selector.enabled", true);
        this.selectorBackFirst = ActionItemConfig.fromSection(config.getConfigurationSection("pages.selector.actions.back.first"), Material.BARRIER, "&cThis is the first page!");
        this.selectorBackDefault = ActionItemConfig.fromSection(config.getConfigurationSection("pages.selector.actions.back.default"), Material.ARROW, "&cPrevious page!");
        this.selectorNextLast = ActionItemConfig.fromSection(config.getConfigurationSection("pages.selector.actions.next.last"), Material.BARRIER, "&cThis is the last page!");
        this.selectorNextDefault = ActionItemConfig.fromSection(config.getConfigurationSection("pages.selector.actions.next.default"), Material.ARROW, "&aNext page!");

        this.selectorPages.clear();
        List<?> rawPagesList = config.getList("pages.selector.pages");
        if (rawPagesList != null) {
            for (int i = 0; i < rawPagesList.size(); i++) {
                Object entry = rawPagesList.get(i);
                if (entry instanceof Map<?, ?> pageMap) {
                    if (pageMap.get("title") == null && pageMap.get("page") instanceof Map<?, ?> inner) {
                        pageMap = inner;
                    }
                    String title = pageMap.get("title") != null ? pageMap.get("title").toString() : "§8Enderchest Page (#" + (i + 1) + ")";
                    int size = 3;
                    if (pageMap.get("size") != null) {
                        try {
                            size = Integer.parseInt(pageMap.get("size").toString());
                        } catch (NumberFormatException ignored) {}
                    }

                    Map<Integer, String> actionSlots = new HashMap<>();
                    Map<Integer, Material> decorationSlots = new HashMap<>();
                    Map<Integer, Integer> enderchestSlots = new HashMap<>();

                    Object rawSlots = pageMap.get("slots");
                    if (rawSlots instanceof ConfigurationSection cs) {
                        rawSlots = cs.getValues(false);
                    }
                    if (rawSlots instanceof Map<?, ?> slotsMap) {
                        parseActionSlots(slotsMap.get("actions"), actionSlots);

                        Object rawDeco = slotsMap.get("decoration");
                        if (rawDeco == null) rawDeco = slotsMap.get("decorations");
                        parseDecorationSlots(rawDeco, decorationSlots);

                        parseEnderchestSlots(slotsMap.get("enderchests"), enderchestSlots);
                    }

                    this.selectorPages.add(new SelectorPageConfig(i, title, size, actionSlots, decorationSlots, enderchestSlots));
                }
            }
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

        this.chestConfigs.clear();
        ConfigurationSection ecSection = config.getConfigurationSection("pages.enderchests");
        if (ecSection != null) {
            for (String key : ecSection.getKeys(false)) {
                if (key.equalsIgnoreCase("actions") || key.equalsIgnoreCase("placeholders")) {
                    continue;
                }
                ConfigurationSection sec = ecSection.getConfigurationSection(key);
                if (sec == null) continue;

                List<Integer> ids = RangeUtil.parseRange(key);
                if (ids.isEmpty()) continue;

                String displayname = sec.getString("displayname", "§7Enderchest");
                String title = sec.getString("title", "§7Opened: Enderchest #{ID}");
                List<String> loreUnlocked = sec.getStringList("lore.unlocked");
                List<String> loreLocked = sec.getStringList("lore.locked");
                String permissionNode = sec.getString("permission-node", "");
                int size = sec.getInt("size", 6);

                Set<Integer> itemSlots = new HashSet<>();
                Object rawItems = sec.get("slots.items");
                if (rawItems instanceof List<?> list) {
                    for (Object itemObj : list) {
                        itemSlots.addAll(RangeUtil.parseRange(itemObj.toString()));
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

                if (itemSlots.isEmpty()) {
                    int totalSlots = size * 9;
                    for (int s = 0; s < totalSlots; s++) {
                        if (!decoSlots.containsKey(s) && !actSlots.containsKey(s)) {
                            itemSlots.add(s);
                        }
                    }
                }

                for (int id : ids) {
                    EnderChestConfig ecc = new EnderChestConfig(id, displayname, title, loreUnlocked, loreLocked,
                            permissionNode, size, itemSlots, decoSlots, actSlots);
                    chestConfigs.put(id, ecc);
                }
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
        return chestConfigs.keySet().stream().max(Integer::compareTo).orElse(1);
    }

    public int getFirstChestId() {
        return chestConfigs.isEmpty() ? 1 : chestConfigs.keySet().iterator().next();
    }

    // --- Static parsers ---

    public static void parseEnderchestSlots(Object rawEcs, Map<Integer, Integer> enderchestSlots) {
        if (rawEcs == null) return;
        if (rawEcs instanceof ConfigurationSection cs) {
            rawEcs = cs.getValues(false);
        }

        if (rawEcs instanceof Map<?, ?> ecMap) {
            for (Map.Entry<?, ?> ecEntry : ecMap.entrySet()) {
                if (ecEntry.getKey() == null || ecEntry.getValue() == null) continue;
                parseSlotToIdPair(ecEntry.getKey().toString(), ecEntry.getValue().toString(), enderchestSlots);
            }
        } else if (rawEcs instanceof String ecStr) {
            parseEnderchestSlotsFromString(ecStr, enderchestSlots);
        } else if (rawEcs instanceof List<?> ecList) {
            for (Object item : ecList) {
                if (item instanceof ConfigurationSection cs) {
                    item = cs.getValues(false);
                }
                if (item instanceof Map<?, ?> itemMap) {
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
        if (rawActions instanceof ConfigurationSection cs) {
            rawActions = cs.getValues(false);
        }

        if (rawActions instanceof Map<?, ?> actMap) {
            for (Map.Entry<?, ?> entry : actMap.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) continue;
                String slotStr = entry.getKey().toString();
                String actType = entry.getValue().toString().trim().toUpperCase();
                for (int slot : RangeUtil.parseRange(slotStr)) {
                    actionSlots.put(slot, actType);
                }
            }
        } else if (rawActions instanceof String actStr) {
            parseActionSlotsFromString(actStr, actionSlots);
        } else if (rawActions instanceof List<?> actList) {
            for (Object item : actList) {
                if (item instanceof ConfigurationSection cs) {
                    item = cs.getValues(false);
                }
                if (item instanceof Map<?, ?> itemMap) {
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
        if (rawDeco instanceof ConfigurationSection cs) {
            rawDeco = cs.getValues(false);
        }

        if (rawDeco instanceof Map<?, ?> decoMap) {
            for (Map.Entry<?, ?> entry : decoMap.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) continue;
                String slotStr = entry.getKey().toString();
                Material mat = Material.matchMaterial(entry.getValue().toString().trim().toUpperCase());
                if (mat == null) mat = Material.BLACK_STAINED_GLASS_PANE;
                for (int slot : RangeUtil.parseRange(slotStr)) {
                    decorationSlots.put(slot, mat);
                }
            }
        } else if (rawDeco instanceof String decoStr) {
            parseDecorationSlotsFromString(decoStr, decorationSlots);
        } else if (rawDeco instanceof List<?> decoList) {
            for (Object item : decoList) {
                if (item instanceof ConfigurationSection cs) {
                    item = cs.getValues(false);
                }
                if (item instanceof Map<?, ?> itemMap) {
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
