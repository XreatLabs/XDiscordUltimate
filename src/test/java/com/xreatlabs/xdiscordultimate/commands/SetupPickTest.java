package com.xreatlabs.xdiscordultimate.commands;

import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SetupPickTest {

    @Test
    void picksByNumberNameOrId() {
        Map<String, String> options = new LinkedHashMap<>();
        options.put("111111111111111111", "general");
        options.put("222222222222222222", "minecraft-chat");
        assertEquals("222222222222222222", XDiscordSetupCommand.pick(options, "2"));
        assertEquals("222222222222222222", XDiscordSetupCommand.pick(options, "#Minecraft-Chat"));
        assertEquals("111111111111111111", XDiscordSetupCommand.pick(options, "111111111111111111"));
        assertNull(XDiscordSetupCommand.pick(options, "3"));
        assertNull(XDiscordSetupCommand.pick(options, "0"));
    }
}
