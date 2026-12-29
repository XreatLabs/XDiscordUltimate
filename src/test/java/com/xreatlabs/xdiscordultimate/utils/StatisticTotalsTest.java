package com.xreatlabs.xdiscordultimate.utils;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class StatisticTotalsTest {

    @Test
    void sumsAllMaterials() {
        String json = "{\"stats\":{\"minecraft:mined\":{\"minecraft:stone\":10,\"minecraft:dirt\":5},"
            + "\"minecraft:used\":{\"minecraft:stone\":3,\"minecraft:diamond_pickaxe\":200},"
            + "\"minecraft:crafted\":{\"minecraft:stick\":4}},\"DataVersion\":2586}";
        StatisticTotals totals = StatisticTotals.fromJson(new StringReader(json), "minecraft:stone"::equals);
        assertEquals(15, totals.blocksMined);
        assertEquals(3, totals.blocksPlaced);
        assertEquals(4, totals.itemsCrafted);
        assertEquals(0, StatisticTotals.fromJson(new StringReader("{}"), key -> true).blocksMined);
    }

    @Test
    void findsTheStatsFolderInOldAndNewWorldLayouts(@TempDir Path folder) throws Exception {
        File oldWorld = folder.resolve("old/world").toFile();
        Files.createDirectories(oldWorld.toPath().resolve("stats"));
        assertEquals(new File(oldWorld, "stats"), StatisticTotals.locateStatsFolder(oldWorld));

        File newWorld = folder.resolve("new/world").toFile();
        Files.createDirectories(newWorld.toPath().resolve("players/stats"));
        File overworld = newWorld.toPath().resolve("dimensions/minecraft/overworld").toFile();
        assertEquals(new File(newWorld, "players/stats"), StatisticTotals.locateStatsFolder(overworld));
    }
}
