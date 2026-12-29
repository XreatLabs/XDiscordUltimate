package com.xreatlabs.xdiscordultimate.utils;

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
}
