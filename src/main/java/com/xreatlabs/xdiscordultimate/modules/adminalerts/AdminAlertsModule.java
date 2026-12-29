package com.xreatlabs.xdiscordultimate.modules.adminalerts;

import com.xreatlabs.xdiscordultimate.utils.CommandLogFilter;
import com.xreatlabs.xdiscordultimate.utils.ServerPerformance;
import com.xreatlabs.xdiscordultimate.XDiscordUltimate;
import com.xreatlabs.xdiscordultimate.modules.Module;
import com.xreatlabs.xdiscordultimate.utils.EmbedUtils;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.server.ServerCommandEvent;
import org.bukkit.scheduler.BukkitRunnable;

import java.awt.*;
import java.time.Instant;
import java.util.*;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

public class AdminAlertsModule extends Module implements Listener {
    
    private String alertsChannelName;
    private org.bukkit.scheduler.BukkitTask monitorTask;
    private boolean alertSuspiciousCommands;
    private boolean alertOppedPlayers;
    private boolean alertLowTps;
    private boolean alertHighMemory;
    private boolean alertIpChange;
    private boolean dmAlerts;
    private int checkSeconds;
    private long cooldownMillis;
    private int highMemoryChecks;
    private AlertCooldown cooldown;
    private boolean alertBlockMonitoring;
    private boolean alertMultipleLogins;
    
    // Monitored blocks
    private Set<Material> monitoredBlocks;
    private Set<String> suspiciousCommands;
    
    // Resource monitoring
    private double tpsThreshold;
    private double memoryThreshold;
    
    // Multiple login tracking
    private final Map<String, Set<String>> ipToPlayers = new ConcurrentHashMap<>();
    private final Map<String, String> playerToIp = new ConcurrentHashMap<>();
    
    // Colors
    private final Color alertColor = com.xreatlabs.xdiscordultimate.utils.EmbedUtils.ERROR;
    private final Color warningColor = com.xreatlabs.xdiscordultimate.utils.EmbedUtils.WARNING;
    private final Color infoColor = com.xreatlabs.xdiscordultimate.utils.EmbedUtils.INFO;
    
    public AdminAlertsModule(XDiscordUltimate plugin) {
        super(plugin);
    }
    
    @Override
    public String getName() {
        return "Admin Alerts";
    }
    
    @Override
    public String getDescription() {
        return "Sends important server alerts and monitoring information to administrators";
    }
    
    @Override
    protected void onEnable() {
        loadConfiguration();
        
        // Register events
        Bukkit.getPluginManager().registerEvents(this, plugin);
        
        // Start monitoring tasks
        cooldown = new AlertCooldown(cooldownMillis);
        if (alertLowTps || alertHighMemory) {
            startResourceMonitoring();
        }
        
        info("Admin alerts module enabled");
    }
    
    @Override
    protected void onDisable() {
        if (monitorTask != null) {
            monitorTask.cancel();
            monitorTask = null;
        }

        // Unregister events
        PlayerJoinEvent.getHandlerList().unregister(this);
        PlayerCommandPreprocessEvent.getHandlerList().unregister(this);
        BlockBreakEvent.getHandlerList().unregister(this);
        BlockPlaceEvent.getHandlerList().unregister(this);
        ServerCommandEvent.getHandlerList().unregister(this);
        
        info("Admin alerts module disabled");
    }
    
    private void loadConfiguration() {
        org.bukkit.configuration.ConfigurationSection config = getConfig();
        
        if (config == null) config = new org.bukkit.configuration.MemoryConfiguration();

        alertsChannelName = config.getString("alert-channel", "admin-alerts");
        dmAlerts = config.getBoolean("dm-alerts", true);
        cooldownMillis = Math.max(0, config.getInt("cooldown-minutes", 10)) * 60_000L;
        checkSeconds = Math.max(5, config.getInt("check-interval", 30));
        tpsThreshold = config.getDouble("tps-threshold", 15.0);
        memoryThreshold = config.getDouble("ram-threshold", 90.0);

        alertLowTps = config.getBoolean("alerts.low-tps", true);
        alertHighMemory = config.getBoolean("alerts.high-memory", true);
        alertOppedPlayers = config.getBoolean("alerts.operator-joins", true);
        alertIpChange = config.getBoolean("alerts.ip-change", true);
        alertMultipleLogins = config.getBoolean("alerts.multiple-accounts", true);
        alertSuspiciousCommands = config.getBoolean("alerts.commands", true);
        alertBlockMonitoring = config.getBoolean("alerts.blocks", true);

        suspiciousCommands = new HashSet<>();
        for (String command : config.contains("watched-commands") ? config.getStringList("watched-commands")
            : Arrays.asList("op", "deop", "stop", "reload", "restart", "ban", "ban-ip", "pardon", "whitelist",
                "gamemode", "gamerule", "difficulty")) {
            suspiciousCommands.add(command.toLowerCase(Locale.ROOT).replaceFirst("^/", ""));
        }
        monitoredBlocks = new HashSet<>();
        for (String name : config.contains("watched-blocks") ? config.getStringList("watched-blocks")
            : Arrays.asList("TNT", "BEDROCK", "COMMAND_BLOCK", "BARRIER")) {
            Material material = Material.matchMaterial(name);
            if (material == null) warning("Unknown block in watched-blocks: " + name);
            else monitoredBlocks.add(material);
        }
        
        debug("Alert channel: " + alertsChannelName);
    }
    
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        String ip = player.getAddress().getAddress().getHostAddress();
        
