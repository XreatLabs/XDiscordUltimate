package com.xreatlabs.xdiscordultimate.modules.stats;

import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Statistic;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.EntityType;

import java.util.Locale;

/** One line of the stats. Its value is counted by the plugin, by Minecraft, or comes from PlaceholderAPI. */
class StatLine {

    final String id;
    final boolean builtIn;
    boolean enabled = true;
    String label;
    /** Placeholder text such as "%vault_eco_balance%", or null. */
    String placeholder;
    /** How the value is shown: number, time, distance, or null for the usual way. */
    String unit;
    String format = "%value%";
    /** The line in Minecraft, or null for the one in the language file. */
    String message;
    Boolean inline;
    boolean showRank = true;

    private Statistic statistic;
    private Material material;
    private EntityType entity;

    StatLine(String id, boolean builtIn, String label) {
        this.id = id;
        this.builtIn = builtIn;
        this.label = label;
    }

    /** Ids are written with - in the config and can be written with _ in placeholders. */
    static String id(String name) {
        return name.toLowerCase(Locale.ROOT).replace('_', '-').replaceAll("[^a-z0-9-]", "");
    }

    /** @throws IllegalArgumentException if it cannot work with these settings */
    void read(ConfigurationSection entry) {
        enabled = entry.getBoolean("enabled", true);
        label = entry.getString("label", label);
        format = entry.getString("format", format);
        message = entry.getString("message");
        if (entry.isSet("inline")) inline = entry.getBoolean("inline");
        showRank = entry.getBoolean("rank", true);
        unit = entry.getString("unit");

        String text = entry.getString("placeholder", "").trim();
        if (!text.isEmpty()) {
            if (text.toLowerCase(Locale.ROOT).replace('_', '-').contains("%xdiscord-stats-" + id + "%")) {
                throw new IllegalArgumentException("its placeholder shows the line itself");
            }
            placeholder = text.contains("%") ? text : "%" + text + "%";
            return;
        }
        String name = entry.getString("statistic", "").trim();
        if (!name.isEmpty()) {
            readStatistic(name, entry);
        } else if (!builtIn) {
            throw new IllegalArgumentException("it needs a placeholder or a statistic");
        }
    }

    private void readStatistic(String name, ConfigurationSection entry) {
        try {
            statistic = Statistic.valueOf(name.toUpperCase(Locale.ROOT).replaceFirst("^MINECRAFT:", ""));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("there is no statistic '" + name + "'");
        }
        if (statistic.getType() == Statistic.Type.ENTITY) {
            try {
                entity = EntityType.valueOf(entry.getString("entity", "").trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException(statistic + " needs an 'entity', such as ZOMBIE");
            }
        } else if (statistic.getType() != Statistic.Type.UNTYPED) {
            material = Material.matchMaterial(entry.getString("material", "").trim());
            if (material == null) throw new IllegalArgumentException(statistic + " needs a 'material', such as DIAMOND_ORE");
        }
    }

    /** Whether the value is a number the plugin knows of every player, so that there can be ranks and top lists. */
    boolean isCounted() {
        return placeholder == null;
    }

    boolean hasStatistic() {
        return statistic != null;
    }

    long count(OfflinePlayer player) {
        try {
            return entity != null ? player.getStatistic(statistic, entity)
                : material != null ? player.getStatistic(statistic, material) : player.getStatistic(statistic);
        } catch (RuntimeException e) { // Not every item has every statistic
            return 0;
        }
    }
}
