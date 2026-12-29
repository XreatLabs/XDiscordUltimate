package com.xreatlabs.xdiscordultimate.utils;

import com.xreatlabs.xdiscordultimate.XDiscordUltimate;
import net.dv8tion.jda.api.EmbedBuilder;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.ConfigurationSection;

import java.awt.Color;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The look of an embed as it is written in config.yml, still with its placeholders. */
public class EmbedTemplate {

    private static final String[] KEYS = {"content", "title", "url", "description", "color", "author", "author-icon",
        "author-url", "image", "thumbnail", "footer", "footer-icon"};

    private static final Pattern PLACEHOLDER = Pattern.compile("%[a-z0-9_-]+%");

    private final Map<String, String> texts = new HashMap<>();
    private final List<Field> fields = new ArrayList<>();
    private boolean timestamp = true;

    private static final class Field {
        final String name;
        final String value;
        final boolean inline;

        Field(String name, String value, boolean inline) {
            this.name = name;
            this.value = value;
            this.inline = inline;
        }
    }

    /**
     * @param prefix path of the embed inside the section, with a dot at the end, or empty
     * @param fallback used for everything that is not set, or null
     */
    public static EmbedTemplate read(ConfigurationSection section, String prefix, EmbedTemplate fallback) {
        EmbedTemplate embed = new EmbedTemplate();
        for (String key : KEYS) {
            String text = section.getString(prefix + key);
            embed.texts.put(key, text != null ? text : fallback != null ? fallback.get(key) : "");
        }
        embed.timestamp = section.getBoolean(prefix + "timestamp", fallback == null || fallback.timestamp);
        if (section.isList(prefix + "fields") || fallback == null) {
            for (Map<?, ?> field : section.getMapList(prefix + "fields")) {
                embed.fields.add(new Field(text(field.get("name")), text(field.get("value")), Boolean.TRUE.equals(field.get("inline"))));
            }
        } else {
            embed.fields.addAll(fallback.fields);
        }
        return embed;
    }

    private static String text(Object value) {
        return value == null ? "" : value.toString();
    }

    public String get(String key) {
        return texts.getOrDefault(key, "");
    }

    /** Set a text, unless it is empty. */
    public void override(String key, String text) {
        if (text != null && !text.isEmpty()) texts.put(key, text);
    }

    /** The same embed with every text changed. */
    public EmbedTemplate map(UnaryOperator<String> change) {
        EmbedTemplate changed = new EmbedTemplate();
        texts.forEach((key, text) -> changed.texts.put(key, change.apply(text)));
        for (Field field : fields) changed.fields.add(new Field(change.apply(field.name), change.apply(field.value), field.inline));
        changed.timestamp = timestamp;
        return changed;
    }

    /** Build the embed. The placeholders must be filled in already. Texts Discord would refuse are shortened. */
    public EmbedBuilder build(Color color) {
        EmbedBuilder embed = new EmbedBuilder().setColor(color);
        embed.setTitle(cut("title", 256));
        embed.setDescription(cut("description", 4096));
        ifValid(() -> {
            if (cut("title", 256) != null && !get("url").isEmpty()) embed.setTitle(cut("title", 256), get("url"));
        });
        if (cut("author", 256) != null) {
            embed.setAuthor(cut("author", 256));
            ifValid(() -> embed.setAuthor(cut("author", 256), emptyToNull(get("author-url")), emptyToNull(get("author-icon"))));
        }
        if (cut("footer", 2048) != null) {
            embed.setFooter(cut("footer", 2048));
            ifValid(() -> embed.setFooter(cut("footer", 2048), emptyToNull(get("footer-icon"))));
        }
        ifValid(() -> embed.setImage(emptyToNull(get("image"))));
        ifValid(() -> embed.setThumbnail(emptyToNull(get("thumbnail"))));
        for (Field field : fields) {
            if (embed.getFields().size() >= 25) break;
            if (field.name.isBlank() || field.value.isBlank()) continue;
            embed.addField(limit(field.name, 256), limit(field.value, 1024), field.inline);
        }
        if (timestamp) embed.setTimestamp(Instant.now());
        return embed;
    }

    /** Discord allows 6000 characters in an embed, so the description gives way to the other parts. */
    public static void fit(EmbedBuilder embed) {
        int excess = embed.length() - 6000;
        if (excess <= 0) return;
        String description = embed.getDescriptionBuilder().toString();
        embed.setDescription(description.length() > excess + 3 ? limit(description, description.length() - excess) : null);
    }

    private String cut(String key, int length) {
        String text = get(key);
        return text.isBlank() ? null : limit(text, length);
    }

    private static String emptyToNull(String text) {
        return text.isBlank() ? null : text;
    }

    /** A broken link must not stop the message. */
    private static void ifValid(Runnable part) {
        try {
            part.run();
        } catch (IllegalArgumentException ignored) {
        }
    }

    public static String limit(String text, int length) {
        return text != null && text.length() > length ? text.substring(0, length - 3) + "..." : text;
    }

    /** Fill in placeholders in one go, so a value that looks like a placeholder stays as it is. */
    public static String fill(String template, Map<String, String> values) {
        return fill(template, key -> values.containsKey(key) ? String.valueOf(values.get(key) == null ? "" : values.get(key)) : null);
    }

    /** @param values gives the value of a placeholder such as %player%, or null when it does not know it */
    public static String fill(String template, UnaryOperator<String> values) {
        if (template == null) return "";
        return PLACEHOLDER.matcher(template).replaceAll(match -> {
            String value = values.apply(match.group());
            return Matcher.quoteReplacement(value == null ? match.group() : value);
        });
    }

    /** Everything that is written in the embed. */
    public List<String> texts() {
        List<String> all = new ArrayList<>();
        map(text -> {
            all.add(text);
            return text;
        });
        return all;
    }

    /**
     * Fill in the placeholders of PlaceholderAPI, without the colors of Minecraft.
     *
     * @param player whose values are shown, or null for the values of the server
     */
    public EmbedTemplate fillServerPlaceholders(XDiscordUltimate plugin, OfflinePlayer player) {
        Iterator<String> filled = ServerPlaceholders.fill(plugin, player, texts()).iterator();
        return map(text -> {
            String result = filled.next();
            return result.equals(text) ? text : ServerPlaceholders.withoutColors(result);
        });
    }
}
