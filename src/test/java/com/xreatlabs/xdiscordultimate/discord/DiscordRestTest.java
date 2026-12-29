package com.xreatlabs.xdiscordultimate.discord;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DiscordRestTest {

    @Test
    void bothIntentFlagsCount() {
        DiscordRest.Bot small = new DiscordRest.Bot("1", "bot", (1 << 15) | (1 << 19));
        assertTrue(small.allows("members") && small.allows("message-content"));
        assertFalse(small.allows("presences"));
        assertTrue(new DiscordRest.Bot("1", "bot", 1 << 12).allows("presences"));
    }

    @Test
    void channelsAreListedLikeInDiscord() {
        String json = "[{\"id\":\"1\",\"type\":0,\"name\":\"second\",\"position\":0,\"parent_id\":\"10\"},"
            + "{\"id\":\"10\",\"type\":4,\"name\":\"Category\",\"position\":0},"
            + "{\"id\":\"2\",\"type\":2,\"name\":\"voice\",\"position\":0,\"parent_id\":null},"
            + "{\"id\":\"3\",\"type\":0,\"name\":\"first\",\"position\":5,\"parent_id\":null}]";
        assertEquals(List.of("first", "second"),
            List.copyOf(DiscordRest.textChannels(new JsonParser().parse(json).getAsJsonArray()).values()));
    }

    @Test
    void aTokenWithStrangeCharactersIsNeverRepeated() {
        for (String token : new String[]{"abc\u200b.def", "abc\ndef", "", null}) {
            Exception e = assertThrows(DiscordRest.InvalidTokenException.class, () -> new DiscordRest(token).bot());
            assertFalse(e.getMessage().contains("abc"));
        }
    }
}
