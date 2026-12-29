package com.xreatlabs.xdiscordultimate.modules.tickets;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TicketTest {

    @Test
    void transcriptsContainTheGivenMessages() {
        Ticket ticket = new Ticket("7", "1", "Alex", "Lost <items>", "2");
        List<TicketMessage> messages = List.of(new TicketMessage("staff", "hi <b>", 0));
        assertTrue(ticket.textTranscript(messages).contains("staff: hi <b>"));
        String html = ticket.htmlTranscript(messages);
        assertTrue(html.contains("hi &lt;b&gt;") && html.contains("Lost &lt;items&gt;"));
    }

    @Test
    void durationsAreShort() {
        assertEquals("45s", TicketModule.shortDuration(45));
        assertEquals("2h 5m", TicketModule.shortDuration(7500));
        assertEquals("1d 1h", TicketModule.shortDuration(90000));
    }
}
