package com.xreatlabs.xdiscordultimate.modules.moderation;

import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Muted players with the time each mute ends. Discord sends no event when a timeout runs out,
 * so the plugin has to track the end itself.
 */
final class MuteList {

    static final long PERMANENT = 0L;

    private final Map<UUID, Long> mutes = new ConcurrentHashMap<>();

    /**
     * Add or change a mute. Returns true if something changed.
     */
    boolean mute(UUID player, long expiresAt) {
        Long previous = mutes.put(player, expiresAt);
        return previous == null || previous != expiresAt;
    }

    boolean unmute(UUID player) {
        return mutes.remove(player) != null;
    }

    boolean isMuted(UUID player, long now) {
        Long expiresAt = mutes.get(player);
        return expiresAt != null && (expiresAt == PERMANENT || expiresAt > now);
    }

    /**
     * Remove mutes that have ended and return their players.
     */
    List<UUID> removeExpired(long now) {
        List<UUID> expired = new ArrayList<>();
        for (Map.Entry<UUID, Long> entry : mutes.entrySet()) {
            if (entry.getValue() != PERMANENT && entry.getValue() <= now
                && mutes.remove(entry.getKey(), entry.getValue())) {
                expired.add(entry.getKey());
            }
        }
        return expired;
    }

    void load(YamlConfiguration data) {
        mutes.clear();
        // Versions before 1.3.1 stored a plain list without end times
        for (String id : data.getStringList("muted")) {
            put(id, PERMANENT);
        }
        ConfigurationSection section = data.getConfigurationSection("mutes");
        if (section != null) {
            for (String id : section.getKeys(false)) {
                // A damaged entry must not turn into a permanent mute
                if ((section.isLong(id) || section.isInt(id)) && section.getLong(id) >= 0) {
                    put(id, section.getLong(id));
                }
            }
        }
    }

    YamlConfiguration save() {
        YamlConfiguration data = new YamlConfiguration();
        mutes.forEach((player, expiresAt) -> data.set("mutes." + player, expiresAt));
        return data;
    }

    private void put(String id, long expiresAt) {
        try {
            mutes.put(UUID.fromString(id), expiresAt);
        } catch (IllegalArgumentException ignored) {
        }
    }
}
