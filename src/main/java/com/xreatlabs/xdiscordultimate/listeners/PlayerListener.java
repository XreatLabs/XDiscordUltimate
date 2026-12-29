package com.xreatlabs.xdiscordultimate.listeners;

import com.xreatlabs.xdiscordultimate.utils.Vanish;
import com.xreatlabs.xdiscordultimate.XDiscordUltimate;
import com.xreatlabs.xdiscordultimate.modules.chatbridge.ChatBridgeModule;
import com.xreatlabs.xdiscordultimate.modules.verification.VerificationModule;
import com.xreatlabs.xdiscordultimate.utils.CommandLogFilter;
import com.xreatlabs.xdiscordultimate.utils.EmbedUtils;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerAdvancementDoneEvent;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public class PlayerListener implements Listener {
    
    private final XDiscordUltimate plugin;
    private final Map<UUID, Long> joinTimes;
    private final java.util.Set<UUID> quitVanished = new java.util.HashSet<>();
    
    public PlayerListener(XDiscordUltimate plugin) {
        this.plugin = plugin;
        this.joinTimes = new HashMap<>();
    }
    
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        boolean isFirstJoin = !player.hasPlayedBefore();
        
        // Track join time for playtime calculation
        joinTimes.put(player.getUniqueId(), System.currentTimeMillis());
        
        // Update player stats
        plugin.getDatabaseManager().updatePlayerStats(player.getUniqueId(), "joins", 1);
        
        // Check verification requirement
        if (plugin.getConfigManager().isFeatureEnabled("verification")) {
            VerificationModule verificationModule = plugin.getModuleManager().getModule(VerificationModule.class);
            if (verificationModule != null) {
                verificationModule.handlePlayerJoin(player);
            }
        }
        
        // Send join message to Discord (with delay to ensure modules are ready)
        new BukkitRunnable() {
            @Override
            public void run() {
                ChatBridgeModule chatBridge = plugin.getModuleManager().getModule(ChatBridgeModule.class);
                if (chatBridge != null && !Vanish.isVanished(player)) {
                    chatBridge.sendJoinMessage(player);
                }
            }
        }.runTaskLater(plugin, 20L); // 1 second delay
        
        // Log first join
        if (isFirstJoin && plugin.getConfig().getBoolean("general.debug", false)) {
            plugin.getLogger().info("First time player joined: " + player.getName());
        }
        
        // Welcome message for new players
        if (isFirstJoin) {
            new BukkitRunnable() {
                @Override
                public void run() {
                    if (player.isOnline()) {
                        player.sendMessage(plugin.getMessageManager().colorize("<gradient:#55FFFF:#5555FF>━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━</gradient>"));
                        player.sendMessage(plugin.getMessageManager().colorize("  <rainbow>Welcome to the Server!</rainbow>"));
                        player.sendMessage(plugin.getMessageManager().colorize(""));
                        player.sendMessage(plugin.getMessageManager().colorize("  &7Thank you for joining us!"));
                        player.sendMessage(plugin.getMessageManager().colorize("  &7Use &e/verify &7to link Discord"));
                        player.sendMessage(plugin.getMessageManager().colorize("  &7Use &e/discordhelp &7for more info"));
                        player.sendMessage(plugin.getMessageManager().colorize("<gradient:#55FFFF:#5555FF>━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━</gradient>"));
                    }
                }
            }.runTaskLater(plugin, 60L); // 3 second delay
        }
    }
    
    /** Vanish plugins may forget the player before the normal quit handler runs. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onPlayerQuitFirst(PlayerQuitEvent event) {
        if (Vanish.isVanished(event.getPlayer())) quitVanished.add(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        
        // Calculate and update playtime
        if (joinTimes.containsKey(uuid)) {
            long joinTime = joinTimes.remove(uuid);
            long playtime = (System.currentTimeMillis() - joinTime) / 60000; // Convert to minutes
            
            if (playtime > 0) {
                plugin.getDatabaseManager().updatePlayerStats(uuid, "playtime_minutes", (int) playtime);
            }
        }
        
        // Send leave message to Discord
        ChatBridgeModule chatBridge = plugin.getModuleManager().getModule(ChatBridgeModule.class);
        if (chatBridge != null && !quitVanished.remove(uuid)) {
            chatBridge.sendLeaveMessage(player);
        }
        
        // Update last seen
        plugin.getDatabaseManager().updateLastSeen(uuid);
    }
    
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerDeath(PlayerDeathEvent event) {
        Player player = event.getEntity();
        String deathMessage = event.getDeathMessage();
        
        // Update death count
        plugin.getDatabaseManager().updatePlayerStats(player.getUniqueId(), "deaths", 1);
        
        // Send death message to Discord
        if (deathMessage != null && !deathMessage.isEmpty() && !Vanish.isVanished(player)) {
            ChatBridgeModule chatBridge = plugin.getModuleManager().getModule(ChatBridgeModule.class);
            if (chatBridge != null) {
                chatBridge.sendDeathMessage(player, deathMessage);
            }
        }
        
        if (plugin.getConfig().getBoolean("general.debug", false)) {
            plugin.getLogger().info("Player death: " + deathMessage);
        }
    }
    
    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerAdvancement(PlayerAdvancementDoneEvent event) {
        if (!plugin.getConfig().getBoolean("features.server-logging.enabled", true) || !plugin.getConfig().getBoolean("features.server-logging.log-advancements", true)) {
            return;
        }

        Player player = event.getPlayer();
        String advancementKey = event.getAdvancement().getKey().getKey();

        // Only process significant advancements (not recipes)
        if (advancementKey.contains("recipes/") || Vanish.isVanished(player)) {
            return;
        }

        plugin.getLogger().info(player.getName() + " earned advancement: " + advancementKey);

        // Send advancement notification to Discord
        String advancementName = formatAdvancementName(advancementKey);
        String message = plugin.getConfig().getString("features.server-logging.advancement-message", "🏆 **%player%** has made the advancement **[%advancement%]**")
                .replace("%player%", player.getName())
                .replace("%advancement%", advancementName);

        ChatBridgeModule chatBridge = plugin.getModuleManager().getModule(ChatBridgeModule.class);
        if (chatBridge != null) {
            chatBridge.sendLogMessage(message, EmbedUtils.WARNING);
        }
    }

    private String formatAdvancementName(String key) {
        // Convert advancement key to readable name
        String[] parts = key.split("/");
        String name = parts[parts.length - 1];
        
        // Replace underscores with spaces and capitalize
        name = name.replace("_", " ");
        String[] words = name.split(" ");
        StringBuilder formatted = new StringBuilder();
        
        for (String word : words) {
            if (formatted.length() > 0) {
                formatted.append(" ");
            }
            formatted.append(word.substring(0, 1).toUpperCase())
                    .append(word.substring(1).toLowerCase());
        }
        
        return formatted.toString();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlayerCommand(org.bukkit.event.player.PlayerCommandPreprocessEvent event) {
        if (!plugin.getConfig().getBoolean("features.server-logging.enabled", true) || !plugin.getConfig().getBoolean("features.server-logging.log-commands", true)) {
            return;
        }

        Player player = event.getPlayer();
        String command = event.getMessage();

        if (!CommandLogFilter.shouldLog(command,
                plugin.getConfig().getStringList("features.server-logging.ignored-commands"))) {
            return;
        }

        String message = plugin.getConfig().getString("features.server-logging.command-message", "```[%timestamp%] %player% used command: %command%```")
                .replace("%player%", player.getName())
                .replace("%command%", command.replace("`", "'"))
                .replace("%timestamp%", new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new java.util.Date()));

        ChatBridgeModule chatBridge = plugin.getModuleManager().getModule(ChatBridgeModule.class);
        if (chatBridge != null) {
            chatBridge.sendLogMessage(message, null);
        }
    }
}