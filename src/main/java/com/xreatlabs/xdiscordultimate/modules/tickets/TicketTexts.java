package com.xreatlabs.xdiscordultimate.modules.tickets;

import com.xreatlabs.xdiscordultimate.utils.EmbedTemplate;
import com.xreatlabs.xdiscordultimate.utils.EmbedUtils;
import net.dv8tion.jda.api.EmbedBuilder;
import org.bukkit.configuration.ConfigurationSection;

import java.awt.Color;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The texts of the ticket system in Discord, from features.tickets.messages in config.yml. */
class TicketTexts {

    private static final Pattern PLACEHOLDER = Pattern.compile("%[a-z0-9_]+%");

    private final TicketModule module;
    private ConfigurationSection config;

    TicketTexts(TicketModule module) {
        this.module = module;
    }

    void load(ConfigurationSection config) {
        this.config = config;
    }

    EmbedBuilder success(String key, String... values) {
        return embed(key, EmbedUtils.SUCCESS, values(values));
    }

    EmbedBuilder error(String key, String... values) {
        return embed(key, EmbedUtils.ERROR, values(values));
    }

    EmbedBuilder warning(String key, String... values) {
        return embed(key, EmbedUtils.WARNING, values(values));
    }

    EmbedBuilder info(String key, String... values) {
        return embed(key, EmbedUtils.INFO, values(values));
    }

    /** @param color used when config.yml has no color for this message */
    EmbedBuilder embed(String key, Color color, Map<String, String> values) {
        return embed(key, read(key), color, values);
    }

    EmbedTemplate read(String key) {
        return EmbedTemplate.read(config, "messages." + key + ".", null);
    }

    EmbedBuilder embed(String key, EmbedTemplate template, Color color, Map<String, String> values) {
        EmbedTemplate filled = template.map(text -> fillLines(text, values));
        EmbedBuilder embed = filled.build(module.parseColor(filled.get("color"), color));
        // Discord refuses an embed without any text
        if (embed.isEmpty()) embed.setDescription(key);
        EmbedTemplate.fit(embed);
        return embed;
    }

    /** Only the description, for places that show no embeds. */
    String text(String key, String... values) {
        return fillLines(read(key).get("description"), values(values));
    }

    /** Placeholder, value, placeholder, value ... */
    static Map<String, String> values(String... values) {
        Map<String, String> map = new HashMap<>();
        for (int i = 0; i + 1 < values.length; i += 2) map.put(values[i], values[i + 1]);
        return map;
    }

    /** Like fill, but a line whose placeholders are all empty is left out, such as a line for a missing reason. */
    static String fillLines(String template, Map<String, String> values) {
        StringBuilder result = new StringBuilder();
        boolean first = true;
        for (String line : template.split("\n", -1)) {
            boolean known = false;
            boolean filled = false;
            Matcher matcher = PLACEHOLDER.matcher(line);
            while (matcher.find()) {
                if (!values.containsKey(matcher.group())) continue;
                known = true;
                String value = values.get(matcher.group());
                if (value != null && !value.isEmpty()) filled = true;
            }
            if (known && !filled) continue;
            if (!first) result.append('\n');
            result.append(EmbedTemplate.fill(line, values));
            first = false;
        }
        return result.toString();
    }
}
