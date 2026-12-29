package com.xreatlabs.xdiscordultimate.modules.serverstatus;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class PlayerHistoryTest {

    @Test
    void keepsOneDayAndSurvivesARestart(@TempDir Path folder) throws Exception {
        PlayerHistory history = new PlayerHistory(folder.resolve("h.csv").toFile());
        long now = 0;
        for (int i = 0; i < 400; i++) history.add(now += PlayerHistory.STEP, i);
        history.add(now + 1000, 999);
        assertEquals(290, history.samples().size());
        assertEquals(999, history.samples().get(289).value);
        history.add(now + PlayerHistory.STEP, 3);
        PlayerHistory loaded = new PlayerHistory(folder.resolve("h.csv").toFile());
        assertEquals(history.samples().size(), loaded.samples().size());
        assertEquals(999, loaded.samples().get(288).value);
    }
}
