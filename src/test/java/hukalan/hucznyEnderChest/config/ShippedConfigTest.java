package hukalan.hucznyEnderChest.config;

import hukalan.hucznyEnderChest.util.RangeUtil;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Validates the {@code config.yml} that ships inside the jar, so an invalid default layout can
 * never reach users. Runs without a Minecraft server (only Bukkit's YAML wrapper is used).
 */
public class ShippedConfigTest {

    private static File configFile() {
        File file = new File("src/main/resources/config.yml");
        assertTrue("config.yml not found at " + file.getAbsolutePath(), file.isFile());
        return file;
    }

    @Test
    public void shippedConfigParses() {
        YamlConfiguration config = YamlConfiguration.loadConfiguration(configFile());
        assertTrue("version key is required by ConfigMigrator", config.isSet("version"));
        assertTrue("settings.metrics is missing", config.isBoolean("settings.metrics"));
        assertTrue("protect.open-cooldown is missing", config.isSet("protect.open-cooldown"));
        assertTrue("pages.enderchests is missing", config.isConfigurationSection("pages.enderchests"));
    }

    @Test
    public void everyEnderchestSectionHasValidLayout() {
        YamlConfiguration config = YamlConfiguration.loadConfiguration(configFile());
        ConfigurationSection root = config.getConfigurationSection("pages.enderchests");
        assertNotNull(root);

        int chestSections = 0;
        for (String key : root.getKeys(false)) {
            if (key.equalsIgnoreCase("actions") || key.equalsIgnoreCase("placeholders")) {
                continue;
            }
            chestSections++;

            List<Integer> ids = RangeUtil.parseRange(key);
            assertFalse("invalid chest id/range: " + key, ids.isEmpty());

            ConfigurationSection section = root.getConfigurationSection(key);
            assertNotNull("missing section for " + key, section);

            int size = section.getInt("size", 6);
            assertTrue("size out of range for " + key + ": " + size, size >= 1 && size <= 6);
            assertFalse("missing permission-node for " + key, section.getString("permission-node", "").isEmpty());

            int inventorySize = size * 9;
            Map<Integer, org.bukkit.Material> decoration = new java.util.LinkedHashMap<>();
            ConfigManager.parseDecorationSlots(section.get("slots.decoration"), decoration);

            Map<Integer, String> actions = new java.util.LinkedHashMap<>();
            ConfigManager.parseActionSlots(section.get("slots.actions"), actions);

            for (int slot : decoration.keySet()) {
                assertTrue("decoration slot " + slot + " out of range in " + key, slot >= 0 && slot < inventorySize);
            }
            for (int slot : actions.keySet()) {
                assertTrue("action slot " + slot + " out of range in " + key, slot >= 0 && slot < inventorySize);
            }

            Object rawItems = section.get("slots.items");
            assertNotNull("slots.items is missing in " + key, rawItems);
            if (rawItems instanceof List<?> list) {
                for (Object entry : list) {
                    for (int slot : RangeUtil.parseRange(String.valueOf(entry))) {
                        assertTrue("item slot " + slot + " out of range in " + key, slot >= 0 && slot < inventorySize);
                        assertFalse("item slot " + slot + " overlaps an action in " + key, actions.containsKey(slot));
                        assertFalse("item slot " + slot + " overlaps a decoration in " + key, decoration.containsKey(slot));
                    }
                }
            }
        }
        assertTrue("no enderchest configured in the shipped config", chestSections > 0);
    }
}
