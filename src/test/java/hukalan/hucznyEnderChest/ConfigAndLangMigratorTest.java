package hukalan.hucznyEnderChest;

import hukalan.hucznyEnderChest.config.ConfigMigrator;
import hukalan.hucznyEnderChest.config.LangMigrator;
import org.bukkit.plugin.Plugin;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.*;

public class ConfigAndLangMigratorTest {

    @Rule
    public TemporaryFolder tempFolder = new TemporaryFolder();

    private File dataFolder;
    private Plugin plugin;

    @Before
    public void setUp() {
        BukkitTestHarness.ensureInstalled();
        dataFolder = tempFolder.getRoot();
        plugin = BukkitTestHarness.createPluginProxy(dataFolder);
    }

    @Test
    public void migratesUnknownConfigAndPreservesCommentsWithBackup() throws Exception {
        String oldConfig =
                "# Protect settings comment\n" +
                "protect:\n" +
                "  switch-cooldown: 250\n" +
                "settings:\n" +
                "  listen-to-block: true\n" +
                "  # Language comment\n" +
                "  lang: \"en.yml\"\n";
        File cfg = new File(dataFolder, "config.yml");
        Files.writeString(cfg.toPath(), oldConfig, StandardCharsets.UTF_8);

        plugin.saveResource("database.yml", false);
        plugin.saveResource("sounds.yml", false);

        new ConfigMigrator(plugin).migrate();

        String migrated = Files.readString(cfg.toPath(), StandardCharsets.UTF_8);
        assertTrue(migrated.startsWith("version: 1.2"));
        assertTrue(migrated.contains("# Protect settings comment"));
        assertTrue(migrated.contains("# Language comment"));
        assertTrue(migrated.contains("update-checker:"));
        assertTrue(migrated.contains("check-startup: true"));
        assertTrue(migrated.contains("notify: true"));

        File backupDir = new File(dataFolder, "backups/unknown");
        assertTrue(backupDir.isDirectory());
        assertTrue(new File(backupDir, "config.yml").exists());
        assertTrue(new File(backupDir, "database.yml").exists());
        assertTrue(new File(backupDir, "sounds.yml").exists());
        assertEquals(oldConfig, Files.readString(new File(backupDir, "config.yml").toPath(), StandardCharsets.UTF_8));
    }

    @Test
    public void doesNotMigrateConfigAlreadyAtVersion12() throws Exception {
        String currentConfig = "version: 1.2 # keep\nsettings:\n  lang: \"en.yml\"\n  update-checker:\n    check-startup: false\n";
        File cfg = new File(dataFolder, "config.yml");
        Files.writeString(cfg.toPath(), currentConfig, StandardCharsets.UTF_8);

        new ConfigMigrator(plugin).migrate();

        assertEquals(currentConfig, Files.readString(cfg.toPath(), StandardCharsets.UTF_8));
        assertFalse(new File(dataFolder, "backups").exists());
    }

    @Test
    public void langMigratorInsertsUpdateOnlyUnderMessagesAndUpgradesPlainLinks() throws Exception {
        String oldLang =
                "commands:\n" +
                "  bypass: \"-unlock\"\n" +
                "  help: \"help\"\n" +
                "  migration: \"migration\"\n" +
                "  reload: \"reload\"\n" +
                "messages:\n" +
                "  help:\n" +
                "    - \"line\"\n" +
                "  migration:\n" +
                "    success: \"ok\"\n";

        File langDir = new File(dataFolder, "lang");
        langDir.mkdirs();
        File enFile = new File(langDir, "en.yml");
        Files.writeString(enFile.toPath(), oldLang, StandardCharsets.UTF_8);

        new LangMigrator(plugin).migrate();
        String afterFirst = Files.readString(enFile.toPath(), StandardCharsets.UTF_8);

        // Must NOT inject update under commands:
        String commandsSection = afterFirst.substring(0, afterFirst.indexOf("messages:"));
        assertFalse("update: must not appear in commands section", commandsSection.contains("update:"));

        // Must inject update under messages: with clickable markdown links
        String messagesSection = afterFirst.substring(afterFirst.indexOf("messages:"));
        assertTrue(messagesSection.contains("  update:"));
        assertTrue(messagesSection.contains("[&aModrinth](https://modrinth.com/plugin/hucznyenderchest/version/{new})"));
        assertTrue(messagesSection.contains("[&fGitHub](https://github.com/hxnrys/HucznyEnderChest/releases/tag/{new})"));

        // Also test upgrading old non-clickable v1.2-dev lang file
        String plainDevLang =
                "commands:\n" +
                "  migration: \"migracja\"\n" +
                "messages:\n" +
                "  update:\n" +
                "    - \"&8» &7W przeciwnym razie zainstaluj nową wersję &8(&a{new}&8) &7z &aModrinth &7lub &fGitHub &7zamiast używać starej! &8(&c{old}&8)\"\n" +
                "  migration:\n" +
                "    success: \"ok\"\n";
        File plFile = new File(langDir, "pl.yml");
        Files.writeString(plFile.toPath(), plainDevLang, StandardCharsets.UTF_8);

        new LangMigrator(plugin).migrate();
        String upgradedPl = Files.readString(plFile.toPath(), StandardCharsets.UTF_8);
        assertTrue(upgradedPl.contains("[&aModrinth](https://modrinth.com/plugin/hucznyenderchest/version/{new})"));
        assertTrue(upgradedPl.contains("[&fGitHub](https://github.com/hxnrys/HucznyEnderChest/releases/tag/{new})"));
    }
}
