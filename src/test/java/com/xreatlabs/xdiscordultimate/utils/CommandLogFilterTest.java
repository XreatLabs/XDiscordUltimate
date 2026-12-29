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
    void hidesArgumentsAfterAnyWhitespace() {
        assertFalse(CommandLogFilter.shouldLog("/login\thunter2", List.of()));
        assertEquals("login [hidden]", CommandLogFilter.redact("/authme:login hunter2"));
        assertEquals("msg [hidden]", CommandLogFilter.redact("msg Steve secret"));
        assertEquals("give Steve stone", CommandLogFilter.redact("give Steve stone"));
    }
}
