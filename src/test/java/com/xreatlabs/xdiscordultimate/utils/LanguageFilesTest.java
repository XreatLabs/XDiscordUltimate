package com.xreatlabs.xdiscordultimate.utils;

import java.util.regex.Pattern;
import java.util.regex.Matcher;
import java.util.TreeSet;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class LanguageFilesTest {

    @Test
    void everyLanguageHasEveryMessage() throws Exception {
        File folder = new File("src/main/resources/lang");
        YamlConfiguration english = new YamlConfiguration();
        english.load(new File(folder, "messages_en_US.yml"));
        List<String> missing = new ArrayList<>();
        File[] files = folder.listFiles((dir, name) -> name.startsWith("messages_"));
        assertEquals(20, files.length);
        for (File file : files) {
            YamlConfiguration language = new YamlConfiguration();
            language.load(file);
            for (String key : english.getKeys(true)) {
                if (!language.contains(key)) missing.add(file.getName() + ": " + key);
            }
        }
        assertEquals(List.of(), missing);
    }

    /** A placeholder that only one language has is shown as text, or missing in the others. */
    @Test
    void everyLanguageHasTheSamePlaceholdersAndCleanFormatting() throws Exception {
        File folder = new File("src/main/resources/lang");
        YamlConfiguration english = new YamlConfiguration();
        english.load(new File(folder, "messages_en_US.yml"));
        List<String> problems = new ArrayList<>();
        for (File file : folder.listFiles((dir, name) -> name.startsWith("messages_"))) {
            YamlConfiguration language = new YamlConfiguration();
            language.load(file);
            for (String key : language.getKeys(true)) {
                if (language.isConfigurationSection(key)) continue;
                String name = file.getName() + ": " + key;
                String text = text(language, key);
                if (!english.contains(key)) {
                    problems.add(name + " is not used");
                } else if (!placeholders(text).equals(placeholders(text(english, key)))) {
                    problems.add(name + " has other placeholders: " + text);
                }
                String shown = ColorUtils.parse(text).replaceAll("(?i)§[0-9a-fk-orx]", "");
                if (shown.matches("(?s).*(</?(gradient|rainbow|bold|b|i|u|#)\\b|&[0-9a-fk-or#]).*")) problems.add(name + " shows a code: " + shown);
                if (text.matches("(?s).*\\S &7[.,!?。].*")) problems.add(name + " has a space before a period");
            }
        }
        assertEquals(List.of(), problems);
    }

    private static String text(YamlConfiguration language, String key) {
        return language.isList(key) ? String.join("\n", language.getStringList(key)) : language.getString(key);
    }

    private static TreeSet<String> placeholders(String text) {
        TreeSet<String> found = new TreeSet<>();
        Matcher matcher = Pattern.compile("%\\w+%").matcher(text);
        while (matcher.find()) found.add(matcher.group());
        return found;
    }
}
