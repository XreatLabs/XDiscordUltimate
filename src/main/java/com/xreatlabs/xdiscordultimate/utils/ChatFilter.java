package com.xreatlabs.xdiscordultimate.utils;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Blocked words for the chat filter. Plain entries match whole words and their common endings
 * ("fuck" also blocks "fucking"), "*" matches any part of a word, and entries starting with "regex:" are regular expressions.
 */
public final class ChatFilter {

    private static final String WORD_CHAR = "[\\p{L}\\p{N}]";

    private static final String ENDINGS = "(?:s|es|ed|er|ers|ing)?";

    private static final Pattern COLOR_CODE = Pattern.compile("[&§][0-9a-fk-orx]", Pattern.CASE_INSENSITIVE);

    private final List<Pattern> patterns = new ArrayList<>();

    public ChatFilter(List<String> entries, Consumer<String> onInvalid) {
        for (String entry : entries) {
            if (entry == null || entry.trim().isEmpty()) continue;
            try {
                patterns.add(compile(entry.trim()));
            } catch (PatternSyntaxException e) {
                onInvalid.accept(entry);
            }
        }
    }

    public boolean matches(String message) {
        // Color codes could otherwise split or hide a word
        String plain = COLOR_CODE.matcher(message).replaceAll("");
        for (Pattern pattern : patterns) {
            if (pattern.matcher(plain).find() || pattern.matcher(message).find()) return true;
        }
        return false;
    }

    private static Pattern compile(String entry) {
        int flags = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
        if (entry.startsWith("regex:")) {
            String regex = entry.substring("regex:".length());
            // An empty expression would match every message
            if (regex.trim().isEmpty()) throw new PatternSyntaxException("Empty expression", regex, -1);
            return Pattern.compile(regex, flags);
        }

        StringBuilder regex = new StringBuilder("(?<!").append(WORD_CHAR).append(')');
        for (String part : entry.split("(?<=\\*)|(?=\\*)")) {
            regex.append(part.equals("*") ? WORD_CHAR + "*" : Pattern.quote(part));
        }
        if (!entry.endsWith("*")) {
            regex.append(ENDINGS);
        }
        return Pattern.compile(regex.append("(?!").append(WORD_CHAR).append(')').toString(), flags);
    }
}
