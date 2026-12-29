package com.xreatlabs.xdiscordultimate.discord;

import com.xreatlabs.xdiscordultimate.utils.Vanish;
import com.xreatlabs.xdiscordultimate.XDiscordUltimate;
import com.xreatlabs.xdiscordultimate.utils.DiscordRateLimiter;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.JDABuilder;
import net.dv8tion.jda.api.entities.Activity;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.requests.GatewayIntent;
import net.dv8tion.jda.api.utils.ChunkingFilter;
import net.dv8tion.jda.api.utils.MemberCachePolicy;
import net.dv8tion.jda.api.utils.cache.CacheFlag;

import org.bukkit.Bukkit;
import org.bukkit.scheduler.BukkitTask;

import java.util.EnumSet;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import com.xreatlabs.xdiscordultimate.utils.SchedulerCompat;

public class DiscordManager {

    private final XDiscordUltimate plugin;
    private JDA jda;
    private Guild mainGuild;
    private boolean ready = false;
    private BukkitTask statusTask;
    private final DiscordRateLimiter rateLimiter;
    private DiscordListener discordListener;

    public DiscordManager(XDiscordUltimate plugin) {
        this.plugin = plugin;
        // Rate limiter: 50 requests per minute per channel, 5 per second burst
        this.rateLimiter = new DiscordRateLimiter(50, 5);
    }
    
    /**
     * Validate Discord bot token format
     * Discord tokens follow the pattern: base64_encoded_string.base64_encoded_string.base64_encoded_string
     * or for newer bot tokens: BASE64_CHARACTERS.BASE64_CHARACTERS.BASE64_CHARACTERS
     */
    private boolean isValidTokenFormat(String token) {
        if (token == null || token.isEmpty()) {
            return false;
        }

        // Check for placeholder values
        if (token.contains("YOUR_") || token.equals("REPLACE_WITH_YOUR_BOT_TOKEN") ||
            token.equals("BOT_TOKEN_HERE") || token.equals("token")) {
            return false;
        }

        // Discord bot tokens are typically 59+ characters with dots separating parts
        // Format: base64.base64.base64 (approximately 24.34.28 characters or similar)
        String[] parts = token.split("\\.");
        if (parts.length != 3) {
            return false;
        }

        // Each part should be base64-like (alphanumeric, +, /, =, -, _)
        // Discord token parts vary in length; the middle metadata section is often short
        for (String part : parts) {
            if (!part.matches("^[A-Za-z0-9+/=_\\-]+$")) {
                return false;
            }
        }

        return true;
    }

