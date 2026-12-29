package com.xreatlabs.xdiscordultimate.modules.tickets;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class TicketButtonTest {

    @Test
    void ownButtonsCannotTriggerOtherFunctions() {
        assertEquals("close_ticket", TicketEditor.sanitizeCustomId("close_ticket", "Close"));
        for (String target : new String[]{"feedback:12:5", "rolemenu:games:vip", "create_ticket:admin", null, "x".repeat(300)}) {
            String id = TicketEditor.sanitizeCustomId(target, "Label");
            assertTrue(id.startsWith("custom:") && id.length() <= 100, id);
        }
    }

    @Test
    void longTextsAreCut() {
        assertEquals("abc", TicketModule.limit("abc", 5));
        assertEquals("ab...", TicketModule.limit("abcdefgh", 5));
        assertNull(TicketModule.limit(null, 5));
    }
}
