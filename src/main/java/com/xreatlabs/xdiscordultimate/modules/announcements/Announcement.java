package com.xreatlabs.xdiscordultimate.modules.announcements;

import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** One entry of the scheduled section, or an announcement someone sends by hand. */
class Announcement {

    final String id;
    String title = "";
    List<String> messages = new ArrayList<>();
    /** all, rotate or random */
    String order = "all";
    int interval;
    final List<AnnouncementTime> times = new ArrayList<>();
    final List<String> timeTexts = new ArrayList<>();
    final List<String> invalidTimes = new ArrayList<>();
    boolean enabled = true;
    String permission;
    boolean sendToMinecraft = true;
    boolean sendToDiscord = true;
    String discordColor;
    String channel = "";
    /** Null uses the sound of the module. */
    String sound;
    /** Null uses the color of the module. */
    String bossBarColor;
    private int next;

    Announcement(String id) {
        this.id = id;
    }

    static Announcement load(String id, ConfigurationSection config, String defaultColor) {
        Announcement announcement = new Announcement(id);
        announcement.title = config.getString("title", "");
        announcement.messages = config.getStringList("messages");
        announcement.order = config.getString("order", "all");
        for (String text : config.getStringList("times")) {
            AnnouncementTime time = AnnouncementTime.parse(text);
            if (time == null) {
                announcement.invalidTimes.add(text);
            } else {
                announcement.times.add(time);
                announcement.timeTexts.add(text);
            }
        }
        // With set times, an interval is only used when it was written down
        announcement.interval = config.getInt("interval", config.contains("times") ? 0 : 300);
        announcement.enabled = config.getBoolean("enabled", true);
        announcement.permission = config.getString("permission", null);
        announcement.sendToMinecraft = config.getBoolean("minecraft", true);
        announcement.sendToDiscord = config.getBoolean("discord", true);
        announcement.discordColor = config.getString("discord-color", defaultColor);
        announcement.channel = config.getString("channel", "");
        announcement.sound = config.getString("sound", null);
        announcement.bossBarColor = config.getString("boss-bar-color", null);
        return announcement;
    }

    /** The lines to send this time. With "rotate" and "random" that is one of the messages. */
    synchronized List<String> nextMessages() {
        if (messages.size() < 2) return messages;
        if ("rotate".equalsIgnoreCase(order)) {
            return Collections.singletonList(messages.get(next++ % messages.size()));
        }
        if ("random".equalsIgnoreCase(order)) {
            return Collections.singletonList(messages.get(ThreadLocalRandom.current().nextInt(messages.size())));
        }
        return messages;
    }

    String scheduleText() {
        List<String> parts = new ArrayList<>(timeTexts);
        if (interval > 0) parts.add("every " + interval + "s");
        return parts.isEmpty() ? "not scheduled" : String.join(", ", parts);
    }
}
