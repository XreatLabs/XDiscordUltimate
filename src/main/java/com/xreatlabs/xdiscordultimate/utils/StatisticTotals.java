package com.xreatlabs.xdiscordultimate.utils;

import java.util.concurrent.ConcurrentHashMap;
import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.Statistic;
import org.bukkit.World;

import java.io.File;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;

/**
 * Totals for statistics that Minecraft stores separately for every material. Bukkit throws
 * when these are read without a material.
 */
public final class StatisticTotals {

    private static final StatisticTotals NONE = new StatisticTotals(0, 0, 0);
    private static volatile File statsFolder;

    /** Adding up an online player takes thousands of lookups, and several features ask for the same player. */
    private static final long CACHE_MILLIS = 60_000L;
    private static final Map<UUID, Cached> CACHE = new ConcurrentHashMap<>();

    private static final class Cached {
        final StatisticTotals totals;
        final long expiresAt;

        Cached(StatisticTotals totals, long expiresAt) {
            this.totals = totals;
            this.expiresAt = expiresAt;
        }
    }

    public final long blocksMined;
    /** Minecraft has no "blocks placed" statistic. Placing a block counts as using its item. */
    public final long blocksPlaced;
    public final long itemsCrafted;

    private StatisticTotals(long blocksMined, long blocksPlaced, long itemsCrafted) {
        this.blocksMined = blocksMined;
        this.blocksPlaced = blocksPlaced;
        this.itemsCrafted = itemsCrafted;
    }

    // The lists never change while the server runs, and filtering all materials is slow
    private static final class Materials {
        static final List<Material> BLOCKS = select(Material::isBlock);
        static final List<Material> BLOCK_ITEMS = select(material -> material.isBlock() && material.isItem());
        static final List<Material> ITEMS = select(Material::isItem);

        private static List<Material> select(Predicate<Material> filter) {
            List<Material> result = new ArrayList<>();
            for (Material material : Material.values()) {
                // LEGACY_ materials only exist for old plugins and duplicate the modern ones
                if (!material.name().startsWith("LEGACY_") && filter.test(material)) {
                    result.add(material);
                }
            }
            return result;
        }
    }

    public static StatisticTotals of(OfflinePlayer player) {
        OfflinePlayer online = player.getPlayer();
        if (online != null) {
            long now = System.currentTimeMillis();
            Cached cached = CACHE.get(player.getUniqueId());
            if (cached != null && now < cached.expiresAt) return cached.totals;

            StatisticTotals totals = new StatisticTotals(
                sum(online, Statistic.MINE_BLOCK, Materials.BLOCKS),
                sum(online, Statistic.USE_ITEM, Materials.BLOCK_ITEMS),
                sum(online, Statistic.CRAFT_ITEM, Materials.ITEMS));
            CACHE.values().removeIf(entry -> now >= entry.expiresAt);
            CACHE.put(player.getUniqueId(), new Cached(totals, now + CACHE_MILLIS));
            return totals;
        }

        // For offline players Bukkit reads the whole stats file again on every single call,
        // so read it once here instead of once per material
        File file = findStatsFile(player.getUniqueId());
        if (file == null) return NONE;
        try (Reader reader = Files.newBufferedReader(file.toPath(), StandardCharsets.UTF_8)) {
            return fromJson(reader, StatisticTotals::isBlockItem);
        } catch (Exception e) {
            return NONE;
        }
    }

    static StatisticTotals fromJson(Reader json, Predicate<String> isBlockItem) {
        JsonObject root = new Gson().fromJson(json, JsonObject.class);
        JsonObject stats = root == null ? null : root.getAsJsonObject("stats");
        if (stats == null) return NONE;
        return new StatisticTotals(
            sum(stats.getAsJsonObject("minecraft:mined"), key -> true),
            sum(stats.getAsJsonObject("minecraft:used"), isBlockItem),
            sum(stats.getAsJsonObject("minecraft:crafted"), key -> true));
    }

    private static long sum(JsonObject values, Predicate<String> include) {
        if (values == null) return 0;
        long total = 0;
        for (Map.Entry<String, JsonElement> entry : values.entrySet()) {
            if (include.test(entry.getKey())) {
                total += entry.getValue().getAsLong();
            }
        }
        return total;
    }

    private static long sum(OfflinePlayer player, Statistic statistic, List<Material> materials) {
        long total = 0;
        for (Material material : materials) {
            try {
                total += player.getStatistic(statistic, material);
            } catch (IllegalArgumentException ignored) {
                // This server version does not track the material
            }
        }
        return total;
    }

    private static boolean isBlockItem(String key) {
        Material material = Material.matchMaterial(key);
        return material != null && material.isBlock();
    }

    private static File findStatsFile(UUID player) {
        String name = player + ".json";
        File known = statsFolder;
        if (known != null) {
            File file = new File(known, name);
            return file.isFile() ? file : null;
        }

        List<World> worlds = Bukkit.getWorlds();
        if (worlds.isEmpty()) return null;
        File folder = locateStatsFolder(worlds.get(0).getWorldFolder());
        if (folder == null) return null;
        statsFolder = folder;
        File file = new File(folder, name);
        return file.isFile() ? file : null;
    }

    /**
     * Find the stats folder. It is "stats" in the main world, or "players/stats" since 26.1, where
     * the world folder can also be a dimension folder deeper inside the save.
     */
    static File locateStatsFolder(File worldFolder) {
        File folder = worldFolder.getAbsoluteFile();
        for (int depth = 0; depth < 4 && folder != null; depth++, folder = folder.getParentFile()) {
            for (String path : new String[]{"players/stats", "stats"}) {
                File candidate = new File(folder, path);
                if (candidate.isDirectory()) return candidate;
            }
        }
        return null;
    }
}
