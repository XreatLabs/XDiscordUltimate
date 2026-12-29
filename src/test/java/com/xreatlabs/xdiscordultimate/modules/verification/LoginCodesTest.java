package com.xreatlabs.xdiscordultimate.modules.verification;

import org.junit.jupiter.api.Test;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.*;

class LoginCodesTest {

    private final AtomicLong now = new AtomicLong();
    private final AtomicInteger next = new AtomicInteger();
    private final LoginGate.LoginCodes codes = new LoginGate.LoginCodes(() -> "CODE" + next.incrementAndGet(), now::get);

    @Test
    void joiningAgainShowsTheSameCodeAndItWorksOnce() {
        UUID player = UUID.randomUUID();
        String code = codes.forPlayer(player, "Alex");
        assertEquals(code, codes.forPlayer(player, "Alex"));
        assertNotEquals(code, codes.forPlayer(UUID.randomUUID(), "Steve"));
        assertEquals(player, codes.take(" " + code.toLowerCase() + " ").player);
        assertNull(codes.take(code));
    }

    @Test
    void codesExpire() {
        codes.setMinutes(5);
        String code = codes.forPlayer(UUID.randomUUID(), "Alex");
        now.addAndGet(5 * 60_000L);
        assertNull(codes.take(code));
    }

    @Test
    void waitingPlayersAreLimited() {
        for (int i = 0; i < 5000; i++) assertNotNull(codes.forPlayer(UUID.randomUUID(), "bot" + i));
        assertNull(codes.forPlayer(UUID.randomUUID(), "one too many"));
    }
}
