package com.xreatlabs.xdiscordultimate.modules.stats;

import com.xreatlabs.xdiscordultimate.utils.ServerPlaceholders;
import com.xreatlabs.xdiscordultimate.utils.EmbedTemplate;
import com.xreatlabs.xdiscordultimate.XDiscordUltimate;
import com.xreatlabs.xdiscordultimate.modules.Module;
import com.xreatlabs.xdiscordultimate.utils.EmbedUtils;
import net.dv8tion.jda.api.EmbedBuilder;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Statistic;
import org.bukkit.advancement.Advancement;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import com.xreatlabs.xdiscordultimate.utils.Charts;
import com.xreatlabs.xdiscordultimate.utils.SchedulerCompat;
import com.xreatlabs.xdiscordultimate.utils.StatisticTotals;

public class PlayerStatsModule extends Module implements Listener {

    // Order here controls display order, ids match the config and lang keys
    public static final List<String> STAT_ORDER = Collections.unmodifiableList(List.of(
        "kills", "deaths", "kd-ratio", "mob-kills", "playtime",
        "blocks-broken", "blocks-placed", "damage-dealt", "damage-taken",
        "distance-walked", "jumps", "fish-caught", "items-crafted", "advancements"
    ));

    private static final Map<String, String> DEFAULT_LABELS = Map.ofEntries(
        Map.entry("kills", "⚔️ Kills"),
        Map.entry("deaths", "💀 Deaths"),
        Map.entry("kd-ratio", "📈 K/D Ratio"),
        Map.entry("mob-kills", "🐾 Mob Kills"),
        Map.entry("playtime", "⏱️ Playtime"),
        Map.entry("blocks-broken", "⛏️ Blocks Broken"),
        Map.entry("blocks-placed", "🧱 Blocks Placed"),
        Map.entry("damage-dealt", "🗡️ Damage Dealt"),
        Map.entry("damage-taken", "🛡️ Damage Taken"),
        Map.entry("distance-walked", "🚶 Distance Walked"),
        Map.entry("jumps", "🦘 Jumps"),
        Map.entry("fish-caught", "🎣 Fish Caught"),
        Map.entry("items-crafted", "🔨 Items Crafted"),
        Map.entry("advancements", "🏆 Advancements")
    );

    private static final long CACHE_TTL_MS = 30_000L;

    /** All lines in the order they are shown, also the ones that are turned off. */
    private volatile Map<String, StatLine> lines = new LinkedHashMap<>();
    /** Set while a placeholder is asked for, because it can lead back to another line. */
    private final ThreadLocal<Boolean> asking = ThreadLocal.withInitial(() -> false);
    private final Map<UUID, CachedStats> statsCache = new java.util.concurrent.ConcurrentHashMap<>();

    private volatile Map<String, List<TopEntry>> topLists = new HashMap<>();
    private volatile Map<UUID, Map<String, Integer>> playerRanks = new HashMap<>();
    private org.bukkit.scheduler.BukkitTask topTask;
    private File snapshotsFile;
    private org.bukkit.configuration.file.YamlConfiguration snapshots;

    private boolean usePlaceholderApi;
    private int kdDecimals;
    private String playtimeFormat;
    private boolean showRank;
    private String rankFormat;
    private int topCacheMinutes;
    private boolean snapshotsAutoReset;
    private boolean tabEnabled;
    private String tabHeader;
    private String tabFooter;
    private int tabUpdateSeconds;
    private org.bukkit.scheduler.BukkitTask tabTask;

    private String thousandsSymbol;
    private String distanceUnit;
    private String emptyValue;
    private boolean hideEmpty;
    private List<String> layout;
    private boolean rankInGame;
    private String customMessage;

    private EmbedTemplate embedTemplate;
    private boolean embedStats;
    private boolean embedInline;
    private String winnersTitle;
    private String winnersColor;
    private volatile boolean statsCard;
    private boolean winnersEnabled;
    private String winnersChannel;
    private List<String> winnersStats;
    private int winnersTop;

    public PlayerStatsModule(XDiscordUltimate plugin) {
        super(plugin);
    }

    @Override
    public String getName() {
        return "Player Stats";
    }

    @Override
    public String getDescription() {
        return "Track and display player statistics";
    }

    @Override
    protected void onEnable() {
        loadSettings();
        loadSnapshots();
        startTopRefresh();
        startTabTask();
        Bukkit.getPluginManager().registerEvents(this, plugin);
        info("Player stats module enabled");
    }

    @Override
    protected void onDisable() {
        if (topTask != null) {
            topTask.cancel();
            topTask = null;
        }
        if (tabTask != null) {
            tabTask.cancel();
            tabTask = null;
        }
        PlayerDeathEvent.getHandlerList().unregister(this);
        PlayerJoinEvent.getHandlerList().unregister(this);
        info("Player stats module disabled");
    }

    @Override
    public void reloadConfig() {
        loadSettings();
        startTopRefresh();
        startTabTask();
    }

    private void startTabTask() {
        if (tabTask != null) {
            tabTask.cancel();
            tabTask = null;
        }
        if (!tabEnabled || (isBlank(tabHeader) && isBlank(tabFooter))) {
            return;
        }
        tabTask = SchedulerCompat.runTaskTimer(plugin, () -> {
            for (Player online : Bukkit.getOnlinePlayers()) {
                applyTab(online);
            }
        }, 40L, tabUpdateSeconds * 20L);
    }

