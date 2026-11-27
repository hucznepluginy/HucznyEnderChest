package hukalan.hucznyEnderChest;

import hukalan.hucznyEnderChest.command.AdminEnderChestCommand;
import hukalan.hucznyEnderChest.command.EnderChestCommand;
import hukalan.hucznyEnderChest.config.ConfigManager;
import hukalan.hucznyEnderChest.database.DatabaseManager;
import hukalan.hucznyEnderChest.gui.EnderChestHolder;
import hukalan.hucznyEnderChest.gui.MenuManager;
import hukalan.hucznyEnderChest.listener.EnderChestListener;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.PluginCommand;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

public class Main extends JavaPlugin {

    private static Main instance;
    private ConfigManager configManager;
    private DatabaseManager databaseManager;
    private MenuManager menuManager;

    @Override
    public void onEnable() {
        instance = this;

        // Save default resource files
        saveDefaultConfig();
        saveResourceIfMissing("database.yml");
        saveResourceIfMissing("sounds.yml");
        saveResourceIfMissing("lang/en.yml");
        saveResourceIfMissing("lang/pl.yml");

        this.configManager = new ConfigManager(this);
        this.configManager.load();

        this.databaseManager = new DatabaseManager(this);
        this.databaseManager.init();

        this.menuManager = new MenuManager(this, configManager, databaseManager);

        EnderChestCommand ecCmd = new EnderChestCommand(this, configManager, menuManager);
        PluginCommand enderchestPluginCmd = getCommand("enderchest");
        if (enderchestPluginCmd != null) {
            enderchestPluginCmd.setExecutor(ecCmd);
            enderchestPluginCmd.setTabCompleter(ecCmd);
        }

        AdminEnderChestCommand aecCmd = new AdminEnderChestCommand(this, configManager);
        PluginCommand aenderchestPluginCmd = getCommand("aenderchest");
        if (aenderchestPluginCmd != null) {
            aenderchestPluginCmd.setExecutor(aecCmd);
            aenderchestPluginCmd.setTabCompleter(aecCmd);
        }

        Bukkit.getPluginManager().registerEvents(new EnderChestListener(this, configManager, menuManager), this);

        getLogger().info("Plugin HucznyEnderChest v1.1 zostal pomyslnie wlaczony!");
    }

    @Override
    public void onDisable() {
        if (menuManager != null && databaseManager != null && databaseManager.isFunctional()) {
            menuManager.getActiveInventories().forEach((key, inv) -> {
                if (inv.getHolder() instanceof EnderChestHolder holder) {
                    ItemStack[] contents = new ItemStack[inv.getSize()];
                    for (int i = 0; i < contents.length; i++) {
                        if (holder.getItemSlots().contains(i)) {
                            contents[i] = inv.getItem(i);
                        } else {
                            contents[i] = new ItemStack(Material.AIR);
                        }
                    }
                    try {
                        databaseManager.saveChest(holder.getOwnerUuid(), holder.getOwnerName(), holder.getChestId(), inv.getSize() / 9, contents);
                    } catch (Exception e) {
                        getLogger().severe("Blad podczas zapisywania enderchesta przy wylaczaniu: " + e.getMessage());
                    }
                }
            });
        }

        if (databaseManager != null) {
            databaseManager.close();
        }

        getLogger().info("Plugin HucznyEnderChest zostal wylaczony.");
    }

    private void saveResourceIfMissing(String resourcePath) {
        java.io.File file = new java.io.File(getDataFolder(), resourcePath);
        if (!file.exists()) {
            file.getParentFile().mkdirs();
            saveResource(resourcePath, false);
        }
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
}
