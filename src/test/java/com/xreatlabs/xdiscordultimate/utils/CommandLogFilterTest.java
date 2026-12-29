package com.xreatlabs.xdiscordultimate.utils;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CommandLogFilterTest {

    @ParameterizedTest
    @ValueSource(strings = {"/login hunter2", "/LOGIN hunter2", "/authme:login hunter2", "/register a a",
        "/changepassword a b", "/msg Steve secret", "/minecraft:tell Steve secret", "/r secret", "/verify ABC123", "/"})
    void neverLogsPrivateCommands(String command) {
        assertFalse(CommandLogFilter.shouldLog(command, List.of()));
    }

    @Test
    void logsOtherCommandsUnlessIgnored() {
        assertTrue(CommandLogFilter.shouldLog("/gamemode creative", List.of("afk")));
        assertFalse(CommandLogFilter.shouldLog("/AFK", List.of("afk")));
        assertFalse(CommandLogFilter.shouldLog("/essentials:afk", List.of("/afk")));
        assertTrue(CommandLogFilter.shouldLog("/seen", null));
    }

    @Test
    void hidesPrivateArgumentsInConsoleLines() {
        assertEquals("Steve issued server command: /login [hidden]",
            CommandLogFilter.redactConsoleLine("Steve issued server command: /login hunter2"));
        String harmless = "Steve issued server command: /home base";
        assertEquals(harmless, CommandLogFilter.redactConsoleLine(harmless));
        assertEquals("Done (1.2s)!", CommandLogFilter.redactConsoleLine("Done (1.2s)!"));
    }

    @Test
    void hidesIpAddresses() {
        assertEquals("ban-ip [IP address] spam", CommandLogFilter.withoutAddresses("ban-ip 203.0.113.7 spam"));
        assertEquals("ban-ip [IP address]", CommandLogFilter.withoutAddresses("ban-ip 2001:db8::1"));
        assertEquals("ban-ip [IP address]", CommandLogFilter.withoutAddresses("ban-ip 2001:db8:0:0:0:0:0:1"));
        String harmless = "minecraft:gamemode creative Steve at 12:30:00, version 1.21.11";
        assertEquals(harmless, CommandLogFilter.withoutAddresses(harmless));
    }

    @Test
    void hidesArgumentsAfterAnyWhitespace() {
        assertFalse(CommandLogFilter.shouldLog("/login\thunter2", List.of()));
        assertEquals("login [hidden]", CommandLogFilter.redact("/authme:login hunter2"));
        assertEquals("msg [hidden]", CommandLogFilter.redact("msg Steve secret"));
        assertEquals("give Steve stone", CommandLogFilter.redact("give Steve stone"));
    }
}
