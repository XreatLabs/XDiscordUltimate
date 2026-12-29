package com.xreatlabs.xdiscordultimate.utils;

import org.junit.jupiter.api.Test;

import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ChartsTest {

    private static void check(String name, byte[] png) throws Exception {
        assertNotNull(javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(png)));
        File folder = new File("build/test-images");
        folder.mkdirs();
        Files.write(new File(folder, name).toPath(), png);
    }

    @Test
    void gridStepsAreRound() {
        assertEquals(1, Charts.step(0));
        assertEquals(1, Charts.step(5));
        assertEquals(2, Charts.step(6));
        assertEquals(5, Charts.step(25));
        assertEquals(50, Charts.step(249));
    }

    @Test
    void drawsThePlayerGraph() throws Exception {
        long now = 1798540200000L, step = 300_000L;
        List<Charts.Sample> samples = new ArrayList<>();
        for (int i = 288; i >= 0; i--) {
            if (i > 150 && i < 170) continue; // the server was off
            samples.add(new Charts.Sample(now - i * step, (int) Math.round(22 + 18 * Math.sin(i / 40.0) + i % 3)));
        }
        check("graph.png", Charts.playersOverTime(samples, now, step * 3, ZoneOffset.UTC));
        check("graph-new.png", Charts.playersOverTime(samples.subList(269, 270), now, step * 3, ZoneOffset.UTC));
        check("graph-empty.png", Charts.playersOverTime(Collections.emptyList(), now, step * 3, ZoneOffset.UTC));
    }

    @Test
    void drawsTheStatsCard() throws Exception {
        String[][] stats = {{"Kills", "1,204", "#3"}, {"Deaths", "311", "#12"}, {"K/D Ratio", "3.87", "#2"}, {"Mob Kills", "48,120", null},
            {"Playtime", "124d 13h 22m", "#1"}, {"Blocks Broken", "1,204,889", "#1"}, {"Blocks Placed", "9", "#1204"},
            {"Damage Dealt", "10", null}, {"Distance Walked", "1204.22 km", "#4"}};
        List<Charts.Tile> tiles = new ArrayList<>();
        for (String[] stat : stats) tiles.add(new Charts.Tile(stat[0], stat[1], stat[2]));
        check("card.png", Charts.statsCard("A_Long_Name_1234", new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB), tiles));
        check("card-empty.png", Charts.statsCard("A", null, Collections.emptyList()));
    }
}
