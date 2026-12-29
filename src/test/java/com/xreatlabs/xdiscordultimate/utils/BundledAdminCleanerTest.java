package com.xreatlabs.xdiscordultimate.utils;

import com.xreatlabs.xdiscordultimate.XDiscordUltimate;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class BundledAdminCleanerTest {

    private static final String ID = BundledAdminCleaner.BUNDLED_ADMIN_ID;

    private static List<String> admins(String yaml) throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString(yaml);
        assertTrue(config.isList("adminIDs"), "adminIDs must stay a list:\n" + yaml);
        assertEquals(true, config.get("general.debug"));
        return config.getStringList("adminIDs");
    }

    @Test
    void removesOnlyTheBundledIdAndKeepsComments() throws Exception {
        String original = "# My comment\nadminIDs:\n  - \"" + ID + "\"\n  - \"111\" # me\n\ngeneral:\n  debug: true\n";
        String cleaned = BundledAdminCleaner.removeFromText(original);
        assertEquals(List.of("111"), admins(cleaned));
        assertTrue(cleaned.contains("# My comment") && cleaned.contains("# me"));

        String last = "adminIDs:\n  - \"111\"\n  - '" + ID + "'\ngeneral:\n  debug: true\n";
        assertEquals(List.of("111"), admins(BundledAdminCleaner.removeFromText(last)));

        String commentBetween = "adminIDs:\n  - " + ID + "\n  # me\n\n  - '111'\ngeneral:\n  debug: true\n";
        assertEquals(List.of("111"), admins(BundledAdminCleaner.removeFromText(commentBetween)));
    }

    @Test
    void leavesAnEmptyListWhenItWasTheOnlyAdmin() throws Exception {
        for (String newline : new String[]{"\n", "\r\n"}) {
            String original = String.join(newline, "adminIDs:", "  - \"" + ID + "\"", "", "general:", "  debug: true", "");
            assertEquals(List.of(), admins(BundledAdminCleaner.removeFromText(original)));
        }
    }

    @Test
    void cleansTheConfigFileAndMemory(@TempDir Path folder) throws Exception {
        File file = folder.resolve("config.yml").toFile();
        // Inline lists cannot be edited line by line and go through the YAML fallback
        for (String list : new String[]{"\n  - \"" + ID + "\"", " [\"" + ID + "\"]"}) {
            Files.deleteIfExists(folder.resolve(BundledAdminCleaner.DONE_FILE));
            Files.writeString(file.toPath(), "adminIDs:" + list + "\ngeneral:\n  debug: true\n");
            YamlConfiguration config = YamlConfiguration.loadConfiguration(file);

            XDiscordUltimate plugin = mock(XDiscordUltimate.class);
            when(plugin.getDataFolder()).thenReturn(folder.toFile());
            when(plugin.getLogger()).thenReturn(Logger.getLogger("test"));
            when(plugin.getConfig()).thenReturn(config);
            doAnswer(call -> {
                config.load(file);
                return null;
            }).when(plugin).reloadConfig();
            doAnswer(call -> {
                config.save(file);
                return null;
            }).when(plugin).saveConfig();

            BundledAdminCleaner.clean(plugin);
            assertEquals(List.of(), config.getStringList("adminIDs"));
            assertEquals(List.of(), admins(Files.readString(file.toPath())));

            // The owner of the account adds it back on purpose
            config.set("adminIDs", List.of(ID));
            config.save(file);
            BundledAdminCleaner.clean(plugin);
            assertEquals(List.of(ID), config.getStringList("adminIDs"));
            assertEquals(List.of(ID), admins(Files.readString(file.toPath())));
        }
    }

    @Test
    void shippedConfigHasNoAdmins() throws Exception {
        try (InputStreamReader reader = new InputStreamReader(
                getClass().getResourceAsStream("/config.yml"), StandardCharsets.UTF_8)) {
            YamlConfiguration config = YamlConfiguration.loadConfiguration(reader);
            assertTrue(config.isList("adminIDs"));
            assertEquals(List.of(), config.getStringList("adminIDs"));
            // Every default filter entry must compile
            new ChatFilter(config.getStringList("features.moderation.filter-words"), entry -> fail(entry));
        }
    }

    @Test
    void leavesTheSameIdInOtherListsAlone() throws Exception {
        String other = "other:\n  - \"" + ID + "\"\n";
        String cleaned = BundledAdminCleaner.removeFromText(
            other + "adminIDs:\n- \"" + ID + "\"\n- \"111\"\ngeneral:\n  debug: true\n" + other.replace("other", "last"));
        assertEquals(List.of("111"), admins(cleaned));
        assertTrue(cleaned.startsWith(other) && cleaned.endsWith(other.replace("other", "last")));
    }

    @Test
    void triesAgainWhenTheConfigCouldNotBeSaved(@TempDir Path folder) throws Exception {
        // A folder in place of the file makes every read and write fail, also for root
        Files.createDirectory(folder.resolve("config.yml"));
        YamlConfiguration config = new YamlConfiguration();
        config.set("adminIDs", List.of(ID));
        XDiscordUltimate plugin = mock(XDiscordUltimate.class);
        when(plugin.getDataFolder()).thenReturn(folder.toFile());
        when(plugin.getLogger()).thenReturn(Logger.getLogger("test"));
        when(plugin.getConfig()).thenReturn(config);

        BundledAdminCleaner.clean(plugin);

        assertEquals(List.of(), config.getStringList("adminIDs"));
        assertFalse(Files.exists(folder.resolve(BundledAdminCleaner.DONE_FILE)));
    }
}
