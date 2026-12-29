package com.xreatlabs.xdiscordultimate.utils;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class WebhookPayloadTest {

    @Test
    void playersCannotPingEveryone() {
        JsonObject payload = WebhookManager.buildMessagePayload("Steve", null, "hi @everyone <@&123> <@456>");
        assertEquals(0, payload.getAsJsonObject("allowed_mentions").getAsJsonArray("parse").size());
        assertEquals("hi @everyone <@&123> <@456>", payload.get("content").getAsString());
        assertFalse(payload.has("avatar_url"));
    }
}
