package com.xreatlabs.xdiscordultimate.modules.tickets;

import net.dv8tion.jda.api.interactions.components.text.TextInput;
import net.dv8tion.jda.api.interactions.components.text.TextInputStyle;
import org.bukkit.configuration.ConfigurationSection;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** A question that is asked before a ticket is created. In config.yml it is a text, or a section with more settings. */
class TicketQuestion {

    private static final int MAX_QUESTIONS = 5; // in one popup of Discord

    final String question;
    private final String label;
    private final String placeholder;
    private final boolean required;
    private final boolean single;
    private final int min;
    private final int max;

    private TicketQuestion(String question, String label, String placeholder, boolean required, boolean single, int min, int max) {
        this.question = question;
        this.label = label;
        this.placeholder = placeholder;
        this.required = required;
        this.single = single;
        this.max = Math.max(1, Math.min(1000, max));
        this.min = Math.max(0, Math.min(this.max, min));
    }

    static List<TicketQuestion> read(ConfigurationSection type) {
        List<TicketQuestion> questions = new ArrayList<>();
        List<?> entries = type.getList("questions");
        if (entries == null) return questions;
        for (Object entry : entries) {
            if (entry == null || questions.size() >= MAX_QUESTIONS) continue;
            Map<?, ?> settings = entry instanceof Map ? (Map<?, ?>) entry : Map.of("question", entry);
            String question = text(settings, "question", text(settings, "label", "")).trim();
            if (question.isEmpty()) continue;
            questions.add(new TicketQuestion(question, text(settings, "label", (questions.size() + 1) + ". " + question),
                text(settings, "placeholder", question), Boolean.parseBoolean(text(settings, "required", "false")),
                "short".equalsIgnoreCase(text(settings, "style", "paragraph")),
                number(settings, "min-length", 0), number(settings, "max-length", 500)));
        }
        return questions;
    }

    private static String text(Map<?, ?> settings, String key, String fallback) {
        Object value = settings.get(key);
        return value == null ? fallback : value.toString();
    }

    private static int number(Map<?, ?> settings, String key, int fallback) {
        Object value = settings.get(key);
        return value instanceof Number ? ((Number) value).intValue() : fallback;
    }

    TextInput input(int index) {
        TextInput.Builder input = TextInput.create("q" + index, TicketModule.limit(label, TextInput.MAX_LABEL_LENGTH),
                single ? TextInputStyle.SHORT : TextInputStyle.PARAGRAPH)
            .setRequired(required)
            .setMaxLength(max);
        if (!placeholder.isBlank()) input.setPlaceholder(TicketModule.limit(placeholder, TextInput.MAX_PLACEHOLDER_LENGTH));
        if (min > 0) input.setMinLength(min);
        return input.build();
    }

    /** Whether an answer typed in Minecraft is too short. Discord checks this itself. */
    boolean tooShort(String answer) {
        return required && answer.trim().length() < min;
    }

    int minLength() {
        return min;
    }

    String shorten(String answer) {
        return answer.length() > max ? answer.substring(0, max) : answer;
    }
}
