package com.xreatlabs.xdiscordultimate.modules.announcements;

import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AnnouncementTest {

    // 2026-12-28 is a Monday
    private static boolean matches(String text, int day, int hour, int minute) {
        return AnnouncementTime.parse(text).matches(LocalDateTime.of(2026, 12, day, hour, minute, 30));
    }

    @Test
    void readsTimes() {
        assertTrue(matches("18:00", 29, 18, 0));
        assertFalse(matches("18:00", 29, 18, 1));
        assertTrue(matches("every day at 9:05", 27, 9, 5));
        assertTrue(matches("Mon, wednesday 12:30", 28, 12, 30));
        assertTrue(matches("mondays and wed 12:30", 30, 12, 30));
        assertFalse(matches("mon,wed 12:30", 29, 12, 30));
        assertTrue(matches("weekdays 8:00", 28, 8, 0));
        assertFalse(matches("weekdays 8:00", 27, 8, 0));
        assertTrue(matches("weekend 8:00", 27, 8, 0));
        for (String wrong : List.of("", "18", "25:00", "18:60", "someday 18:00", "t 18:00", "18:00 mon", "6:00pm")) {
            assertNull(AnnouncementTime.parse(wrong), wrong);
        }
    }

    @Test
    void rotatesMessages() throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString("order: rotate\nmessages: [a, b]\ntimes: ['18:00', nonsense]");
        Announcement announcement = Announcement.load("x", config, "#FFFFFF");
        assertEquals(List.of("a"), announcement.nextMessages());
        assertEquals(List.of("b"), announcement.nextMessages());
        assertEquals(List.of("a"), announcement.nextMessages());
        assertEquals(0, announcement.interval);
        assertEquals(List.of("nonsense"), announcement.invalidTimes);
    }

    @Test
    void oldEntriesKeepWorking() throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString("messages: [a, b]");
        Announcement announcement = Announcement.load("x", config, "#FFFFFF");
        assertEquals(List.of("a", "b"), announcement.nextMessages());
        assertEquals(300, announcement.interval);
    }
}
