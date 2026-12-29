package com.xreatlabs.xdiscordultimate.utils;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ConfigUpdaterTest {

    private static String shipped() throws Exception {
        try (java.io.InputStream in = ConfigUpdaterTest.class.getResourceAsStream("/config.yml")) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static YamlConfiguration yaml(String text) throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(text);
        return yaml;
    }

    @Test
    void addsMissingOptionsWithTheirCommentsAndKeepsTheRest() throws Exception {
        String user = "# mine\r\na:\r\n    x: 5 # five\r\n    list:\r\n    - one: 1\r\n      two: 2\r\nz: 'old'\r\n";
        String defaults = "a:\n  x: 1\n  # about y\n  y: |-\n    first: no\n\n    second\n  list: []\nb:\n  c: true\nz: new\n";
        List<String> added = new ArrayList<>();
        String result = ConfigUpdater.addMissing(user, defaults, added);
        assertEquals(List.of("a.y", "b"), added);
        assertTrue(result.startsWith("# mine\r\na:\r\n    x: 5 # five\r\n    # about y\r\n    y: |-\r\n"), result);
        YamlConfiguration yaml = yaml(result);
        assertEquals("first: no\n\nsecond", yaml.getString("a.y"));
        assertEquals(5, yaml.getInt("a.x"));
        assertEquals(1, yaml.getMapList("a.list").size());
        assertTrue(yaml.getBoolean("b.c"));
        assertEquals("old", yaml.getString("z"));
    }

    @Test
    void currentDefaultConfigNeedsNothing() throws Exception {
        List<String> added = new ArrayList<>();
        assertEquals(shipped(), ConfigUpdater.addMissing(shipped(), shipped(), added));
        assertTrue(added.isEmpty(), added.toString());
    }

    @Test
    void everyOptionCanBeAddedBack() throws Exception {
        List<String> added = new ArrayList<>();
        String result = ConfigUpdater.addMissing("config-version: 1\nfeatures:\n  tickets:\n    enabled: true\n", shipped(), added);
        YamlConfiguration expected = yaml(shipped());
        YamlConfiguration actual = yaml(result);
        expected.set("features.tickets.enabled", true);
        for (String key : expected.getKeys(true)) {
            if (!expected.isConfigurationSection(key)) assertEquals(expected.get(key), actual.get(key), key);
        }
    }

    @Test
    void modulesMissingFromAnOldConfigStayOff() throws Exception {
        String old = "features:\n  tickets:\n    max-open-tickets: 9\n  moderation:\n    enabled: false\n";
        YamlConfiguration result = yaml(ConfigUpdater.addMissing(old, shipped(), new ArrayList<>()));
        assertFalse(result.getBoolean("features.tickets.enabled"));
        assertFalse(result.getBoolean("features.leaderboard.enabled"));
        assertFalse(result.getBoolean("features.chat-bridge.enabled", true));
        assertTrue(result.getBoolean("discord.intents.presences"));
        assertFalse(result.getBoolean("features.moderation.enabled"));
        assertFalse(result.getBoolean("integrations.vault-reward.enabled"));
        assertEquals(9, result.getInt("features.tickets.max-open-tickets"));
    }

    @Test
    void sectionsWithTheUsersOwnKeysAreLeftAlone() throws Exception {
        String user = "config-version: 1\nfeatures:\n  role-menus:\n    enabled: true\n    panels:\n      games:\n        channel: roles\n  announcements:\n    scheduled: {}\n";
        YamlConfiguration result = yaml(ConfigUpdater.addMissing(user, shipped(), new ArrayList<>()));
        assertEquals(java.util.Set.of("games"), result.getConfigurationSection("features.role-menus.panels").getKeys(false));
    }

    @Test
    void aBrokenFileIsNotTouched() {
        assertThrows(Exception.class, () -> ConfigUpdater.addMissing("a: [1\nb: 2", shipped(), new ArrayList<>()));
    }
}
