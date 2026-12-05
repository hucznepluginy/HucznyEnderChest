package hukalan.hucznyEnderChest.config;

import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Verifies that {@code lang/*.yml} files created by older versions receive every 1.4 key
 * ({@code messages.protect}, {@code messages.clear}, {@code messages.reload-warnings},
 * {@code messages.migration.known-errors.type-only-from} and the {@code /aec clear} help entry).
 */
public class LangMigratorTest {

    /** en.yml as it looked before 1.4 (no protect/clear/reload-warnings keys). */
    private static final String LEGACY_EN = String.join("\n",
            "commands:",
            "  bypass: \"-unlock\"",
            "  help: \"help\"",
            "  migration: \"migration\"",
            "  reload: \"reload\"",
            "  search: \"search\"",
            "  search-strict: \"-strict\"",
            "  search-shulker: \"-seeinsideshulker\"",
            "messages:",
            "  help:",
            "    - \"\"",
            "    - \"&7 &8» &e/aec &7help &8- &fShows this message\"",
            "    - \"&7 &8» &e/aec &7reload &8- &fReloads the config\"",
            "    - \"\"",
            "  usage:",
            "    unknow-player: \"&8» &7This player has not been found in the database!\"",
            "  database-not-loaded: \"&8» &7Database is configured wrong.\"",
            "  blacklist: \"&8» &7You can't put this item in the enderchest.\"",
            "  reload: \"&8» &7Succesfully reloaded the plugin.\"",
            "  migration:",
            "    success: \"&8» &7Succesfully migrated files\"",
            "    known-errors:",
            "      unknow: \"&8» &7The database format you typed &f{arg} &7has not been found!\"",
            "  permission:",
            "    cant-see-others: \"&8» &7You can't open enderchests that aren't yours.\"",
            "");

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
    public void shippedLangFilesAreComplete() throws IOException {
        for (String locale : new String[]{"en", "pl"}) {
            String shipped = read("src/main/resources/lang/" + locale + ".yml");
            assertEquals("lang/" + locale + ".yml is missing keys that LangMigrator would add",
                    shipped, LangMigrator.migrateContent(shipped, locale));
        }
    }

    @Test
    public void legacyLangFileReceivesEveryV14Key() {
        String migrated = LangMigrator.migrateContent(LEGACY_EN, "en");

        assertFalse("nothing was migrated", migrated.equals(LEGACY_EN));
        assertTrue("messages.protect missing", LangMigrator.hasKeyInSection(migrated, "messages:", "protect:"));
        assertTrue("messages.clear missing", LangMigrator.hasKeyInSection(migrated, "messages:", "clear:"));
        assertTrue("messages.reload-warnings missing",
                LangMigrator.hasKeyInSection(migrated, "messages:", "reload-warnings:"));
        assertTrue("type-only-from missing", migrated.contains("      type-only-from:"));

        YamlConfiguration yaml = parse(migrated, "migrated en.yml");
        assertEquals("&8» &7You can't walk while having an enderchest open.",
                yaml.getString("messages.protect.disable-walking"));
        assertTrue(yaml.isSet("messages.clear.success"));
        assertTrue(yaml.isSet("messages.clear.only-console"));
        assertTrue(yaml.isString("messages.reload-warnings"));

        List<String> help = yaml.getStringList("messages.help");
        assertTrue("help does not list the clear command",
                help.stream().anyMatch(line -> line.contains("/aec") && line.contains("clear")));
        // previously existing entries must survive
        assertTrue(help.stream().anyMatch(line -> line.contains("/aec") && line.contains("reload")));
        assertEquals("reload", yaml.getString("commands.reload"));
    }

    @Test
    public void migrationIsIdempotent() {
        String once = LangMigrator.migrateContent(LEGACY_EN, "en");
        assertEquals("second migration changed the language file again",
                once, LangMigrator.migrateContent(once, "en"));
    }

    @Test
    public void helpEntryUsesRenamedClearCommand() {
        String legacy = LEGACY_EN.replace("  reload: \"reload\"",
                "  reload: \"reload\"\n  clear: \"wyczysc\"");
        String migrated = LangMigrator.migrateContent(legacy, "en");

        List<String> help = parse(migrated, "migrated en.yml").getStringList("messages.help");
        assertTrue("help does not use the renamed clear command",
                help.stream().anyMatch(line -> line.contains("/aec") && line.contains("wyczysc")));
    }
}
