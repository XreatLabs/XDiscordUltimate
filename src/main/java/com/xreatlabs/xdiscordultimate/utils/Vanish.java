package com.xreatlabs.xdiscordultimate.utils;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.metadata.MetadataValue;

import java.util.ArrayList;
import java.util.List;

/**
 * Hides vanished staff from everything that is shown on Discord. EssentialsX, SuperVanish,
 * PremiumVanish, VanishNoPacket and most others mark vanished players with "vanished" metadata.
 */
public final class Vanish {

    private Vanish() {
    }

    public static boolean isVanished(Player player) {
        for (MetadataValue value : player.getMetadata("vanished")) {
            if (value.asBoolean()) return true;
        }
        return false;
    }

    /** Online players who are not vanished. */
    public static List<Player> visiblePlayers() {
        List<Player> visible = new ArrayList<>();
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (!isVanished(player)) visible.add(player);
        }
        return visible;
    }
}
