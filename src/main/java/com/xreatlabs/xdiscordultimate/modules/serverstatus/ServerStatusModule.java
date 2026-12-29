package com.xreatlabs.xdiscordultimate.modules.serverstatus;

import java.util.List;
import com.xreatlabs.xdiscordultimate.utils.Charts;
import com.xreatlabs.xdiscordultimate.utils.Vanish;
import com.xreatlabs.xdiscordultimate.utils.ServerPerformance;
import com.xreatlabs.xdiscordultimate.XDiscordUltimate;
import com.xreatlabs.xdiscordultimate.modules.Module;
import com.xreatlabs.xdiscordultimate.utils.EmbedUtils;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.MemoryConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import net.dv8tion.jda.api.exceptions.ErrorResponseException;
import net.dv8tion.jda.api.requests.ErrorResponse;
import net.dv8tion.jda.api.utils.FileUpload;

import java.awt.Color;
import java.lang.management.ManagementFactory;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import com.xreatlabs.xdiscordultimate.utils.SchedulerCompat;

public class ServerStatusModule extends Module {

    private static final String GRAPH = "players.png";
    private static final Map<String, String> NAMES = Map.of("players", "Players", "tps", "TPS", "memory", "Memory",
        "uptime", "Uptime", "version", "Version", "status", "Status");

    private BukkitTask updateTask;
    private String statusMessageId;
    private String statusChannelId;
    private int updateInterval;
    private ConfigurationSection config;
    private PlayerHistory history;
    private boolean showGraph;
    private boolean graphFailed;

    public ServerStatusModule(XDiscordUltimate plugin) {
        super(plugin);
    }

    @Override
    public String getName() {
        return "Server Status";
    }

    @Override
    public String getDescription() {
        return "Auto-updating server status embed in Discord";
    }

    @Override
    protected void onEnable() {
        loadConfiguration();
        info("Server status module enabled");
    }

    @Override
    protected void onDisable() {
        if (updateTask != null) {
            updateTask.cancel();
            updateTask = null;
        }
        info("Server status module disabled");
    }

    @Override
    public void onDiscordReady() {
        startStatusUpdater();
    }

    private void loadConfiguration() {
        config = getConfig() != null ? getConfig() : new MemoryConfiguration();
        statusChannelId = config.getString("channel-id", "");
        updateInterval = Math.max(10, config.getInt("update-interval", 60));
        statusMessageId = config.getString("message-id", "");
        showGraph = config.getBoolean("player-graph", true);
        if (showGraph && history == null) {
            history = new PlayerHistory(new java.io.File(plugin.getDataFolder(), "player-history.csv"));
        }
    }

    private void startStatusUpdater() {
        if (updateTask != null) {
            updateTask.cancel();
        }

        updateTask = SchedulerCompat.runTaskTimerAsync(plugin, () -> {
            updateStatusEmbed();
        }, 20L, updateInterval * 20L);

        info("Status updater started (interval: " + updateInterval + "s)");
    }

    private void updateStatusEmbed() {
        if (plugin.getDiscordManager() == null || !plugin.getDiscordManager().isReady()) {
            return;
        }

        if (statusChannelId == null || statusChannelId.isEmpty()) {
            return;
        }

        TextChannel channel = plugin.getDiscordManager().findTextChannel(statusChannelId);
        if (channel == null) {
            debug("Status channel not found: " + statusChannelId);
            return;
        }

        EmbedBuilder embed = buildStatusEmbed();
        byte[] graph = channel.getGuild().getSelfMember().hasPermission(channel,
            net.dv8tion.jda.api.Permission.MESSAGE_ATTACH_FILES) ? drawGraph() : null;
        if (graph != null) embed.setImage("attachment://" + GRAPH);
        List<FileUpload> files = graph == null ? Collections.emptyList()
            : Collections.singletonList(FileUpload.fromData(graph, GRAPH));

        if (statusMessageId == null || statusMessageId.isEmpty()) {
            createNewStatusMessage(channel, embed, files);
            return;
        }
        channel.editMessageEmbedsById(statusMessageId, embed.build()).setFiles(files).queue(null, error -> {
            if (error instanceof ErrorResponseException
                && ((ErrorResponseException) error).getErrorResponse() == ErrorResponse.UNKNOWN_MESSAGE) {
                // Deleted. The files were used up by the failed edit, so the graph follows with the next update.
                createNewStatusMessage(channel, embed.setImage(null), Collections.emptyList());
            } else {
                debug("Could not update the status message: " + error.getMessage());
            }
        });
    }

    private void createNewStatusMessage(TextChannel channel, EmbedBuilder embed, List<FileUpload> files) {
        channel.sendMessageEmbeds(embed.build()).setFiles(files).queue(message -> {
            statusMessageId = message.getId();
            SchedulerCompat.runTask(plugin, () -> {
                plugin.getConfig().set("features.server-status.message-id", statusMessageId);
                plugin.saveConfig();
            });
            debug("Created new status message: " + statusMessageId);
        }, error -> warning("Could not post the server status: " + error.getMessage()));
    }

    /** The graph as PNG, or null when it is off or this Java cannot draw. */
    private byte[] drawGraph() {
        if (!showGraph || graphFailed) return null;
        try {
            long now = System.currentTimeMillis();
            history.add(now, Vanish.visiblePlayers().size());
            return Charts.playersOverTime(history.samples(), now, PlayerHistory.STEP * 3 + updateInterval * 1000L,
                java.time.ZoneId.systemDefault());
        } catch (Exception | LinkageError | InternalError e) { // Without fonts Java throws an InternalError
            graphFailed = true;
            warning("Could not draw the player graph, showing the status without it: " + e);
            return null;
        }
    }

