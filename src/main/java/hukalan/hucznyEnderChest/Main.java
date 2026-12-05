package hukalan.hucznyEnderChest;

import hukalan.hucznyEnderChest.command.AdminEnderChestCommand;
import hukalan.hucznyEnderChest.command.EnderChestCommand;
import hukalan.hucznyEnderChest.config.ConfigManager;
import hukalan.hucznyEnderChest.config.ConfigMigrator;
import hukalan.hucznyEnderChest.config.LangMigrator;
import hukalan.hucznyEnderChest.database.DatabaseManager;
import hukalan.hucznyEnderChest.gui.EnderChestHolder;
import hukalan.hucznyEnderChest.gui.MenuManager;
import hukalan.hucznyEnderChest.listener.AdminJoinListener;
import hukalan.hucznyEnderChest.listener.CommandOverrideListener;
import hukalan.hucznyEnderChest.listener.EnderChestListener;
import hukalan.hucznyEnderChest.metrics.MetricsManager;
import hukalan.hucznyEnderChest.search.SearchService;
import hukalan.hucznyEnderChest.search.SignSearchManager;
import hukalan.hucznyEnderChest.update.UpdateChecker;
import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

public class Main extends JavaPlugin {

    private static Main instance;
    private ConfigManager configManager;
    private DatabaseManager databaseManager;
    private MenuManager menuManager;
    private UpdateChecker updateChecker;
    private SearchService searchService;
    private SignSearchManager signSearchManager;

    @Override
    public void onEnable() {
        instance = this;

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
        this.signSearchManager = new SignSearchManager(this, configManager, menuManager, searchService);

        // v1.2: Update Checker
        this.updateChecker = new UpdateChecker(this);
        if (configManager.isUpdateCheckerEnabled()) {
            updateChecker.check(configManager.isUpdateCheckerNotify());
        }

        // v1.2: bStats metrics
        new MetricsManager(this).start();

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
        Bukkit.getPluginManager().registerEvents(new EnderChestListener(this, configManager, menuManager, signSearchManager), this);
        Bukkit.getPluginManager().registerEvents(new CommandOverrideListener(ecCmd, enderchestPluginCmd, aecCmd, aenderchestPluginCmd), this);
        Bukkit.getPluginManager().registerEvents(signSearchManager, this);
        Bukkit.getPluginManager().registerEvents(new AdminJoinListener(this, updateChecker), this);

        // Claim command aliases in CommandMap after all plugins finish enabling
        Bukkit.getScheduler().runTask(this, () -> forceClaimCommandMapAliases(enderchestPluginCmd, aenderchestPluginCmd));

        getLogger().info("Plugin HucznyEnderChest v" + getDescription().getVersion() + " successfully enabled!");
    }

    @Override
    public void onDisable() {
        if (signSearchManager != null) {
            signSearchManager.cleanupAll();
        }

        if (menuManager != null && databaseManager != null) {
            // Wait for any in-flight async chest saves before flushing open inventories and
            // closing pool
            menuManager.awaitPendingSaves();

            if (databaseManager.isFunctional()) {
                menuManager.getActiveInventories().forEach((key, inv) -> {
                    if (inv.getHolder() instanceof EnderChestHolder holder) {
                        ItemStack[] contents = EnderChestHolder.snapshotContents(holder, inv);
                        try {
                            databaseManager.saveChest(holder.getOwnerUuid(), holder.getOwnerName(), holder.getChestId(),
                                    inv.getSize() / 9, contents);
                        } catch (Exception e) {
                            getLogger().severe("Error saving enderchest on shutdown: " + e.getMessage());
                        }
                    }
                });
            }
        }

        if (databaseManager != null) {
            databaseManager.close();
        }

        getLogger().info("Plugin HucznyEnderChest disabled.");
    }

    private void saveResourceIfMissing(String resourcePath) {
        java.io.File file = new java.io.File(getDataFolder(), resourcePath);
        if (!file.exists()) {
            file.getParentFile().mkdirs();
            saveResource(resourcePath, false);
        }
    }

    @SuppressWarnings("unchecked")
    private void forceClaimCommandMapAliases(PluginCommand ecCmd, PluginCommand aecCmd) {
        try {
            Object commandMap = Bukkit.getServer().getClass().getMethod("getCommandMap").invoke(Bukkit.getServer());
            java.util.Map<String, org.bukkit.command.Command> known =
                    (java.util.Map<String, org.bukkit.command.Command>) commandMap.getClass()
                            .getMethod("getKnownCommands").invoke(commandMap);
            if (ecCmd != null) {
                known.put("ec", ecCmd);
                known.put("enderchest", ecCmd);
                known.put("hucznyec", ecCmd);
                known.put("hucznyenderchest", ecCmd);
            }
            if (aecCmd != null) {
                known.put("aec", aecCmd);
                known.put("aenderchest", aecCmd);
                known.put("ahucznyec", aecCmd);
                known.put("ahucznyenderchest", aecCmd);
            }
        } catch (Throwable ignored) {}
    }

    public void reloadPluginConfig() {
        configManager.load();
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
