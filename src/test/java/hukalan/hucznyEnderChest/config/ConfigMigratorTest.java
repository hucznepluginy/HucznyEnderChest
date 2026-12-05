package hukalan.hucznyEnderChest.config;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Checks that the 1.4 {@code config.yml} / {@code sounds.yml} migrations work on files created by
 * older versions. Runs without a Minecraft server (the key injection helpers are pure string
 * operations, only Bukkit's YAML wrapper is used for the validity checks).
 */
public class ConfigMigratorTest {

    /** config.yml as it looked before 1.3/1.4 (only the 1.2 keys). */
    private static final String LEGACY_CONFIG = String.join("\n",
            "version: 1.2 # Don't touch, it's so that the config can now auto-update",
            "settings:",
            "  # Should the plugin listen on block interaction (right click)",
            "  listen-to-block: true",
            "  # Which language file should the plugin use for the messages?",
            "  lang: \"en.yml\"",
            "  # Update Checker section",
            "  update-checker:",
            "    check-startup: true",
            "    notify: true",
            "protect:",
            "  switch-cooldown: 250",
            "  # Blacklisted items from putting into your enderchest",
            "  blacklist:",
            "    - BARRIER",
            "pages:",
            "  selector:",
            "    title: \"&8Enderchest\"",
            "  enderchests:",
            "    actions:",
            "      mainmenu:",
            "        material: NETHER_STAR",
            "        displayname: \"&eMain menu\"",
            "    1;3:",
            "      displayname: \"&7Enderchest &fPLAYER\"",
            "      size: 6",
            "");

    /** Runs the injections in exactly the same order as {@link ConfigMigrator#migrate()}. */
    private static String migrate(String content) {
        String result = content.replaceFirst(
                "(?m)^version:.*$",
                "version: 1.4 # Don't touch, it's so that the config can now auto-update");
        result = ConfigMigrator.injectSelectorEnabledIfMissing(result);
        result = ConfigMigrator.injectChestSearchActionIfMissing(result);
        result = ConfigMigrator.injectProtectV14IfMissing(result);
        result = ConfigMigrator.injectCommandPriorityIfMissing(result);
        result = ConfigMigrator.injectSettingsMetricsIfMissing(result);
        return result;
    }

    private static String read(String path) throws IOException {
        File file = new File(path);
        assertTrue(path + " not found at " + file.getAbsolutePath(), file.isFile());
        return new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).replace("\r\n", "\n");
    }

    private static YamlConfiguration parse(String content, String description) {
        YamlConfiguration yaml = new YamlConfiguration();
        try {
            yaml.loadFromString(content);
        } catch (InvalidConfigurationException e) {
            fail(description + " is not valid YAML after the migration: " + e.getMessage());
        }
        return yaml;
    }


    @Test
    public void legacyConfigReceivesEveryV14Key() {
        String migrated = migrate(LEGACY_CONFIG);

        assertTrue("version header not bumped", migrated.contains("version: 1.4"));
        assertTrue("settings.command-priority missing", migrated.contains("  command-priority: \"HIGHEST\""));
        assertTrue("settings.metrics missing", migrated.contains("  metrics: true"));
        assertTrue("protect.open-cooldown missing", migrated.contains("  open-cooldown: 1000"));
        assertTrue("protect.disable-commands missing", migrated.contains("  disable-commands: true"));
        assertTrue("protect.disable-chat missing", migrated.contains("  disable-chat: true"));
        assertTrue("protect.disable-walking missing", migrated.contains("  disable-walking: true"));
        assertTrue("protect.disable-creative missing", migrated.contains("  disable-creative: false"));
        assertTrue("pages.selector.enabled missing", migrated.contains("    enabled: true"));
        assertTrue("pages.enderchests.actions.search missing", migrated.contains("      search:"));

        YamlConfiguration yaml = parse(migrated, "migrated 1.2 config");
        assertTrue(yaml.isBoolean("settings.metrics"));
        assertTrue(yaml.isString("settings.command-priority"));
        assertEquals(1000, yaml.getInt("protect.open-cooldown"));
        assertTrue(yaml.isBoolean("protect.disable-walking"));
        assertTrue(yaml.isBoolean("pages.selector.enabled"));
        assertEquals("OAK_SIGN", yaml.getString("pages.enderchests.actions.search.material"));
        // user values must stay untouched
        assertEquals(250, yaml.getInt("protect.switch-cooldown"));
        assertEquals(6, yaml.getInt("pages.enderchests.1;3.size"));
        assertEquals("BARRIER", yaml.getStringList("protect.blacklist").get(0));
    }

    @Test
    public void migrationIsIdempotent() {
        String once = migrate(LEGACY_CONFIG);
        assertEquals("second migration changed the config again", once, migrate(once));
    }


    @Test
    public void shippedConfigAlreadyContainsEveryMigratedKey() throws IOException {
        String shipped = read("src/main/resources/config.yml");

        assertEquals("shipped config.yml misses pages.selector.enabled",
                shipped, ConfigMigrator.injectSelectorEnabledIfMissing(shipped));
        assertEquals("shipped config.yml misses pages.enderchests.actions.search",
                shipped, ConfigMigrator.injectChestSearchActionIfMissing(shipped));
        assertEquals("shipped config.yml misses a 1.4 protect key",
                shipped, ConfigMigrator.injectProtectV14IfMissing(shipped));
        assertEquals("shipped config.yml misses settings.command-priority",
                shipped, ConfigMigrator.injectCommandPriorityIfMissing(shipped));
        assertEquals("shipped config.yml misses settings.metrics",
                shipped, ConfigMigrator.injectSettingsMetricsIfMissing(shipped));
    }

    @Test
    public void legacySoundsConfigGetsPlaybackModifiers() {
        String legacy = String.join("\n",
                "sounds:",
                "  open: BLOCK_ENDER_CHEST_OPEN",
                "  close: BLOCK_ENDER_CHEST_CLOSE",
                "");

        String migrated = ConfigMigrator.addSoundsPlaybackModifiers(legacy);
        assertTrue("volume missing", migrated.contains("volume: 1.0"));
        assertTrue("pitch missing", migrated.contains("pitch: 1.0"));
        assertEquals("sounds.yml migration is not idempotent",
                migrated, ConfigMigrator.addSoundsPlaybackModifiers(migrated));

        YamlConfiguration yaml = parse(migrated, "migrated sounds.yml");
        assertEquals(1.0d, yaml.getDouble("volume"), 0.0001d);
        assertEquals(1.0d, yaml.getDouble("pitch"), 0.0001d);
        assertEquals("BLOCK_ENDER_CHEST_OPEN", yaml.getString("sounds.open"));
    }

    @Test
    public void shippedSoundsConfigAlreadyHasPlaybackModifiers() throws IOException {
        String shipped = read("src/main/resources/sounds.yml");
        assertEquals("shipped sounds.yml misses volume/pitch",
                shipped, ConfigMigrator.addSoundsPlaybackModifiers(shipped));
    }
}
