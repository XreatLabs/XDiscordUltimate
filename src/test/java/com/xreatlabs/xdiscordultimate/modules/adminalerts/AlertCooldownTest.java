package com.xreatlabs.xdiscordultimate.modules.adminalerts;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AlertCooldownTest {

    @Test
    void countsWhatItSkips() {
        AlertCooldown cooldown = new AlertCooldown(1000);
        assertEquals(0, cooldown.trySend("a", 0));
        assertEquals(-1, cooldown.trySend("a", 500));
        assertEquals(0, cooldown.trySend("b", 500));
        assertEquals(-1, cooldown.trySend("a", 999));
        assertEquals(2, cooldown.trySend("a", 1000));
        assertEquals(0, cooldown.trySend("a", 2000));
    }
}