        // Check for OP status
        if (alertOppedPlayers && player.isOp()) {
            sendAlert(player.getName(), "OP Player Joined", 
                "**" + player.getName() + "** joined with OP permissions!", 
                alertColor);
        }
        
        // The address itself is never shown: it is private, and Discord keeps it forever
        String previousIp = playerToIp.put(player.getName(), ip);
        if (alertIpChange && previousIp != null && !previousIp.equals(ip)) {
            sendAlert(player.getName(), "IP Change Detected",
                "**" + player.getName() + "** logged in from a different IP address than before.",
                warningColor);
        }

        Set<String> playersOnIp = ipToPlayers.computeIfAbsent(ip, k -> ConcurrentHashMap.newKeySet());
        boolean newAccount = playersOnIp.add(player.getName());
        if (alertMultipleLogins && newAccount && playersOnIp.size() > 1) {
            sendAlert(String.join(",", playersOnIp), "Multiple Accounts Detected",
                "These accounts joined from the same IP address:\n" +
                playersOnIp.stream().sorted().map(name -> "• " + name).collect(Collectors.joining("\n")),
                warningColor);
        }
    }
    
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerCommand(PlayerCommandPreprocessEvent event) {
        if (!alertSuspiciousCommands || event.isCancelled()) return;
        
        Player player = event.getPlayer();
        String command = event.getMessage().substring(1); // Remove leading /
        String baseCommand = command.split(" ")[0].toLowerCase(Locale.ROOT).replaceFirst("^[^:]+:", "");
        
        // Check if command is suspicious
        if (suspiciousCommands.contains(baseCommand)) {
            sendAlert(player.getName() + command, "Suspicious Command", 
                "**" + player.getName() + "** executed: `/" + shown(command) + "`\n" +
                "Location: " + formatLocation(player.getLocation()), 
                alertColor);
        }
    }
    
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onServerCommand(ServerCommandEvent event) {
        if (!alertSuspiciousCommands) return;
        
        String command = event.getCommand();
        String baseCommand = command.split(" ")[0].toLowerCase(Locale.ROOT).replaceFirst("^[^:]+:", "");
        
        // Check if command is suspicious
        if (suspiciousCommands.contains(baseCommand)) {
            sendAlert(command, "Console Command", 
                "Console executed: `" + shown(command) + "`", 
                warningColor);
        }
    }
    
    @EventHandler(priority = EventPriority.MONITOR)
    public void onBlockBreak(BlockBreakEvent event) {
        if (!alertBlockMonitoring || event.isCancelled()) return;
        
        Player player = event.getPlayer();
        Material blockType = event.getBlock().getType();
        
        if (monitoredBlocks.contains(blockType)) {
            sendAlert(player.getName() + blockType, "Monitored Block Broken", 
                "**" + player.getName() + "** broke **" + blockType.name() + "**\n" +
                "Location: " + formatLocation(event.getBlock().getLocation()), 
                warningColor);
        }
    }
    
    @EventHandler(priority = EventPriority.MONITOR)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (!alertBlockMonitoring || event.isCancelled()) return;
        
        Player player = event.getPlayer();
        Material blockType = event.getBlock().getType();
        
        if (monitoredBlocks.contains(blockType)) {
            sendAlert(player.getName() + blockType, "Monitored Block Placed", 
                "**" + player.getName() + "** placed **" + blockType.name() + "**\n" +
                "Location: " + formatLocation(event.getBlock().getLocation()), 
                warningColor);
        }
    }
    
    private void startResourceMonitoring() {
        monitorTask = com.xreatlabs.xdiscordultimate.utils.SchedulerCompat.runTaskTimer(plugin, () -> {
                // Check TPS
                double tps = ServerPerformance.tps();
                if (alertLowTps && tps >= 0 && tps < tpsThreshold) {
                    sendAlert("", "Low TPS Warning", 
                        "Server TPS has dropped to **" + ServerPerformance.formatTps(tps, 2) + "**\n" +
                        "Players online: " + Bukkit.getOnlinePlayers().size(), 
                        alertColor);
                }
                
                // Check memory usage
                Runtime runtime = Runtime.getRuntime();
                long maxMemory = runtime.maxMemory() / 1024 / 1024;
                long totalMemory = runtime.totalMemory() / 1024 / 1024;
                long freeMemory = runtime.freeMemory() / 1024 / 1024;
                long usedMemory = totalMemory - freeMemory;
                double memoryPercent = (double) usedMemory / maxMemory * 100;
                
                // Java frees memory in steps, so a single high value is normal
                highMemoryChecks = memoryPercent > memoryThreshold ? highMemoryChecks + 1 : 0;
                if (alertHighMemory && highMemoryChecks >= 3) {
                    sendAlert("", "High Memory Usage", 
                        "Memory usage: **" + String.format("%.1f", memoryPercent) + "%**\n" +
                        "Used: " + usedMemory + "MB / " + maxMemory + "MB", 
                        alertColor);
                }
        }, 20L * 60, 20L * checkSeconds);
    }
    
    /** The command without passwords, private messages and IP addresses. */
    private static String shown(String command) {
        String text = CommandLogFilter.withoutAddresses(CommandLogFilter.redact(command)).replace('`', '\'');
        return text.length() > 1000 ? text.substring(0, 1000) + "..." : text;
    }

    /**
     * @param about what the alert is about. The same alert about the same thing waits for the cooldown.
     */
    private void sendAlert(String about, String title, String message, Color color) {
        // An alert that cannot be sent must not hold back the next one
        if (plugin.getDiscordManager() == null || !plugin.getDiscordManager().isReady()) return;
        int skipped = cooldown.trySend(title + "|" + about, System.currentTimeMillis());
        if (skipped < 0) return;

        net.dv8tion.jda.api.entities.MessageEmbed embed = new EmbedBuilder()
            .setColor(color)
            .setTitle(title)
            .setDescription(message + (skipped > 0 ? "\n\nHappened " + skipped + " more time(s) since the last alert." : ""))
            .setTimestamp(Instant.now())
            .setFooter("Admin Alert System", null)
            .build();

        TextChannel channel = getAlertsChannel();
        if (channel != null) {
            channel.sendMessageEmbeds(embed).queue(null, error -> warning("Could not post an alert: " + error.getMessage()));
        }
        if (!dmAlerts) return;
        for (String id : plugin.getAdminUtils().getAdminIDs()) {
            if (!id.matches("\\d{17,20}")) continue;
            plugin.getDiscordManager().getJDA().openPrivateChannelById(id)
                .flatMap(dm -> dm.sendMessageEmbeds(embed))
                .queue(null, error -> debug("Could not send an alert to " + id + ": " + error.getMessage()));
        }
    }
    
    private TextChannel getAlertsChannel() {
        if (plugin.getDiscordManager() == null || !plugin.getDiscordManager().isReady()) {
            return null;
        }
        
        if (alertsChannelName == null || alertsChannelName.isEmpty()) {
            return null;
        }
        
        // Try by ID first (if numeric)
        if (alertsChannelName.matches("\\d+")) {
            TextChannel channel = plugin.getDiscordManager().getTextChannelById(alertsChannelName);
            if (channel != null) {
                return channel;
            }
        }
        
        net.dv8tion.jda.api.entities.Guild guild = plugin.getDiscordManager().getMainGuild();
        if (guild == null) return null;
        
        return guild.getTextChannelsByName(alertsChannelName, true)
            .stream()
            .findFirst()
            .orElse(null);
    }
    
    private String formatLocation(Location loc) {
        return String.format("%s: %d, %d, %d",
            loc.getWorld().getName(),
            loc.getBlockX(),
            loc.getBlockY(),
            loc.getBlockZ()
        );
    }
    
}