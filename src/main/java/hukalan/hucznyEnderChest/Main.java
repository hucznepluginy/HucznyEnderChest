package hukalan.hucznyEnderChest;

import hukalan.hucznyEnderChest.command.AdminEnderChestCommand;
import hukalan.hucznyEnderChest.command.EnderChestCommand;
import hukalan.hucznyEnderChest.config.ConfigManager;
import hukalan.hucznyEnderChest.config.ConfigMigrator;
import hukalan.hucznyEnderChest.config.LangMigrator;
import hukalan.hucznyEnderChest.database.DatabaseManager;
import hukalan.hucznyEnderChest.gui.MenuManager;
import hukalan.hucznyEnderChest.listener.AdminJoinListener;
import hukalan.hucznyEnderChest.listener.CommandOverrideListener;
import hukalan.hucznyEnderChest.listener.EnderChestListener;
import hukalan.hucznyEnderChest.metrics.MetricsManager;
import hukalan.hucznyEnderChest.search.ChatSearchManager;
import hukalan.hucznyEnderChest.search.SearchService;
import hukalan.hucznyEnderChest.search.SignSearchManager;
import hukalan.hucznyEnderChest.update.UpdateChecker;
import hukalan.hucznyEnderChest.util.ChatUtil;
import hukalan.hucznyEnderChest.util.SchedulerUtil;
import hukalan.hucznyEnderChest.util.SoundUtil;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.plugin.java.JavaPlugin;

public class Main extends JavaPlugin {

    private static Main instance;
    private ConfigManager configManager;
    private DatabaseManager databaseManager;
    private MenuManager menuManager;
    private UpdateChecker updateChecker;
    private SearchService searchService;
    private SignSearchManager signSearchManager;
    private ChatSearchManager chatSearchManager;
    private CommandOverrideListener commandOverrideListener;
    private final Listener commandPreprocessListener = new Listener() {};

    @Override
    public void onEnable() {
        instance = this;

        // Must run before anything schedules a task: Folia rejects the classic Bukkit scheduler.
        SchedulerUtil.init(this);

        getLogger().info("Starting plugin HucznyEnderChest...");

        // Save default resource files
        saveDefaultConfig();
        saveResourceIfMissing("database.yml");
        saveResourceIfMissing("sounds.yml");
        saveResourceIfMissing("lang/en.yml");
        saveResourceIfMissing("lang/pl.yml");

        // v1.2: Migrate config and lang files from older versions before loading
        new ConfigMigrator(this).migrate();
        new LangMigrator(this).migrate();

        this.configManager = new ConfigManager(this);
        this.configManager.load();

        this.databaseManager = new DatabaseManager(this);
        this.databaseManager.init();

        this.menuManager = new MenuManager(this, configManager, databaseManager);
        this.searchService = new SearchService(this, configManager, databaseManager, menuManager);
        // v1.6: the chat prompt covers servers without the 1.20+ sign API and CHAT_ONLY setups
        this.signSearchManager = new SignSearchManager(this, configManager, menuManager, searchService);
        this.chatSearchManager = new ChatSearchManager(this, configManager, menuManager, searchService);

        // v1.2: Update Checker
        this.updateChecker = new UpdateChecker(this);
        if (configManager.isUpdateCheckerEnabled()) {
            updateChecker.check(configManager.isUpdateCheckerNotify());
        }

        // v1.2: bStats metrics (opt-out via settings.metrics)
        if (configManager.isMetricsEnabled()) {
            new MetricsManager(this).start();
        }

        // Commands
        EnderChestCommand ecCmd = new EnderChestCommand(this, configManager, menuManager);
        PluginCommand enderchestPluginCmd = getCommand("enderchest");
        if (enderchestPluginCmd != null) {
            enderchestPluginCmd.setExecutor(ecCmd);
            enderchestPluginCmd.setTabCompleter(ecCmd);
        }

        AdminEnderChestCommand aecCmd = new AdminEnderChestCommand(this, configManager, searchService);
        PluginCommand aenderchestPluginCmd = getCommand("aenderchest");
        if (aenderchestPluginCmd != null) {
            aenderchestPluginCmd.setExecutor(aecCmd);
            aenderchestPluginCmd.setTabCompleter(aecCmd);
        }

        // Listeners
        Bukkit.getPluginManager().registerEvents(new EnderChestListener(this, configManager, menuManager, signSearchManager, chatSearchManager), this);
        this.commandOverrideListener = new CommandOverrideListener(ecCmd, enderchestPluginCmd, aecCmd, aenderchestPluginCmd);
        Bukkit.getPluginManager().registerEvents(commandOverrideListener, this);
        registerCommandOverridePreprocess();
        Bukkit.getPluginManager().registerEvents(signSearchManager, this);
        Bukkit.getPluginManager().registerEvents(chatSearchManager, this);
        Bukkit.getPluginManager().registerEvents(new AdminJoinListener(this, updateChecker), this);

        // v1.5: clean up temporary search signs a crash/unclean shutdown left in the world
        signSearchManager.restorePendingSigns();

        // Claim command aliases in CommandMap after all plugins finish enabling
        SchedulerUtil.runGlobalLater(this, () -> forceClaimCommandMapAliases(enderchestPluginCmd, aenderchestPluginCmd), 1L);

        getLogger().info("Plugin HucznyEnderChest v" + getDescription().getVersion() + " successfully enabled!");
    }