    /**
     * Initialize the Discord bot asynchronously. The JDA connection and blocking
     * awaitReady() call happen off the server thread, while the returned future is
     * completed on the main thread so callers can safely touch Bukkit state.
     */
    private boolean isDisallowedIntents(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            String message = current.getMessage();
            if (message != null) {
                String lower = message.toLowerCase();
                if (lower.contains("4014") || (lower.contains("intent") && lower.contains("allowed"))) {
                    return true;
                }
            }
            current = current.getCause();
        }
        return false;
    }

    public CompletableFuture<Boolean> initialize() {
        String token = plugin.getConfigManager().getBotToken();

        if (token == null || token.isEmpty()) {
            plugin.getLogger().severe("Discord bot token is not configured!");
            plugin.getLogger().severe("Please set 'discord.bot-token' in config.yml");
            return CompletableFuture.completedFuture(false);
        }

        if (!isValidTokenFormat(token)) {
            plugin.getLogger().severe("Invalid Discord bot token format!");
            plugin.getLogger().severe("Tokens should follow the format: BASE64.BASE64.BASE64");
            plugin.getLogger().severe("Get your token from: https://discord.com/developers/applications");
            plugin.getLogger().severe("Current token (first 10 chars): " +
                (token.length() > 10 ? token.substring(0, 10) + "..." : token));
            return CompletableFuture.completedFuture(false);
        }

        boolean useMembers = plugin.getConfig().getBoolean("discord.intents.members", true);
        boolean usePresences = plugin.getConfig().getBoolean("discord.intents.presences", false);
        boolean useMessageContent = plugin.getConfig().getBoolean("discord.intents.message-content", true);

        return CompletableFuture.supplyAsync(() -> {
            try {
                // Configure intents - presences are only needed for native booster detection
                EnumSet<GatewayIntent> intents = EnumSet.of(
                    GatewayIntent.GUILD_MESSAGES,
                    GatewayIntent.GUILD_MESSAGE_REACTIONS,
                    GatewayIntent.GUILD_VOICE_STATES,
                    GatewayIntent.GUILD_EMOJIS_AND_STICKERS,
                    GatewayIntent.DIRECT_MESSAGES
                );
                if (plugin.getConfigManager().isFeatureEnabled("chat-bridge")
                    && plugin.getConfig().getBoolean("features.chat-bridge.show-typing-indicator", true)) {
                    intents.add(GatewayIntent.GUILD_MESSAGE_TYPING);
                }
                if (useMembers) intents.add(GatewayIntent.GUILD_MEMBERS);
                if (usePresences) intents.add(GatewayIntent.GUILD_PRESENCES);
                if (useMessageContent) intents.add(GatewayIntent.MESSAGE_CONTENT);

                // Build JDA - only enable cache flags that have corresponding intents
                discordListener = new DiscordListener(plugin);
                JDABuilder builder = JDABuilder.createDefault(token)
                    .setActivity(Activity.playing("Minecraft"))
                    .setEnabledIntents(intents)
                    .enableCache(CacheFlag.VOICE_STATE, CacheFlag.EMOJI, CacheFlag.ROLE_TAGS)
                    .disableCache(CacheFlag.SCHEDULED_EVENTS) // Explicitly disable scheduled events cache
                    .addEventListeners(discordListener, new SetupPanel(plugin));
                if (useMembers) {
                    // Member chunking needs the Server Members intent
                    builder.setMemberCachePolicy(MemberCachePolicy.ALL)
                        .setChunkingFilter(ChunkingFilter.ALL);
                } else {
                    builder.setMemberCachePolicy(MemberCachePolicy.DEFAULT)
                        .setChunkingFilter(ChunkingFilter.NONE);
                }
                JDA builtJda = builder.build();

                // Wait for ready off the server thread
                builtJda.awaitReady();
                this.jda = builtJda;
                return true;
            } catch (Exception e) {
                if (isDisallowedIntents(e)) {
                    plugin.getLogger().severe("Discord rejected the bot's gateway intents (error 4014).");
                    plugin.getLogger().severe("Enable Server Members Intent, Presence Intent and Message Content Intent");
                    plugin.getLogger().severe("in the Discord Developer Portal (Bot tab), or turn off the ones you do");
                    plugin.getLogger().severe("not need under discord.intents in config.yml, then run /xdiscord reconnect.");
                } else {
                    plugin.getLogger().log(Level.SEVERE, "Failed to initialize Discord bot", e);
                }
                return false;
            }
        }).thenApplyAsync(success -> {
            if (!success || jda == null) {
                return false;
            }

            // Get main guild - try multiple methods
            String guildId = plugin.getConfigManager().getGuildId();

            // Clean up guild ID (remove quotes, spaces, etc.)
            if (guildId != null) {
                guildId = guildId.trim().replace("\"", "").replace("'", "");
            }

            plugin.getLogger().info("Attempting to connect to guild ID: " + guildId);

            if (guildId != null && !guildId.isEmpty() && !guildId.equals("YOUR_GUILD_ID")) {
                // Method 1: Direct lookup by ID
                mainGuild = jda.getGuildById(guildId);

                // Method 2: If not found, list available guilds for debugging
                if (mainGuild == null) {
                    plugin.getLogger().warning("Could not find guild with ID: " + guildId);
                    plugin.getLogger().info("Bot is connected to " + jda.getGuilds().size() + " guild(s):");
                    for (Guild g : jda.getGuilds()) {
                        plugin.getLogger().info("  - " + g.getName() + " (ID: " + g.getId() + ")");
                    }

                    // Method 3: If only in one guild, use that
                    if (jda.getGuilds().size() == 1) {
                        mainGuild = jda.getGuilds().get(0);
                        plugin.getLogger().info("Auto-selected the only available guild: " + mainGuild.getName());
                    }
                } else {
                    plugin.getLogger().info("Successfully connected to guild: " + mainGuild.getName());
                }
            } else {
                // No guild ID configured - try to auto-detect
                plugin.getLogger().warning("No guild ID configured!");
                if (jda.getGuilds().size() == 1) {
                    mainGuild = jda.getGuilds().get(0);
                    plugin.getLogger().info("Auto-selected guild: " + mainGuild.getName() + " (ID: " + mainGuild.getId() + ")");
                    plugin.getLogger().info("TIP: Add this to your config.yml: guild-id: \"" + mainGuild.getId() + "\"");
                } else if (jda.getGuilds().size() > 1) {
                    plugin.getLogger().warning("Bot is in multiple guilds. Please set 'guild-id' in config.yml:");
                    for (Guild g : jda.getGuilds()) {
                        plugin.getLogger().warning("  - " + g.getName() + " (ID: " + g.getId() + ")");
                    }
                } else {
                    plugin.getLogger().severe("Bot is not in any guilds! Invite the bot to your Discord server first.");
                }
            }

            // Update activity
            updateActivity();

            // Start status update task (every 60 seconds)
            startStatusUpdater();

            ready = true;
            plugin.getLogger().info("Discord bot connected successfully!");
            
            // Register slash commands now that mainGuild is resolved
            if (discordListener != null) {
                discordListener.registerSlashCommands();
            }
            
            return true;
        }, command -> SchedulerCompat.runTask(plugin, command));
    }
    
    /**
     * Start the status updater task
     */
    private void startStatusUpdater() {
        if (statusTask != null) {
            statusTask.cancel();
        }
        statusTask = SchedulerCompat.runTaskTimerAsync(plugin, () -> {
            updateActivity();
        }, 1200L, 1200L); // Every 60 seconds
    }
    
    /**
     * Shutdown the Discord bot
     */
    public void shutdown() {
        if (statusTask != null) {
            statusTask.cancel();
            statusTask = null;
        }
        if (jda != null) {
            jda.shutdown();
            ready = false;
            plugin.getLogger().info("Discord bot disconnected");
        }
        rateLimiter.clear();
    }

    /**
     * Send a message to a channel with rate limiting.
     * @param channelId Discord channel ID
     * @param message Message content
     * @return CompletableFuture that completes when sent
     */
    public CompletableFuture<Boolean> sendMessage(String channelId, String message) {
        if (!rateLimiter.tryAcquire("channel:" + channelId)) {
            plugin.getLogger().fine("Rate limit reached for channel: " + channelId);
            return CompletableFuture.completedFuture(false);
        }

        if (jda == null || !ready) {
            return CompletableFuture.completedFuture(false);
        }

        try {
            TextChannel channel = jda.getTextChannelById(channelId);
            if (channel == null) {
                return CompletableFuture.completedFuture(false);
            }

            CompletableFuture<Boolean> future = new CompletableFuture<>();
            channel.sendMessage(message).queue(
                success -> future.complete(true),
                error -> {
                    future.complete(false);
                    // Reset rate limiter on rate limit error
                    if (error.toString().contains("429")) {
                        rateLimiter.reset("channel:" + channelId);
                    }
                }
            );
            return future;
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING, "Failed to send message to channel " + channelId, e);
            return CompletableFuture.completedFuture(false);
        }
    }

    /**
     * Get the rate limiter for external use
     */
    public DiscordRateLimiter getRateLimiter() {
        return rateLimiter;
    }
    
    /**
     * Update bot activity
     */
    public void updateActivity() {
        if (jda == null) return;
        
        String type = plugin.getConfig().getString("discord.activity.type", "PLAYING");
        String text = plugin.getConfig().getString("discord.activity.text", "Minecraft");
        
        // Replace placeholders
        text = text.replace("%players%", String.valueOf(Vanish.visiblePlayers().size()));
        text = text.replace("%max%", String.valueOf(plugin.getServer().getMaxPlayers()));
        
        Activity activity;
        switch (type.toUpperCase()) {
            case "WATCHING":
                activity = Activity.watching(text);
                break;
            case "LISTENING":
                activity = Activity.listening(text);
                break;
            case "COMPETING":
                activity = Activity.competing(text);
                break;
            default:
                activity = Activity.playing(text);
                break;
        }
        
        jda.getPresence().setActivity(activity);
    }
    
    /**
     * Get JDA instance
     */
    public JDA getJDA() {
        return jda;
    }
    
    /**
     * Get main guild
     */
    public Guild getMainGuild() {
        return mainGuild;
    }
    
    /**
     * Register the slash commands again after modules were enabled or disabled
     */
    public void refreshSlashCommands() {
        if (discordListener != null) {
            discordListener.registerSlashCommands();
        }
    }

    /**
     * Check if bot is ready
     */
    public boolean isReady() {
        return ready && jda != null && jda.getStatus() == JDA.Status.CONNECTED;
    }

    /**
     * Get text channel by ID
     */
    public TextChannel getTextChannelById(String id) {
        if (jda == null || id == null || id.isEmpty() || id.startsWith("YOUR_")) {
            return null;
        }
        try {
            return jda.getTextChannelById(id);
        } catch (NumberFormatException e) {
            plugin.getLogger().warning("'" + id + "' is not a valid Discord channel ID. Please check your config.yml.");
            return null;
        }
    }

    /** Whether a channel is the one a setting names, by ID or by name. */
    public static boolean isChannel(net.dv8tion.jda.api.entities.channel.Channel channel, String idOrName) {
        if (idOrName == null || idOrName.isEmpty()) return false;
        return channel.getId().equals(idOrName) || channel.getName().equalsIgnoreCase(idOrName);
    }

    /** Like {@link #findTextChannel}, but also finds announcement channels. */
    public net.dv8tion.jda.api.entities.channel.middleman.GuildMessageChannel findMessageChannel(String idOrName) {
        TextChannel text = findTextChannel(idOrName);
        Guild guild = getMainGuild();
        if (text != null || guild == null || idOrName == null || idOrName.trim().isEmpty()) return text;
        String value = idOrName.trim();
        if (value.matches("\\d{17,19}")) return guild.getNewsChannelById(value);
        return guild.getNewsChannelsByName(value, true).stream().findFirst().orElse(null);
    }

    /**
     * Find a text channel in the main server by ID or by name.
     */
    public TextChannel findTextChannel(String idOrName) {
        if (idOrName == null || idOrName.trim().isEmpty() || !isReady()) return null;
        String value = idOrName.trim();
        Guild guild = getMainGuild();
        if (guild == null) return null;
        // 20 digits can be too large for an ID, which JDA answers with an exception
        if (value.matches("\\d{17,19}")) {
            TextChannel byId = guild.getTextChannelById(value);
            if (byId != null) return byId;
        }
        return guild.getTextChannelsByName(value, true).stream().findFirst().orElse(null);
    }

    public TextChannel getConsoleChannel() {
        String channelId = plugin.getConfig().getString("discord-console.channel-id");
        if (channelId == null || channelId.isEmpty()) {
            // Try discord.channels.console as fallback
            channelId = plugin.getConfig().getString("discord.channels.console", "");
        }
        return getTextChannelById(channelId);
    }

    // ============================================
    // CONFIGURED CHANNEL HELPERS
    // ============================================

    /**
     * Generic channel getter by config path
     * @param configPath The configuration path (e.g., "discord.channels.chat")
     * @return The TextChannel or null if not found
     */
    public TextChannel getChannel(String configPath) {
        String channelId = plugin.getConfig().getString(configPath, "");
        return getTextChannelById(channelId);
    }

    /**
     * Get the welcome channel for new Discord members
     */
    public TextChannel getWelcomeChannel() {
        return getChannel("discord.channels.welcome");
    }

    /**
     * Get the logs channel for server logs
     */
    public TextChannel getLogsChannel() {
        return getChannel("discord.channels.logs");
    }

    /**
     * Get the chat channel for Minecraft <-> Discord chat
     */
    public TextChannel getChatChannel() {
        return getChannel("discord.channels.chat");
    }

    /**
     * Get the events channel for player join/leave/death
     */
    public TextChannel getEventsChannel() {
        return getChannel("discord.channels.events");
    }

    /**
     * Get the tickets channel
     */
    public TextChannel getTicketsChannel() {
        return getChannel("discord.channels.tickets");
    }

    /**
     * Get the moderation channel for reports and mod logs
     */
    public TextChannel getModerationChannel() {
        return getChannel("discord.channels.moderation");
    }
    
    /**
     * Log which channels are configured (for debugging)
     */
    public void logConfiguredChannels() {
        plugin.getLogger().info("=== Configured Discord Channels ===");
        logChannel("welcome", getWelcomeChannel());
        logChannel("logs", getLogsChannel());
        logChannel("chat", getChatChannel());
        logChannel("events", getEventsChannel());
        logChannel("console", getConsoleChannel());
        logChannel("tickets", getTicketsChannel());
        logChannel("moderation", getModerationChannel());
        plugin.getLogger().info("===================================");
    }
    
    private void logChannel(String name, TextChannel channel) {
        if (channel != null) {
            plugin.getLogger().info("  " + name + ": #" + channel.getName() + " (" + channel.getId() + ")");
        } else {
            String configId = plugin.getConfig().getString("discord.channels." + name, "");
            if (configId != null && !configId.isEmpty()) {
                plugin.getLogger().warning("  " + name + ": INVALID ID '" + configId + "' - channel not found!");
            } else {
                plugin.getLogger().info("  " + name + ": Not configured");
            }
        }
    }
}