package com.xreatlabs.xdiscordultimate.modules.announcements;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AnnouncementRolesTest {

    private static List<String> roles(String yaml) throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString(yaml);
        return AnnouncementModule.allowedRoles(config);
    }

    @Test
    void theSettingFromBefore15StillCounts() throws Exception {
        List<String> defaults = List.of("admin", "moderator", "staff");
        String old = "announcements:\n  allowed-roles: [owner]\n";
        assertEquals(defaults, roles(""));
        assertEquals(List.of("owner"), roles(old));
        assertEquals(List.of("owner"), roles(old + "features:\n  announcements:\n    allowed-roles: [admin, moderator, staff]\n"));
        assertEquals(List.of("helper"), roles(old + "features:\n  announcements:\n    allowed-roles: [helper]\n"));
        assertEquals(List.of(), roles("features:\n  announcements:\n    allowed-roles: []\n"));
    }
}