    /** Mark the server as offline. Waits a moment, because the bot disconnects right after this. */
    public void showOffline() {
        if (!config.getBoolean("show-offline", true) || statusMessageId == null || statusMessageId.isEmpty()
            || plugin.getDiscordManager() == null || !plugin.getDiscordManager().isReady()) return;
        TextChannel channel = plugin.getDiscordManager().findTextChannel(statusChannelId);
        if (channel == null) return;
        if (updateTask != null) updateTask.cancel();

        Map<String, String> values = new LinkedHashMap<>();
        for (String name : NAMES.keySet()) values.put(name, "-");
        values.put("players", "0/" + Bukkit.getMaxPlayers());
        values.put("version", Bukkit.getVersion().split("-")[0]);
        values.put("status", "Offline");
        EmbedBuilder embed = new EmbedBuilder()
            .setTitle(title(values))
            .setColor(EmbedUtils.BRAND_SECONDARY)
            .setDescription("🔴 **Offline** since <t:" + Instant.now().getEpochSecond() + ":R>");
        plugin.getEmbedUtils().applyStyle("server-status", embed);
        try {
            channel.editMessageEmbedsById(statusMessageId, embed.build()).setFiles(Collections.emptyList())
                .submit().get(3, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            debug("Could not mark the server as offline: " + e.getMessage());
        }
    }

    private EmbedBuilder buildStatusEmbed() {
        double tps = ServerPerformance.tps();
        Runtime runtime = Runtime.getRuntime();
        String health = tps < 0 ? "Online" : tps >= 18 ? "Excellent" : tps >= 15 ? "Good" : "Lag";
        Color statusColor = tps < 0 || tps >= 18 ? EmbedUtils.SUCCESS : tps >= 15 ? EmbedUtils.WARNING : EmbedUtils.ERROR;

        Map<String, String> values = new LinkedHashMap<>();
        values.put("players", Vanish.visiblePlayers().size() + "/" + Bukkit.getMaxPlayers());
        values.put("tps", ServerPerformance.formatTps(tps, 1));
        values.put("memory", (runtime.totalMemory() - runtime.freeMemory()) / 1024 / 1024 + "/"
            + runtime.maxMemory() / 1024 / 1024 + " MB");
        values.put("uptime", formatUptime(ManagementFactory.getRuntimeMXBean().getUptime() / 1000));
        values.put("version", Bukkit.getVersion().split("-")[0]);
        values.put("status", health);

        EmbedBuilder embed = new EmbedBuilder()
            .setTitle(title(values))
            .setColor(plugin.getEmbedUtils().parseColor(config.getString("color", ""), statusColor))
            .setTimestamp(Instant.now())
            .setFooter(limit(fill(config.getString("footer", "Last updated"), values), 2048));
        String description = fill(config.getString("description", ""), values);
        if (!description.isEmpty()) embed.setDescription(limit(description, 4096));
        String thumbnail = config.getString("thumbnail", "");
        if (thumbnail != null && thumbnail.startsWith("http")) {
            try {
                embed.setThumbnail(thumbnail);
            } catch (IllegalArgumentException e) {
                debug("Invalid status thumbnail: " + e.getMessage());
            }
        }
        for (String field : config.contains("fields") ? config.getStringList("fields") : new ArrayList<>(values.keySet())) {
            String value = values.get(field.toLowerCase(Locale.ROOT));
            if (value != null) embed.addField(NAMES.get(field.toLowerCase(Locale.ROOT)), value, true);
        }
        if (config.getBoolean("show-player-list", true)) {
            embed.addField("Online Players", getPlayerList(), false);
        }
        plugin.getEmbedUtils().applyStyle("server-status", embed);
        return embed;
    }

    /** Null when the title is empty, because Discord does not accept an empty one. */
    private String title(Map<String, String> values) {
        String title = fill(config.getString("title", "Server Status"), values).trim();
        return title.isEmpty() ? null : limit(title, 256);
    }

    private static String fill(String text, Map<String, String> values) {
        if (text == null) return "";
        for (Map.Entry<String, String> value : values.entrySet()) {
            text = text.replace("%" + value.getKey() + "%", value.getValue());
        }
        return text;
    }

    private static String limit(String text, int length) {
        return text != null && text.length() > length ? text.substring(0, length) : text;
    }

    private String getPlayerList() {
        List<Player> online = Vanish.visiblePlayers();
        if (online.isEmpty()) {
            return "*No players online*";
        }

        String players = online.stream()
            .map(Player::getName)
            .limit(20)
            .collect(Collectors.joining(", "));

        if (online.size() > 20) {
            players += " +" + (online.size() - 20) + " more";
        }

        return "`" + players + "`";
    }

    private String formatUptime(long seconds) {
        long days = seconds / 86400;
        long hours = (seconds % 86400) / 3600;
        long minutes = (seconds % 3600) / 60;

        if (days > 0) {
            return days + "d " + hours + "h " + minutes + "m";
        } else if (hours > 0) {
            return hours + "h " + minutes + "m";
        } else {
            return minutes + "m";
        }
    }

    public void forceUpdate() {
        SchedulerCompat.runTaskAsync(plugin, this::updateStatusEmbed);
    }
}