    private void applyTab(Player player) {
        try {
            player.setPlayerListHeaderFooter(
                buildTabText(tabHeader, player), buildTabText(tabFooter, player));
        } catch (Exception ignored) {
        }
    }

    private String buildTabText(String template, Player player) {
        if (template == null || template.isEmpty()) return "";
        PlayerStats stats = getStats(player);
        if (stats == null) return plugin.getMessageManager().colorize(template.replace("%player%", player.getName()));
        return fillTemplates(List.of(template), stats).get(0);
    }

    private boolean isBlank(String value) {
        return value == null || value.isEmpty();
    }

    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        if (!tabEnabled) return;
        SchedulerCompat.runTaskLater(plugin, () -> applyTab(event.getPlayer()), 20L);
    }

    void loadSettings() {
        ConfigurationSection config = getConfig() != null ? getConfig() : new org.bukkit.configuration.MemoryConfiguration();

        usePlaceholderApi = config.getBoolean("use-placeholderapi", true);
        thousandsSymbol = config.getBoolean("thousands-separator", true) ? config.getString("thousands-symbol", ",") : "";
        kdDecimals = Math.max(0, Math.min(6, config.getInt("kd-decimals", 2)));
        playtimeFormat = config.getString("playtime-format", "auto");
        distanceUnit = config.getString("distance-unit", "auto").toLowerCase(Locale.ROOT);
        emptyValue = config.getString("empty-value", "N/A");
        hideEmpty = config.getBoolean("hide-empty", false);
        showRank = config.getBoolean("show-rank", true);
        rankFormat = config.getString("rank-format", "%value% (#%rank%)");
        topCacheMinutes = Math.max(1, config.getInt("top-cache-minutes", 10));
        snapshotsAutoReset = config.getBoolean("snapshots.auto-reset", true);
        tabEnabled = config.getBoolean("tab.enabled", false);
        tabHeader = config.getString("tab.header", "");
        tabFooter = config.getString("tab.footer", "");
        tabUpdateSeconds = Math.max(5, config.getInt("tab.update-seconds", 30));

        layout = config.getStringList("minecraft.layout");
        rankInGame = config.getBoolean("minecraft.show-rank", false);
        customMessage = config.getString("minecraft.custom-line", "&8▸ &7%label%&8: &f%value%");

        embedTemplate = EmbedTemplate.read(config, "embed.", null);
        if (config.getString("embed.title") == null) embedTemplate.override("title", "📊 %player%'s Stats");
        embedStats = config.getBoolean("embed.show-stats", true);
        embedInline = config.getBoolean("embed.inline-fields", true);
        statsCard = "card".equalsIgnoreCase(config.getString("embed.style", "fields"));

        winnersEnabled = config.getBoolean("weekly-winners.enabled", false);
        winnersChannel = config.getString("weekly-winners.channel", "");
        winnersStats = config.getStringList("weekly-winners.stats");
        winnersTop = Math.max(1, Math.min(10, config.getInt("weekly-winners.top", 3)));
        winnersTitle = config.getString("weekly-winners.title", "🏆 Winners of the week");
        winnersColor = config.getString("weekly-winners.color", "");

        List<String> problems = new ArrayList<>();
        lines = readLines(config.getConfigurationSection("lines"), config.getStringList("order"), problems);
        problems.forEach(this::warning);
        statsCache.clear(); // It has no values for lines that are new
    }

    /** The built-in lines and the ones added in config.yml, sorted by the order option. */
    static Map<String, StatLine> readLines(ConfigurationSection section, List<String> order, List<String> problems) {
        Map<String, StatLine> found = new LinkedHashMap<>();
        for (String id : STAT_ORDER) found.put(id, new StatLine(id, true, DEFAULT_LABELS.getOrDefault(id, id)));
        if (section != null) {
            for (String key : section.getKeys(false)) {
                String id = StatLine.id(key);
                StatLine line = found.get(id);
                if (section.get(key) instanceof Boolean) {
                    if (line != null) line.enabled = section.getBoolean(key);
                    continue;
                }
                ConfigurationSection entry = section.getConfigurationSection(key);
                if (entry == null || id.isEmpty()) continue;
                if (line == null) line = new StatLine(id, false, key);
                try {
                    line.read(entry);
                    found.put(id, line);
                } catch (IllegalArgumentException e) {
                    problems.add("The stats line '" + key + "' cannot be shown: " + e.getMessage());
                    found.remove(id);
                }
            }
        }
        Map<String, StatLine> sorted = new LinkedHashMap<>();
        for (String name : order) {
            StatLine line = found.remove(StatLine.id(name));
            if (line != null) {
                sorted.put(line.id, line);
            } else if (!sorted.containsKey(StatLine.id(name))) {
                problems.add("player-stats.order has the unknown line '" + name + "'");
            }
        }
        sorted.putAll(found);
        return Collections.unmodifiableMap(sorted);
    }

    public boolean isStatEnabled(String id) {
        StatLine line = lines.get(id);
        return line != null && line.enabled;
    }

    private List<StatLine> shownLines() {
        List<StatLine> shown = new ArrayList<>();
        for (StatLine line : lines.values()) {
            if (line.enabled) shown.add(line);
        }
        return shown;
    }

    /** Lines with a number that can go up, for top lists and changes per week. */
    private List<String> countedLines() {
        List<String> counted = new ArrayList<>();
        for (StatLine line : lines.values()) {
            if (line.isCounted() && !line.id.equals("advancements")) counted.add(line.id);
        }
        return counted;
    }

    public String getStatLabel(String id) {
        StatLine line = lines.get(id);
        return line == null ? id : line.label;
    }

    @EventHandler
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        Player killer = victim.getKiller();

        if (killer != null && killer != victim) {
            debug(killer.getName() + " killed " + victim.getName());
        }
    }

    public PlayerStats getStats(OfflinePlayer player) {
        if (player == null) return null;
        if (!player.hasPlayedBefore() && !player.isOnline()) return null;

        UUID uuid = player.getUniqueId();
        if (uuid != null) {
            CachedStats cached = statsCache.get(uuid);
            if (cached != null && cached.expiresAt > System.currentTimeMillis()) {
                return cached.stats;
            }
        }

        PlayerStats stats = collectStats(player);
        if (uuid != null && stats != null) {
            statsCache.put(uuid, new CachedStats(stats, System.currentTimeMillis() + CACHE_TTL_MS));
        }
        return stats;
    }

    private PlayerStats collectStats(OfflinePlayer player) {
        int kills = getStatistic(player, Statistic.PLAYER_KILLS);
        int deaths = getStatistic(player, Statistic.DEATHS);
        int mobKills = getStatistic(player, Statistic.MOB_KILLS);
        long playtimeTicks = getStatistic(player, Statistic.PLAY_ONE_MINUTE);
        long playtimeMinutes = playtimeTicks / 20 / 60;

        StatisticTotals totals = StatisticTotals.of(player);
        Map<String, Long> values = new LinkedHashMap<>();
        values.put("kills", (long) kills);
        values.put("deaths", (long) deaths);
        values.put("mob-kills", (long) mobKills);
        values.put("playtime", playtimeMinutes);
        values.put("blocks-broken", totals.blocksMined);
        values.put("blocks-placed", totals.blocksPlaced);
        values.put("damage-dealt", getStatistic(player, Statistic.DAMAGE_DEALT) / 10L);
        values.put("damage-taken", getStatistic(player, Statistic.DAMAGE_TAKEN) / 10L);
        values.put("distance-walked", (long) getStatistic(player, Statistic.WALK_ONE_CM));
        values.put("jumps", (long) getStatistic(player, Statistic.JUMP));
        values.put("fish-caught", (long) getStatistic(player, Statistic.FISH_CAUGHT));
        values.put("items-crafted", totals.itemsCrafted);
        values.put("advancements", countAdvancements(player));

        for (StatLine line : lines.values()) {
            if (line.hasStatistic()) values.put(line.id, line.count(player));
        }

        return new PlayerStats(player.getName(), player.getUniqueId(), kills, deaths, mobKills,
            playtimeMinutes, values);
    }

    private static class CachedStats {
        final PlayerStats stats;
        final long expiresAt;

        CachedStats(PlayerStats stats, long expiresAt) {
            this.stats = stats;
            this.expiresAt = expiresAt;
        }
    }

    public PlayerStats getStats(String playerName) {
        OfflinePlayer player = Bukkit.getOfflinePlayer(playerName);
        return getStats(player);
    }

    public PlayerStats getStats(UUID uuid) {
        OfflinePlayer player = Bukkit.getOfflinePlayer(uuid);
        return getStats(player);
    }

    private int getStatistic(OfflinePlayer player, Statistic statistic) {
        try {
            return player.getStatistic(statistic);
        } catch (Exception e) {
            return 0;
        }
    }

    private long countAdvancements(OfflinePlayer player) {
        Player online = player.getPlayer();
        if (online == null) return -1;

        try {
            int count = 0;
            Iterator<Advancement> iterator = Bukkit.advancementIterator();
            while (iterator.hasNext()) {
                if (online.getAdvancementProgress(iterator.next()).isDone()) {
                    count++;
                }
            }
            return count;
        } catch (Exception e) {
            return -1;
        }
    }

    public String formatStatValue(String id, PlayerStats stats) {
        StatLine line = lines.get(id);
        if (stats == null || line == null) return emptyValue;
        String value = values(List.of(line), stats).get(id);
        return value.isEmpty() ? emptyValue : value;
    }

    /** The values of these lines as text, empty when there is none. Placeholders keep their colors. */
    private Map<String, String> values(java.util.Collection<StatLine> wanted, PlayerStats stats) {
        Map<String, String> values = new LinkedHashMap<>();
        List<StatLine> asked = new ArrayList<>();
        for (StatLine line : wanted) {
            if (line.isCounted()) {
                values.put(line.id, countedValue(line, stats));
            } else {
                values.put(line.id, "");
                asked.add(line);
            }
        }
        if (!asked.isEmpty() && usePlaceholderApi && plugin.isPlaceholderAPIEnabled() && !asking.get()) {
            List<String> texts = new ArrayList<>();
            for (StatLine line : asked) texts.add(line.placeholder);
            asking.set(true);
            List<String> filled;
            try {
                filled = ServerPlaceholders.fill(plugin, offlinePlayer(stats), texts);
            } finally {
                asking.set(false);
            }
            for (int i = 0; i < asked.size(); i++) {
                // PlaceholderAPI gives back the text itself when it does not know the placeholder
                String value = filled.get(i);
                values.put(asked.get(i).id, value == null || value.equals(texts.get(i)) ? "" : unitValue(asked.get(i), value.trim()));
            }
        }
        for (StatLine line : wanted) {
            values.computeIfPresent(line.id, (id, value) -> value.isEmpty() ? "" : line.format.replace("%value%", value));
        }
        return values;
    }

    private String countedValue(StatLine line, PlayerStats stats) {
        if (line.hasStatistic()) return unitValue(line, String.valueOf(stats.value(line.id)));
        switch (line.id) {
            case "kd-ratio":
                return String.format(Locale.US, "%." + kdDecimals + "f", stats.kdRatio);
            case "playtime":
                return formatPlaytime(stats.playtimeMinutes);
            case "distance-walked":
                return formatDistance(stats.value("distance-walked"));
            case "advancements":
                long advancements = stats.value("advancements");
                return advancements < 0 ? "" : formatNumber(advancements);
            default:
                return formatNumber(stats.value(line.id));
        }
    }

    /** Minecraft counts time in ticks and distances in centimeters. */
    private String unitValue(StatLine line, String value) {
        String unit = line.unit == null ? line.isCounted() ? "number" : "" : line.unit.toLowerCase(Locale.ROOT);
        if (unit.isEmpty() || !value.matches("-?\\d{1,18}")) return value;
        long number = Long.parseLong(value);
        switch (unit) {
            case "time":
                return formatPlaytime(number / 20 / 60);
            case "distance":
                return formatDistance(number);
            default:
                return formatNumber(number);
        }
    }

    private OfflinePlayer offlinePlayer(PlayerStats stats) {
        if (stats.uuid == null) return null;
        Player online = Bukkit.getPlayer(stats.uuid);
        return online != null ? online : Bukkit.getOfflinePlayer(stats.uuid);
    }

    private String withRank(StatLine line, PlayerStats stats, String value) {
        int rank = line.showRank && stats.uuid != null ? getRank(stats.uuid, line.id) : -1;
        if (rank <= 0 || rankFormat == null || rankFormat.isEmpty()) return value;
        return rankFormat.replace("%value%", value).replace("%rank%", String.valueOf(rank));
    }

    /**
     * Fill in templates with %player%, %uuid%, %rank%, the placeholders of PlaceholderAPI, and for every
     * line %id%, %id_label% and %id_rank%. The result has Minecraft colors.
     */
    private List<String> fillTemplates(List<String> templates, PlayerStats stats) {
        String all = String.join("\n", templates);
        List<StatLine> used = new ArrayList<>();
        for (StatLine line : lines.values()) {
            if (all.contains("%" + line.id + "%")) used.add(line);
        }
        Map<String, String> values = values(used, stats);
        List<String> filled = new ArrayList<>();
        for (String template : askServer(templates, stats)) {
            filled.add(plugin.getMessageManager().colorize(EmbedTemplate.fill(template, key -> {
                String name = key.substring(1, key.length() - 1);
                if (values.containsKey(name)) return values.get(name).isEmpty() ? emptyValue : values.get(name);
                switch (name) {
                    case "player":
                        return stats.playerName == null ? "" : stats.playerName;
                    case "uuid":
                        return stats.uuid == null ? "" : stats.uuid.toString();
                    case "rank":
                        return rankText(stats, "kills");
                    default:
                        StatLine label = name.endsWith("_label") ? lines.get(name.substring(0, name.length() - "_label".length())) : null;
                        if (label != null) return label.label;
                        StatLine rank = name.endsWith("_rank") ? lines.get(name.substring(0, name.length() - "_rank".length())) : null;
                        return rank != null ? rankText(stats, rank.id) : null;
                }
            })));
        }
        return filled;
    }

    private String rankText(PlayerStats stats, String id) {
        int rank = getRank(stats.uuid, id);
        return rank > 0 ? String.valueOf(rank) : "-";
    }

    private List<String> askServer(List<String> texts, PlayerStats stats) {
        return usePlaceholderApi && stats.uuid != null ? ServerPlaceholders.fill(plugin, offlinePlayer(stats), texts) : texts;
    }

    public String formatPlaytime(long minutes) {
        String mode = playtimeFormat == null ? "auto" : playtimeFormat.toLowerCase(Locale.ROOT);
        if (mode.contains("{")) {
            // The largest unit in the pattern takes everything above it
            boolean days = playtimeFormat.contains("{d}");
            boolean hours = playtimeFormat.contains("{h}");
            return playtimeFormat.replace("{d}", String.valueOf(minutes / 1440))
                .replace("{h}", String.valueOf(days ? minutes % 1440 / 60 : minutes / 60))
                .replace("{m}", String.valueOf(hours ? minutes % 60 : days ? minutes % 1440 : minutes));
        }
        switch (mode) {
            case "clock": {
                long hours = minutes / 60;
                long mins = minutes % 60;
                return String.format(Locale.US, "%d:%02d", hours, mins);
            }
            case "hours":
                return String.format(Locale.US, "%.2fh", minutes / 60.0);
            case "minutes":
                return minutes + "m";
            case "auto":
            default: {
                long hours = minutes / 60;
                long days = hours / 24;
                hours = hours % 24;
                long mins = minutes % 60;

                if (days > 0) {
                    return days + "d " + hours + "h " + mins + "m";
                } else if (hours > 0) {
                    return hours + "h " + mins + "m";
                }
                return mins + "m";
            }
        }
    }

    private String formatDistance(long centimeters) {
        switch (distanceUnit) {
            case "blocks":
                return formatNumber(centimeters / 100);
            case "m":
                return formatNumber(centimeters / 100) + " m";
            case "km":
                return String.format(Locale.US, "%.2f km", centimeters / 100_000.0);
            case "miles":
                return String.format(Locale.US, "%.2f mi", centimeters / 160_934.4);
            default:
                if (centimeters >= 100_000_000L) return String.format(Locale.US, "%.2f km", centimeters / 100_000.0);
                if (centimeters >= 100L) return String.format(Locale.US, "%.1f m", centimeters / 100.0);
                return centimeters + " cm";
        }
    }

    private String formatNumber(long value) {
        return String.format(Locale.US, "%,d", value).replace(",", thousandsSymbol);
    }

    private void startTopRefresh() {
        if (topTask != null) {
            topTask.cancel();
        }
        long interval = topCacheMinutes * 60L * 20L;
        topTask = SchedulerCompat.runTaskTimerAsync(plugin, () -> {
            refreshTopCache();
            maybeAutoResetSnapshots();
        }, 100L, interval);
    }

    /**
     * Rebuild the leaderboard and rank caches from all known players.
     */
    private void refreshTopCache() {
        try {
            Map<String, List<TopEntry>> lists = new HashMap<>();
            Map<UUID, Map<String, Integer>> ranks = new HashMap<>();

            for (String id : countedLines()) lists.put(id, new ArrayList<>());

            for (OfflinePlayer offline : Bukkit.getOfflinePlayers()) {
                if (offline == null || offline.getUniqueId() == null) continue;
                if (!offline.hasPlayedBefore() && !offline.isOnline()) continue;
                PlayerStats stats = collectStats(offline);
                if (stats == null) continue;
                for (String id : lists.keySet()) {
                    double value = "kd-ratio".equals(id) ? stats.kdRatio : stats.value(id);
                    lists.get(id).add(new TopEntry(stats.uuid, stats.playerName, value, formatStatValue(id, stats)));
                }
            }

            for (Map.Entry<String, List<TopEntry>> entry : lists.entrySet()) {
                List<TopEntry> list = entry.getValue();
                list.sort((a, b) -> Double.compare(b.value, a.value));
                for (int i = 0; i < list.size(); i++) {
                    TopEntry top = list.get(i);
                    ranks.computeIfAbsent(top.uuid, k -> new HashMap<>()).put(entry.getKey(), i + 1);
                }
                if (list.size() > 50) {
                    entry.setValue(new ArrayList<>(list.subList(0, 50)));
                }
            }

            topLists = lists;
            playerRanks = ranks;
            debug("Refreshed stats leaderboard cache");
        } catch (Exception e) {
            warning("Failed to refresh stats leaderboard cache: " + e.getMessage());
        }
    }

    public int getRank(UUID uuid, String statId) {
        if (uuid == null) return -1;
        Map<String, Integer> ranks = playerRanks.get(uuid);
        if (ranks == null) return -1;
        Integer rank = ranks.get(statId);
        return rank != null ? rank : -1;
    }

    public String getTopPlaceholder(String statId, int position, boolean nameOnly) {
        if (!isStatEnabled(statId)) return "";
        List<TopEntry> list = topLists.get(statId);
        if (list == null || position < 1 || position > list.size()) return "";
        TopEntry entry = list.get(position - 1);
        return nameOnly ? entry.name : entry.display;
    }

    private void loadSnapshots() {
        snapshotsFile = new File(plugin.getDataFolder(), "stats-snapshots.yml");
        if (!snapshotsFile.exists()) {
            try {
                if (!snapshotsFile.getParentFile().exists()) {
                    snapshotsFile.getParentFile().mkdirs();
                }
                snapshotsFile.createNewFile();
            } catch (Exception e) {
                warning("Could not create stats-snapshots.yml: " + e.getMessage());
            }
        }
        snapshots = org.bukkit.configuration.file.YamlConfiguration.loadConfiguration(snapshotsFile);
    }

    private void saveSnapshots() {
        if (snapshots == null || snapshotsFile == null) return;
        try {
            snapshots.save(snapshotsFile);
        } catch (Exception e) {
            warning("Could not save stats-snapshots.yml: " + e.getMessage());
        }
    }

    /**
     * Store the current values of every known player as a baseline for deltas.
     */
    public synchronized void createSnapshot(String period) {
        if (snapshots == null) return;
        int players = 0;
        for (OfflinePlayer offline : Bukkit.getOfflinePlayers()) {
            if (offline == null || offline.getUniqueId() == null) continue;
            if (!offline.hasPlayedBefore() && !offline.isOnline()) continue;
            PlayerStats stats = collectStats(offline);
            if (stats == null) continue;
            String base = "players." + offline.getUniqueId() + "." + period + ".";
            for (StatLine line : lines.values()) {
                if (!line.isCounted() || "kd-ratio".equals(line.id)) continue;
                snapshots.set(base + line.id, stats.value(line.id));
            }
            snapshots.set(base + "at", System.currentTimeMillis());
            players++;
        }
        snapshots.set("meta." + period + ".at", System.currentTimeMillis());
        saveSnapshots();
        info("Created " + period + " stats snapshot for " + players + " player(s)");
    }

    /** How much a value grew since the last snapshot. */
    private long growth(PlayerStats stats, String period, String statId) {
        if (snapshots == null || stats.uuid == null) return 0L;
        String base = "players." + stats.uuid + "." + period;
        // Without any snapshot the player is new. Without this value the line was added after the snapshot
        if (snapshots.isSet(base) && !snapshots.isSet(base + "." + statId)) return 0L;
        return stats.value(statId) - snapshots.getLong(base + "." + statId, 0L);
    }

    private synchronized void maybeAutoResetSnapshots() {
        if (!snapshotsAutoReset || snapshots == null) return;
        long week = 7L * 24 * 60 * 60 * 1000;
        long month = 30L * 24 * 60 * 60 * 1000;
        long now = System.currentTimeMillis();
        long weekly = snapshots.getLong("meta.weekly.at", 0L);
        if (now - weekly > week) {
            boolean ready = plugin.getDiscordManager() != null && plugin.getDiscordManager().isReady();
            if (winnersEnabled && weekly > 0 && !ready && now - weekly < week + week / 7) {
                return; // Try again when the bot is connected, for a day at most
            }
            EmbedBuilder winners = null;
            try {
                if (winnersEnabled && weekly > 0 && ready) winners = weeklyWinners();
            } catch (Exception e) {
                warning("The weekly winners could not be worked out: " + e);
            }
            createSnapshot("weekly"); // Before posting, so nothing is posted twice
            if (winners != null) postWeeklyWinners(winners);
        }
        if (now - snapshots.getLong("meta.monthly.at", 0L) > month) {
            createSnapshot("monthly");
        }
    }

    private void postWeeklyWinners(EmbedBuilder winners) {
        net.dv8tion.jda.api.entities.channel.concrete.TextChannel channel =
            plugin.getDiscordManager().findTextChannel(winnersChannel);
        if (channel == null) {
            warning("The weekly winners were not posted: channel '" + winnersChannel + "' was not found");
            return;
        }
        try {
            channel.sendMessageEmbeds(winners.build())
                .queue(null, error -> warning("The weekly winners could not be posted: " + error.getMessage()));
        } catch (RuntimeException e) { // The bot may not write there
            warning("The weekly winners could not be posted: " + e.getMessage());
        }
    }

    /** The players who gained the most since the last snapshot, or null when nobody played. */
    private EmbedBuilder weeklyWinners() {
        List<PlayerStats> players = new ArrayList<>();
        for (OfflinePlayer offline : Bukkit.getOfflinePlayers()) {
            if (!offline.hasPlayedBefore() && !offline.isOnline()) continue;
            PlayerStats stats = collectStats(offline);
            if (stats.playerName != null && stats.uuid != null) players.add(stats);
        }
        EmbedBuilder embed = new EmbedBuilder()
            .setTitle(winnersTitle.isBlank() ? null : EmbedTemplate.limit(winnersTitle, 256))
            .setColor(plugin.getEmbedUtils().parseColor(winnersColor.isBlank() ? embedTemplate.get("color") : winnersColor))
            .setTimestamp(java.time.Instant.now());
        for (String id : winnersStats) {
            if (!countedLines().contains(id) || "kd-ratio".equals(id)) {
                warning("weekly-winners: '" + id + "' cannot be used");
                continue;
            }
            Map<String, Long> gains = new HashMap<>();
            Map<String, String> names = new HashMap<>();
            for (PlayerStats stats : players) {
                names.put(stats.uuid.toString(), stats.playerName); // Two players can have had the same name
                gains.put(stats.uuid.toString(), growth(stats, "weekly", id));
            }
            StringBuilder text = new StringBuilder();
            int place = 0;
            for (Map.Entry<String, Long> winner : winners(gains, winnersTop)) {
                text.append(place < 3 ? new String[]{"🥇", "🥈", "🥉"}[place] : (place + 1) + ".").append(' ')
                    .append(net.dv8tion.jda.api.utils.MarkdownSanitizer.escape(names.get(winner.getKey())))
                    .append(" - **").append(formatDelta(id, winner.getValue())).append("**\n");
                place++;
            }
            if (text.length() > 0) embed.addField(getStatLabel(id), text.length() > 1024 ? text.substring(0, text.lastIndexOf("\n", 1024)) : text.toString(), true);
        }
        return embed.getFields().isEmpty() ? null : embed;
    }

    /** The players with the highest gain, without the ones who gained nothing. */
    static List<Map.Entry<String, Long>> winners(Map<String, Long> gains, int amount) {
        return gains.entrySet().stream()
            .filter(entry -> entry.getValue() > 0)
            .sorted(Map.Entry.<String, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
            .limit(amount)
            .collect(java.util.stream.Collectors.toList());
    }

    /** The answer to /stats in Discord: an embed with fields, or with a picture. May wait for the player's head. */
    public net.dv8tion.jda.api.utils.messages.MessageCreateData buildStatsMessage(PlayerStats stats) {
        net.dv8tion.jda.api.utils.messages.MessageCreateBuilder message = new net.dv8tion.jda.api.utils.messages.MessageCreateBuilder();
        EmbedBuilder embed = buildStatsEmbed(stats);
        if (statsCard && stats != null) {
            try {
                List<Charts.Tile> tiles = new ArrayList<>();
                List<StatLine> shown = shownLines();
                Map<String, String> values = values(shown, stats);
                for (StatLine line : shown) {
                    String value = ServerPlaceholders.withoutColors(values.get(line.id));
                    if (value.isEmpty() && hideEmpty) continue;
                    int rank = showRank && line.showRank && stats.uuid != null ? getRank(stats.uuid, line.id) : -1;
                    // The fonts of a server have no emojis
                    String label = ServerPlaceholders.withoutColors(line.label).replaceAll("[^\\p{L}\\p{N}\\p{M}/ .%()-]", "").trim();
                    tiles.add(new Charts.Tile(label, value.isEmpty() ? emptyValue : value, rank > 0 ? "#" + rank : null));
                }
                byte[] image = Charts.statsCard(String.valueOf(stats.playerName), playerFace(stats), tiles);
                embed.clearFields().setThumbnail(null).setImage("attachment://stats.png");
                message.setFiles(net.dv8tion.jda.api.utils.FileUpload.fromData(image, "stats.png"));
            } catch (Exception | LinkageError | InternalError e) { // Some minimal Java installs cannot draw text
                warning("Could not draw the stats card, showing text instead: " + e);
                statsCard = false;
                embed = buildStatsEmbed(stats);
            }
        }
        return message.setEmbeds(embed.build()).build();
    }

    private java.awt.image.BufferedImage playerFace(PlayerStats stats) {
        if (stats.uuid == null) return null;
        try {
            java.net.URLConnection connection = new java.net.URL("https://minotar.net/helm/"
                + stats.uuid.toString().replace("-", "") + "/80.png").openConnection();
            connection.setConnectTimeout(2000);
            connection.setReadTimeout(2000);
            try (java.io.InputStream in = connection.getInputStream()) {
                return javax.imageio.ImageIO.read(in);
            }
        } catch (java.io.IOException e) {
            debug("No head for " + stats.playerName + ": " + e.getMessage());
            return null;
        }
    }

    public EmbedBuilder buildStatsEmbed(PlayerStats stats) {
        if (stats == null) {
            return EmbedUtils.errorEmbed("Player Not Found", "Could not find stats for this player.");
        }

        java.util.Iterator<String> texts = fillTemplates(embedTemplate.texts(), stats).iterator();
        EmbedTemplate filled = embedTemplate.map(text -> ServerPlaceholders.withoutColors(texts.next()));
        EmbedBuilder extra = filled.build(plugin.getEmbedUtils().parseColor(filled.get("color")));
        plugin.getEmbedUtils().applyStyle("stats", extra, buildPlaceholders(stats, null));

        List<net.dv8tion.jda.api.entities.MessageEmbed.Field> ownFields = new ArrayList<>(extra.getFields());
        EmbedBuilder embed = extra.clearFields();
        if (embedStats) {
            List<StatLine> shown = shownLines();
            Map<String, String> values = values(shown, stats);
            for (StatLine line : shown) {
                if (embed.getFields().size() + ownFields.size() >= 25) break; // Discord embed field limit
                String value = ServerPlaceholders.withoutColors(values.get(line.id));
                if (value.isEmpty()) {
                    if (hideEmpty) continue;
                    value = emptyValue;
                } else if (showRank) {
                    value = withRank(line, stats, value);
                }
                embed.addField(EmbedTemplate.limit(ServerPlaceholders.withoutColors(line.label), 256),
                    EmbedTemplate.limit(value, 1024), line.inline != null ? line.inline : embedInline);
            }
        }
        ownFields.forEach(embed::addField);
        if (embed.isEmpty()) embed.setDescription(emptyValue);
        EmbedTemplate.fit(embed);
        return embed;
    }

    public String formatStatsMessage(PlayerStats stats) {
        return String.join("\n", buildStatsLines(stats, null));
    }

    public String formatStatsMessage(PlayerStats stats, Player viewer) {
        return String.join("\n", buildStatsLines(stats, viewer));
    }

    public List<String> buildStatsLines(PlayerStats stats, Player viewer) {
        if (stats == null) {
            String notFound = viewer != null
                ? plugin.getMessageManager().getMessage(viewer.getUniqueId(), "stats.not-found")
                : plugin.getMessageManager().getMessage("stats.not-found");
            return Collections.singletonList(notFound);
        }

        if (!layout.isEmpty()) return fillTemplates(layout, stats);

        List<String> text = new ArrayList<>();
        text.add(resolveStatsMessage(viewer, "stats.header", stats));

        List<StatLine> shown = shownLines();
        Map<String, String> values = values(shown, stats);
        for (StatLine line : shown) {
            String value = values.get(line.id);
            if (value.isEmpty() && hideEmpty) continue;
            if (value.isEmpty()) {
                value = emptyValue;
            } else if (rankInGame) {
                value = withRank(line, stats, value);
            }
            text.add(statMessage(viewer, line, stats, value));
        }

        String footer = resolveStatsMessage(viewer, "stats.footer", stats);
        if (footer != null && !footer.isEmpty() && !footer.contains("Missing message")) text.add(footer);
        return text;
    }

    /** A line in chat: the one in config.yml, or for the built-in lines the one in the language file. */
    private String statMessage(Player viewer, StatLine line, PlayerStats stats, String value) {
        String template = line.message != null ? line.message
            : line.builtIn ? plugin.getMessageManager().getLocaleString(viewer == null ? null : viewer.getUniqueId(), "stats." + line.id)
            : customMessage;
        // The label and value are from the owner of the server and other plugins, so their colors are wanted
        template = askServer(List.of(template), stats).get(0).replace("%label%", line.label).replace("%value%", value);
        return plugin.getMessageManager().colorize(template
            .replace("%player%", stats.playerName == null ? "" : stats.playerName));
    }

    private String resolveStatsMessage(Player viewer, String path, PlayerStats stats) {
        return plugin.getMessageManager().getMessage(viewer == null ? null : viewer.getUniqueId(), path,
            buildPlaceholders(stats, null), text -> askServer(List.of(text), stats).get(0));
    }

    private Map<String, String> buildPlaceholders(PlayerStats stats, String value) {
        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("%player%", stats.playerName == null ? "" : stats.playerName);
        placeholders.put("%uuid%", stats.uuid == null ? "" : stats.uuid.toString());
        if (value != null) {
            placeholders.put("%value%", value);
        }
        return placeholders;
    }

    public String getStatPlaceholder(OfflinePlayer player, String statId) {
        if (player == null || statId == null) return "";

        if (statId.startsWith("rank-")) {
            String id = statId.substring("rank-".length());
            if (!isStatEnabled(id)) return "";
            int rank = getRank(player.getUniqueId(), id);
            return rank > 0 ? String.valueOf(rank) : "";
        }

        String period = null;
        if (statId.startsWith("weekly-")) {
            period = "weekly";
            statId = statId.substring("weekly-".length());
        } else if (statId.startsWith("monthly-")) {
            period = "monthly";
            statId = statId.substring("monthly-".length());
        }

        if (!isStatEnabled(statId)) return "";

        PlayerStats stats = getStats(player);
        if (stats == null) return "";

        if (period != null) {
            if ("kd-ratio".equals(statId) || !lines.get(statId).isCounted()) return "N/A";
            long delta = Math.max(0L, growth(stats, period, statId));
            return formatDelta(statId, delta);
        }
        return formatStatValue(statId, stats);
    }

    private String formatDelta(String id, long delta) {
        StatLine line = lines.get(id);
        if (line != null && line.hasStatistic()) return unitValue(line, String.valueOf(delta));
        switch (id) {
            case "playtime":
                return formatPlaytime(delta);
            case "distance-walked":
                return formatDistance(delta);
            default:
                return formatNumber(delta);
        }
    }

    /**
     * Format two players side by side for /stats compare.
     */
    public List<String> buildCompareLines(PlayerStats first, PlayerStats second, Player viewer) {
        List<String> text = new ArrayList<>();
        text.add(plugin.getMessageManager().getMessage(viewer == null ? null : viewer.getUniqueId(), "stats.compare-header",
            Map.of("%player%", String.valueOf(first.playerName), "%player2%", String.valueOf(second.playerName))));
        String template = plugin.getMessageManager().getLocaleString(viewer == null ? null : viewer.getUniqueId(), "stats.compare-line");
        List<StatLine> shown = shownLines();
        Map<String, String> values = values(shown, first);
        Map<String, String> values2 = values(shown, second);
        for (StatLine line : shown) {
            String value = values.get(line.id);
            String value2 = values2.get(line.id);
            if (hideEmpty && value.isEmpty() && value2.isEmpty()) continue;
            text.add(plugin.getMessageManager().colorize(template.replace("%stat%", line.label)
                .replace("%value%", value.isEmpty() ? emptyValue : value).replace("%value2%", value2.isEmpty() ? emptyValue : value2)));
        }
        return text;
    }

    private static class TopEntry {
        final UUID uuid;
        final String name;
        final double value;
        final String display;

        TopEntry(UUID uuid, String name, double value, String display) {
            this.uuid = uuid;
            this.name = name;
            this.value = value;
            this.display = display;
        }
    }

    public static class PlayerStats {
        public final String playerName;
        public final UUID uuid;
        public final int kills;
        public final int deaths;
        public final int mobKills;
        public final long playtimeMinutes;
        public final double kdRatio;
        private final Map<String, Long> values;

        public PlayerStats(String playerName, UUID uuid, int kills, int deaths, int mobKills,
                           long playtimeMinutes, Map<String, Long> values) {
            this.playerName = playerName;
            this.uuid = uuid;
            this.kills = kills;
            this.deaths = deaths;
            this.mobKills = mobKills;
            this.playtimeMinutes = playtimeMinutes;
            this.kdRatio = deaths > 0 ? (double) kills / deaths : kills;
            this.values = values;
        }

        public long value(String id) {
            return values != null ? values.getOrDefault(id, 0L) : 0L;
        }

        public Map<String, Long> getValues() {
            return Collections.unmodifiableMap(values);
        }
    }
}
