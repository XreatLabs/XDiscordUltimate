package com.xreatlabs.xdiscordultimate.modules.botconsole;

import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ConsoleRepliesTest {

    @Test
    void longListsFitInAField() {
        assertEquals("a\nb", BotConsoleModule.fieldLines(List.of("a", "b")));
        String text = BotConsoleModule.fieldLines(Collections.nCopies(200, "- some_player (world)"));
        assertTrue(text.length() <= 1024);
        assertTrue(text.matches("(?s).*\\n\\.\\.\\. and \\d+ more"), text);
    }

    @Test
    void commandsOfTheBotAreLeftToTheBot() {
        assertTrue(BotConsoleModule.handles("logs") && BotConsoleModule.handles("save-all"));
        for (String command : new String[]{"status", "stats", "announce", "ticket", "server", "console"}) {
            assertFalse(BotConsoleModule.handles(command), command);
        }
    }
}