    @Override
    public void onDisable() {
        if (signSearchManager != null) {
            // Restores what it can; anything the region refuses stays in pending-signs.yml and is
            // cleaned up on the next startup (Folia halts regions before plugins are disabled).
            try {
                signSearchManager.cleanupAll();
            } catch (Exception e) {
                // Never let the sign cleanup stop the chest saves below
                getLogger().warning("Could not clean up temporary search signs: " + e.getMessage());
            }
        }

        if (chatSearchManager != null) {
            // Stops the looping title prompts, otherwise they would keep firing during shutdown
            try {
                chatSearchManager.cleanupAll();
            } catch (Exception e) {
                getLogger().warning("Could not stop the chat search prompts: " + e.getMessage());
            }
        }

        if (menuManager != null && databaseManager != null) {
            // Let in-flight async saves finish before the pool is closed, then flush open chests
            menuManager.awaitPendingSaves();
            // Shutdown path: scheduler is unavailable, so every open chest is flushed synchronously
            int saved = menuManager.saveAllSync();
            if (saved > 0) {
                getLogger().info("Saved " + saved + " open enderchest(s) before shutdown.");
            }
        }

        if (databaseManager != null) {
            databaseManager.close();
        }

        handlerListCleanup();

        getLogger().info("Plugin HucznyEnderChest disabled.");
    }

    private void handlerListCleanup() {
        try {
            HandlerList.unregisterAll(commandPreprocessListener);
        } catch (Exception ignored) {
            // plugin is shutting down anyway
        }
    }

    private void saveResourceIfMissing(String resourcePath) {
        java.io.File file = new java.io.File(getDataFolder(), resourcePath);
        if (!file.exists()) {
            file.getParentFile().mkdirs();
            saveResource(resourcePath, false);
        }
    }

    /**
     * Re-points the plain command labels at our {@link PluginCommand}s so that a plugin which
     * claimed {@code /enderchest} earlier can not steal them.
     *
     * <p>This only touches the Bukkit {@code knownCommands} map - never the Brigadier dispatcher -
     * and only writes labels that currently resolve to a different command. Writing an already
     * correct label is a no-op, which keeps the shared map structurally untouched while Paper is
     * building command trees asynchronously.</p>
     */
    @SuppressWarnings("unchecked")
    private void forceClaimCommandMapAliases(PluginCommand ecCmd, PluginCommand aecCmd) {
        try {
            Object commandMap = Bukkit.getServer().getClass().getMethod("getCommandMap").invoke(Bukkit.getServer());
            java.util.Map<String, org.bukkit.command.Command> known =
                    (java.util.Map<String, org.bukkit.command.Command>) commandMap.getClass()
                            .getMethod("getKnownCommands").invoke(commandMap);

            int claimed = 0;
            if (ecCmd != null) {
                claimed += claimLabels(known, ecCmd, "ec", "enderchest", "hucznyec", "hucznyenderchest");
            }
            if (aecCmd != null) {
                claimed += claimLabels(known, aecCmd, "aec", "aenderchest", "ahucznyec", "ahucznyenderchest");
            }
            if (claimed > 0) {
                getLogger().info("Claimed " + claimed + " command label(s) for /ec and /aec.");
            }
        } catch (Throwable t) {
            getLogger().warning("Could not claim command aliases (harmless, /ec still works): " + t.getMessage());
        }
    }

    private static int claimLabels(java.util.Map<String, org.bukkit.command.Command> known,
                                   org.bukkit.command.Command command,
                                   String... labels) {
        int claimed = 0;
        for (String label : labels) {
            if (known.get(label) == command) {
                continue;
            }
            known.put(label, command);
            claimed++;
        }
        return claimed;
    }

    private void registerCommandOverridePreprocess() {
        if (commandOverrideListener == null) return;
        HandlerList.unregisterAll(commandPreprocessListener);
        Bukkit.getPluginManager().registerEvent(
                PlayerCommandPreprocessEvent.class,
                commandPreprocessListener,
                configManager.getCommandPriority(),
                (listener, event) -> {
                    if (event instanceof PlayerCommandPreprocessEvent) {
                        commandOverrideListener.onPlayerCommandPreprocess((PlayerCommandPreprocessEvent) event);
                    }
                },
                this,
                false
        );
    }

    /**
     * Reloads every configuration file.
     *
     * <p>Open GUIs are saved and closed first: a reload can change chest sizes, storage slots and
     * action slots, and keeping a stale menu open would silently hide (or drop) items that are no
     * longer stored in a storage slot.</p>
     *
     * @return number of configuration warnings produced by the reload
     */
    public int reloadPluginConfig() {
        if (menuManager != null) {
            menuManager.flushAndCloseAll();
            menuManager.awaitPendingSaves();
            menuManager.invalidatePermissions(null);
        }

        ChatUtil.clearCache();
        SoundUtil.clearCache();

        configManager.load();
        registerCommandOverridePreprocess();

        return configManager.getLoadWarnings().size();
    }

    public static Main getInstance() {
        return instance;
    }

    public ConfigManager getConfigManager() {
        return configManager;
    }

    public DatabaseManager getDatabaseManager() {
        return databaseManager;
    }

    public MenuManager getMenuManager() {
        return menuManager;
    }

    public UpdateChecker getUpdateChecker() {
        return updateChecker;
    }
}
