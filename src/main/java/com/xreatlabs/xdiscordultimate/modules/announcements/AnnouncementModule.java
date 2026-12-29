package com.xreatlabs.xdiscordultimate.modules.announcements;

import net.dv8tion.jda.api.entities.channel.middleman.GuildMessageChannel;
import com.xreatlabs.xdiscordultimate.XDiscordUltimate;
import com.xreatlabs.xdiscordultimate.modules.Module;
import com.xreatlabs.xdiscordultimate.utils.ColorUtils;
import com.xreatlabs.xdiscordultimate.utils.EmbedUtils;
import com.xreatlabs.xdiscordultimate.utils.SchedulerCompat;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.emoji.Emoji;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.Commands;
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData;
import net.dv8tion.jda.api.interactions.commands.build.SubcommandData;
import net.dv8tion.jda.api.interactions.components.buttons.Button;
import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Sound;
import org.bukkit.boss.BarColor;
import org.bukkit.boss.BarStyle;
import org.bukkit.boss.BossBar;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.awt.Color;
import java.time.Instant;
import java.util.*;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

public class AnnouncementModule extends Module implements Listener {
    
    // Announcement types
    private final Map<String, Announcement> announcements = new ConcurrentHashMap<>();
    private final Map<String, BukkitTask> scheduledAnnouncements = new ConcurrentHashMap<>();
    private final Set<UUID> mutedPlayers = ConcurrentHashMap.newKeySet();
    
    // Configuration
    private String announcementChannel;
    private boolean enableAutoAnnouncements;
    private boolean enableJoinAnnouncements;
    private boolean enableDiscordSync;
    private String announcementSound;
    private Set<String> display = Collections.singleton("bossbar");
    private String prefix;
    private int titleFadeIn;
    private int titleStay;
    private int titleFadeOut;
    private String discordColor;
    private java.time.ZoneId timezone;
    private boolean bossBarShimmer;
    private Color shimmerFrom;
    private Color shimmerTo;
    private BukkitTask clockTask;
    private AnnouncementClock clock;
    private final Set<String> missingChannels = ConcurrentHashMap.newKeySet();
    private boolean bossBarEnabled;
    private int bossBarSeconds;
    private BarColor bossBarColor;
    private BarStyle bossBarStyle;
    private final Map<UUID, ActiveBossBar> bossBars = new ConcurrentHashMap<>();
    private BukkitTask bossBarTask;
    
    public AnnouncementModule(XDiscordUltimate plugin) {
        super(plugin);
    }
    
    @Override
    public String getName() {
        return "Announcements";
    }
    
    @Override
    public String getDescription() {
        return "Comprehensive announcement broadcasting system with scheduling";
    }
    
    @Override
    protected void onEnable() {
        loadConfiguration();
        loadAnnouncements();
        
        // Register events
        Bukkit.getPluginManager().registerEvents(this, plugin);
        
        // Start auto announcements
        if (enableAutoAnnouncements) {
            startAutoAnnouncements();
        }
        
        info("Announcements module enabled with " + announcements.size() + " announcements");
    }
    
    @Override
    protected void onDisable() {
        // Cancel all scheduled tasks
        scheduledAnnouncements.values().forEach(BukkitTask::cancel);
        scheduledAnnouncements.clear();
        
        if (clockTask != null) {
            clockTask.cancel();
            clockTask = null;
        }
        org.bukkit.event.HandlerList.unregisterAll(this);

        // Remove any boss bars that are still showing
        if (bossBarTask != null) {
            bossBarTask.cancel();
            bossBarTask = null;
        }
        for (ActiveBossBar active : bossBars.values()) {
            active.bar.removeAll();
        }
        bossBars.clear();

        info("Announcements module disabled");
    }

    @Override
    public List<SlashCommandData> getSlashCommands() {
        return Collections.singletonList(
            Commands.slash("announcement", "Server announcements")
                .addSubcommands(
                    new SubcommandData("list", "View scheduled announcements"),
                    new SubcommandData("send", "Send a custom announcement")
                        .addOption(OptionType.STRING, "message", "Announcement message", true)
                        .addOption(OptionType.STRING, "title", "Announcement title", false),
                    new SubcommandData("test", "Send a test announcement to verify the module is working")
                )
        );
    }

    @Override
    public boolean handleSlashCommand(SlashCommandInteractionEvent event) {
        if (!"announcement".equals(event.getName())) {
            return false;
        }

        String subcommand = event.getSubcommandName();
        if ("list".equals(subcommand)) {
            listAnnouncementsSlash(event);
            return true;
        }

        if ("send".equals(subcommand)) {
            sendAnnouncementSlash(event);
            return true;
        }

        if ("test".equals(subcommand)) {
            handleTestSlash(event);
            return true;
        }

        return false;
    }

    private void handleTestSlash(SlashCommandInteractionEvent event) {
        Member member = event.getMember();
        if (member == null || !canSendAnnouncements(member)) {
            event.reply("You don't have permission to send test announcements!").setEphemeral(true).queue();
            return;
        }

        event.reply("📣 Sending test announcement...").setEphemeral(true).queue();
        String testMessage = "This is a **test announcement** from XDiscordUltimate. "
            + "If you can see this in Minecraft chat and the configured Discord channel, "
            + "the announcement module is working correctly!";
        makeAnnouncement(null, "Test Announcement", testMessage);
        info("Test announcement dispatched by " + event.getUser().getName());
    }

    @Override
    public boolean handleTextCommand(MessageReceivedEvent event, String command, String args) {
        if (!"announcement".equals(command)) {
            return false;
        }

        String trimmed = args.trim();
        String subcommand = trimmed.isEmpty() ? "list" : trimmed.split(" ", 2)[0].toLowerCase();
        String subArgs = trimmed.isEmpty() ? "" : (trimmed.split(" ", 2).length > 1 ? trimmed.split(" ", 2)[1] : "");

        if ("list".equals(subcommand)) {
            event.getChannel().sendMessageEmbeds(buildAnnouncementsListEmbed().build()).queue();
            return true;
        }

        if ("send".equals(subcommand)) {
            sendAnnouncementText(event, subArgs.trim());
            return true;
        }

        event.getMessage().reply("Usage: `!announcement list` or `!announcement send <message>`").queue();
        return true;
    }

    private void sendAnnouncementText(MessageReceivedEvent event, String args) {
        if (args.trim().isEmpty()) {
            event.getMessage().reply("Usage: `!announcement send <message>`").queue();
            return;
        }

        Member member = event.getMember();
        if (member == null || !canSendAnnouncements(member)) {
            event.getMessage().reply("You don't have permission to send announcements!").queue();
            return;
        }

        makeAnnouncement(null, "Announcement", args.trim());
        event.getMessage().reply("Announcement sent to all players!").queue();
    }

    private boolean canSendAnnouncements(Member member) {
        return mayAnnounce(plugin.getConfig(), member);
    }

    /** Whether a Discord member may send announcements. An empty list of roles means only the adminIDs. */
    public static boolean mayAnnounce(org.bukkit.configuration.Configuration config, Member member) {
        if (config.getStringList("adminIDs").contains(member.getId())) return true;
        return allowedRoles(config).stream()
            .anyMatch(role -> com.xreatlabs.xdiscordultimate.utils.DiscordRoles.hasAny(member, role));
    }

    static List<String> allowedRoles(org.bukkit.configuration.Configuration config) {
        List<String> defaults = Arrays.asList("admin", "moderator", "staff");
        String path = "features.announcements.allowed-roles";
        List<String> roles = config.contains(path) ? config.getStringList(path) : defaults;
        // Before 1.5 the setting was somewhere else. Updating adds the new one with its default value.
        List<String> old = config.getStringList("announcements.allowed-roles");
        return roles.equals(defaults) && !old.isEmpty() ? old : roles;
    }

    private void listAnnouncementsSlash(SlashCommandInteractionEvent event) {
        event.replyEmbeds(buildAnnouncementsListEmbed().build()).setEphemeral(true).queue();
    }

    private EmbedBuilder buildAnnouncementsListEmbed() {
        EmbedBuilder embed = new EmbedBuilder()
            .setTitle("📢 Scheduled Announcements")
            .setColor(EmbedUtils.PREMIUM)
            .setFooter("XDiscordUltimate • " + announcements.size() + " announcement(s) configured", null)
            .setTimestamp(Instant.now());

        if (announcements.isEmpty()) {
            embed.setDescription("No scheduled announcements configured.\nUse `/announcement test` to test the module.");
            plugin.getEmbedUtils().applyStyle("announcement", embed);
            return embed;
        }

        for (Announcement announcement : announcements.values()) {
            String status = announcement.enabled ? "✅" : "❌";
            String destinations = (announcement.sendToMinecraft ? "MC " : "")
                + (announcement.sendToDiscord ? "Discord" : "");
            if (destinations.isEmpty()) destinations = "None";

            String fieldName = status + " " + announcement.id + " - "
                + (announcement.title.isEmpty() ? "(no title)" : announcement.title);
            String fieldValue = "When: `" + announcement.scheduleText() + "` • "
                + "Targets: `" + destinations + "` • "
                + "Messages: `" + announcement.messages.size() + "`";
            embed.addField(fieldName, fieldValue, false);
        }

        return embed;
    }

    private void sendAnnouncementSlash(SlashCommandInteractionEvent event) {
        Member member = event.getMember();
        if (member == null || !canSendAnnouncements(member)) {
            event.reply("You don't have permission to send announcements!").setEphemeral(true).queue();
            return;
        }

        String message = event.getOption("message").getAsString();
        String title = event.getOption("title") != null ? event.getOption("title").getAsString() : "Announcement";
        makeAnnouncement(null, title, message);
        event.reply("Announcement sent!").setEphemeral(true).queue();
    }
    
    private void loadConfiguration() {
        org.bukkit.configuration.ConfigurationSection config = getConfig();
        
        if (config == null) config = new org.bukkit.configuration.MemoryConfiguration();

        announcementChannel = config.getString("default-channel", "announcements");
        enableAutoAnnouncements = true;
        enableJoinAnnouncements = true;
        enableDiscordSync = config.getBoolean("send-to-discord", false);
        discordColor = config.getString("discord-color", "#FFD700");

        display = new HashSet<>();
        for (String place : config.contains("display") ? config.getStringList("display") : Collections.singletonList("bossbar")) {
            display.add(place.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", ""));
        }
        prefix = config.getString("prefix", "");
        titleFadeIn = config.getInt("title-fade-in", 10);
        titleStay = config.getInt("title-stay", 100);
        titleFadeOut = config.getInt("title-fade-out", 20);
        announcementSound = config.getString("sound", "ENTITY_EXPERIENCE_ORB_PICKUP");

        bossBarEnabled = config.getBoolean("boss-bar.enabled", true);
        bossBarSeconds = Math.max(3, config.getInt("boss-bar.seconds", 10));
        bossBarColor = parseBarColor(config.getString("boss-bar.color", "BLUE"));
        bossBarStyle = parseBarStyle(config.getString("boss-bar.style", "SOLID"));
        bossBarShimmer = config.getBoolean("boss-bar.shimmer", true);
        List<String> shimmer = config.getStringList("boss-bar.shimmer-colors");
        shimmerFrom = plugin.getEmbedUtils().parseColor(shimmer.size() > 1 ? shimmer.get(0) : "", new Color(255, 140, 0));
        shimmerTo = plugin.getEmbedUtils().parseColor(shimmer.size() > 1 ? shimmer.get(1) : "", new Color(255, 240, 150));

        timezone = java.time.ZoneId.systemDefault();
        String zone = config.getString("timezone", "");
        if (zone != null && !zone.trim().isEmpty()) {
            try {
                timezone = java.time.ZoneId.of(zone.trim());
            } catch (java.time.DateTimeException e) {
                warning("Unknown timezone '" + zone + "', using " + timezone + ". Use a name like Europe/Berlin.");
            }
        }
        debug("Announcement channel: " + announcementChannel);
    }
    
    private void loadAnnouncements() {
        org.bukkit.configuration.ConfigurationSection config = getConfig();
        announcements.clear();
        loadMutedPlayers(config);
        
        // First try to load from "scheduled" section (new format)
        ConfigurationSection section = config != null ? config.getConfigurationSection("scheduled") : null;
        
        // Fallback to "announcements" section (old format)
        if (section == null && config != null) {
            section = config.getConfigurationSection("announcements");
        }
        
        if (section == null) {
            info("No announcements configured.");
            return;
        }
        
        for (String key : section.getKeys(false)) {
            ConfigurationSection announcementSection = section.getConfigurationSection(key);
            if (announcementSection == null) continue;
            
            Announcement announcement = Announcement.load(key, announcementSection, discordColor);
            for (String time : announcement.invalidTimes) {
                warning("Announcement '" + key + "' has a time that is not understood: '" + time + "'. Use \"18:00\" or \"sat 18:00\".");
            }
            announcements.put(key, announcement);
            debug("Loaded announcement: " + key + " (MC: " + announcement.sendToMinecraft + ", Discord: " + announcement.sendToDiscord + ")");
        }
    }
    
    private void startAutoAnnouncements() {
        for (Announcement announcement : announcements.values()) {
            startInterval(announcement);
        }
        clock = new AnnouncementClock(timezone, Instant.now());
        clockTask = SchedulerCompat.runTaskTimer(plugin, this::sendTimed, 20L, 20L);
    }

    private void startInterval(Announcement announcement) {
        if (!announcement.enabled || announcement.interval <= 0) return;
        scheduledAnnouncements.put(announcement.id, SchedulerCompat.runTaskTimer(plugin,
            () -> broadcastAnnouncement(announcement), 20L * announcement.interval, 20L * announcement.interval));
    }

    private void sendTimed() {
        for (java.time.LocalDateTime minute : clock.advance(Instant.now())) {
            for (Announcement announcement : announcements.values()) {
                if (!announcement.enabled || announcement.times.stream().noneMatch(time -> time.matches(minute))) continue;
                try {
                    broadcastAnnouncement(announcement);
                } catch (RuntimeException e) { // The other announcements of this minute are still sent
                    warning("Could not send the announcement '" + announcement.id + "': " + e);
                }
            }
        }
    }
    
    @EventHandler
    public void onPlayerJoin(PlayerJoinEvent event) {
        if (!enableJoinAnnouncements) return;
        
        Player player = event.getPlayer();
        
        // Send welcome announcement after a short delay
        SchedulerCompat.runTaskLater(plugin, () -> {
            if (player.isOnline()) {
                Announcement welcome = announcements.get("welcome");
                if (welcome != null && welcome.enabled) {
                    sendAnnouncementToPlayer(player, welcome, welcome.nextMessages());
                }
            }
        }, 60L); // 3 seconds delay
    }
    
    /**
     * Make a custom announcement (broadcasts to both Minecraft and Discord)
     */
    public void makeAnnouncement(Player sender, String title, String message) {
        makeAnnouncement(sender, title, message, true, true);
    }
    
    /**
     * Make a custom announcement with control over destinations
     * @param sender The player sending the announcement (can be null)
     * @param title The announcement title
     * @param message The announcement message (use \\n for new lines)
     * @param toMinecraft Send to Minecraft players
     * @param toDiscord Send to Discord channel
     */
    public void makeAnnouncement(Player sender, String title, String message, boolean toMinecraft, boolean toDiscord) {
        toDiscord = toDiscord && enableDiscordSync;
        List<String> messages = Arrays.asList(message.split("\\\\n"));
        
        Announcement customAnnouncement = new Announcement("custom");
        customAnnouncement.title = title;
        customAnnouncement.messages = messages;
        customAnnouncement.sendToMinecraft = toMinecraft;
        customAnnouncement.sendToDiscord = toDiscord;
        customAnnouncement.discordColor = discordColor;
        
        broadcastAnnouncement(customAnnouncement);
        
        if (sender != null) {
            String destinations = "";
            if (toMinecraft && toDiscord) destinations = "Minecraft & Discord";
            else if (toMinecraft) destinations = "Minecraft only";
            else if (toDiscord) destinations = "Discord only";
            plugin.getMessageManager().sendRawMessage(sender, "&aAnnouncement sent to " + destinations + "!");
        }
    }
    
    /**
     * Broadcast a scheduled announcement
     */
    public void broadcastScheduledAnnouncement(String announcementId) {
        Announcement announcement = announcements.get(announcementId);
        if (announcement == null) {
            warning("Announcement not found: " + announcementId);
            return;
        }
        
        broadcastAnnouncement(announcement);
    }
    
    private void broadcastAnnouncement(Announcement announcement) {
        List<String> messages = announcement.nextMessages();
        // Send to Minecraft (if enabled for this announcement)
        if (announcement.sendToMinecraft) {
            sendMinecraftAnnouncement(announcement, messages);
        }

        // Send to Discord (if enabled for this announcement)
        if (enableDiscordSync && announcement.sendToDiscord) {
            sendDiscordAnnouncement(announcement, messages);
        }

        info("Delivered announcement '" + announcement.id + "'"
            + " (MC=" + (announcement.sendToMinecraft)
            + ", Discord=" + (enableDiscordSync && announcement.sendToDiscord) + ")");
    }
    
    private void sendMinecraftAnnouncement(Announcement announcement, List<String> messages) {
        for (Player player : Bukkit.getOnlinePlayers()) {
            sendAnnouncementToPlayer(player, announcement, messages);
        }
    }

    private void sendAnnouncementToPlayer(Player player, Announcement announcement, List<String> messages) {
        if (mutedPlayers.contains(player.getUniqueId())) return;
        if (announcement.permission != null && !player.hasPermission(announcement.permission)) return;

        playSound(player, announcement.sound != null ? announcement.sound : announcementSound);

        String title = announcement.title == null ? "" : announcement.title;
        String text = String.join(" ", messages);
        if (display.contains("chat")) {
            if (!title.isEmpty()) player.sendMessage(ColorUtils.parse(prefix + title));
            for (String message : messages) {
                player.sendMessage(ColorUtils.parse(title.isEmpty() ? prefix + message : message));
            }
        }
        if (display.contains("title")) {
            player.sendTitle(ColorUtils.parse(title), ColorUtils.parse(text), titleFadeIn, titleStay, titleFadeOut);
        }
        if (display.contains("actionbar")) {
            player.spigot().sendMessage(net.md_5.bungee.api.ChatMessageType.ACTION_BAR,
                net.md_5.bungee.api.chat.TextComponent.fromLegacyText(ColorUtils.parse((title + " " + text).trim())));
        }
        if (display.contains("bossbar")) {
            showBossBar(player, (title + " " + text).trim(),
                announcement.bossBarColor != null ? parseBarColor(announcement.bossBarColor) : bossBarColor);
        }
    }

    /** Sound is an enum on older servers and an interface on newer ones, so look the name up. */
    private void playSound(Player player, String name) {
        if (name == null || name.trim().isEmpty()) return;
        try {
            if (name.contains(".") || name.contains(":")) {
                player.playSound(player.getLocation(), name.trim().toLowerCase(Locale.ROOT), 1.0f, 1.0f);
            } else {
                Object sound = Sound.class.getField(name.trim().toUpperCase(Locale.ROOT)).get(null);
                player.playSound(player.getLocation(), (Sound) sound, 1.0f, 1.0f);
            }
        } catch (ReflectiveOperationException e) {
            debug("Unknown announcement sound: " + name);
        }
    }

    private BarColor parseBarColor(String value) {
        try {
            return BarColor.valueOf(value == null ? "BLUE" : value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return BarColor.BLUE;
        }
    }

    private BarStyle parseBarStyle(String value) {
        try {
            return BarStyle.valueOf(value == null ? "SOLID" : value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            return BarStyle.SOLID;
        }
    }

    private void showBossBar(Player player, String text, BarColor color) {
        if (!bossBarEnabled || text == null || text.isEmpty()) return;
        try {
            String colored = ColorUtils.parse(text).replace('\n', ' ').replace('\r', ' ');
            String plain = ChatColor.stripColor(colored)
                .replace('\n', ' ').replace('\r', ' ').trim();
            if (plain.isEmpty()) return;
            if (plain.length() > 200) {
                plain = plain.substring(0, 197) + "...";
            }

            removeBossBar(player.getUniqueId());

            BossBar bar = Bukkit.createBossBar(bossBarShimmer ? "" : colored, color, bossBarStyle);
            bar.setProgress(1.0);
            bar.addPlayer(player);
            ActiveBossBar active = new ActiveBossBar(bar, bossBarShimmer ? plain : null, System.currentTimeMillis(), bossBarSeconds * 1000L);
            active.update(0);
            bossBars.put(player.getUniqueId(), active);
            startBossBarTask();
        } catch (Exception ignored) {
        }
    }

    private void removeBossBar(UUID playerId) {
        ActiveBossBar active = bossBars.remove(playerId);
        if (active != null) {
            active.bar.removeAll();
        }
    }

    /**
     * Drives the progress countdown and the shimmering text of every active
     * boss bar from a single task.
     */
    private void startBossBarTask() {
        if (bossBarTask != null && !bossBarTask.isCancelled()) return;
        bossBarTask = SchedulerCompat.runTaskTimer(plugin, () -> {
            long now = System.currentTimeMillis();
            Iterator<ActiveBossBar> iterator = bossBars.values().iterator();
            while (iterator.hasNext()) {
                ActiveBossBar active = iterator.next();
                if (active.isFinished(now)) {
                    active.bar.removeAll();
                    iterator.remove();
                } else {
                    active.update((int) ((now - active.startedAt) / 100L));
                }
            }
            if (bossBars.isEmpty()) {
                if (bossBarTask != null) {
                    bossBarTask.cancel();
                }
                bossBarTask = null;
            }
        }, 0L, 2L);
    }

    private class ActiveBossBar {

        private final BossBar bar;
        private final String text;
        private final long startedAt;
        private final long durationMillis;

        private ActiveBossBar(BossBar bar, String text, long startedAt, long durationMillis) {
            this.bar = bar;
            this.text = text;
            this.startedAt = startedAt;
            this.durationMillis = durationMillis;
        }

        private boolean isFinished(long now) {
            return now - startedAt >= durationMillis;
        }

        private void update(int frame) {
            long elapsed = System.currentTimeMillis() - startedAt;
            float remaining = durationMillis <= 0 ? 0f : (durationMillis - elapsed) / (float) durationMillis;
            bar.setProgress(Math.max(0f, Math.min(1f, remaining)));
            if (text != null) bar.setTitle(shimmer(frame));
        }

        private String shimmer(int frame) {
            int length = text.length();
            StringBuilder builder = new StringBuilder(length * 8);
            for (int i = 0; i < length; i++) {
                float wave = (i / (float) Math.max(1, length) + frame * 0.03f) % 2.0f;
                if (wave > 1.0f) wave = 2.0f - wave;
                builder.append(hexColor(
                    (int) (shimmerFrom.getRed() + (shimmerTo.getRed() - shimmerFrom.getRed()) * wave),
                    (int) (shimmerFrom.getGreen() + (shimmerTo.getGreen() - shimmerFrom.getGreen()) * wave),
                    (int) (shimmerFrom.getBlue() + (shimmerTo.getBlue() - shimmerFrom.getBlue()) * wave)));
                builder.append(text.charAt(i));
            }
            return builder.toString();
        }

        private String hexColor(int red, int green, int blue) {
            return String.format("§x§%X§%X§%X§%X§%X§%X",
                (red >> 4) & 0xF, red & 0xF,
                (green >> 4) & 0xF, green & 0xF,
                (blue >> 4) & 0xF, blue & 0xF);
        }
    }
    
    private void sendDiscordAnnouncement(Announcement announcement, List<String> messages) {
        GuildMessageChannel channel = getAnnouncementChannel(announcement.channel);
        if (channel == null) return;

        EmbedBuilder embed = new EmbedBuilder()
            .setColor(plugin.getEmbedUtils().parseColor(announcement.discordColor))
            .setTitle(limit("📢 " + (announcement.title.isEmpty() ? "Server Announcement" : plain(announcement.title)), 256))
            .setDescription(limit(plain(String.join("\n", messages)), 4096))
            .setTimestamp(Instant.now())
            .setFooter("Server Announcement", null);
        plugin.getEmbedUtils().applyStyle("announcement", embed);

        // Use a LinkedHashSet to store unique URLs while preserving insertion order.
        Set<String> urls = new LinkedHashSet<>();
        for (String message : messages) {
            // The extractUrl method should handle stripping color codes and finding a valid URL.
            String url = extractUrl(message, null);
            if (url != null) {
                urls.add(url);
            }
        }

        List<Button> buttons = new ArrayList<>();
        if (!urls.isEmpty()) {
            for (String url : urls) {
                if (buttons.size() >= 5) break; // Discord allows a maximum of 5 buttons per action row.

                String label = "Open Link"; // Default label
                Emoji emoji = null;

                // Determine button label and emoji based on URL content.
                if (url.contains("discord.gg/")) {
                    label = "Join Discord";
                    emoji = Emoji.fromUnicode("💬");
                } else if (url.contains("store")) {
                    label = "Visit Store";
                    emoji = Emoji.fromUnicode("🛒");
                } else if (url.contains("vote")) {
                    label = "Vote Now";
                    emoji = Emoji.fromUnicode("🗳️");
                } else if (url.contains("forum")) {
                    label = "Visit Forum";
                    emoji = Emoji.fromUnicode("🌐");
                }

                try {
                    Button button = Button.link(url, label);
                    if (emoji != null) {
                        button = button.withEmoji(emoji);
                    }
                    buttons.add(button);
                } catch (IllegalArgumentException e) {
                    warning("Invalid URL for button: " + url + " - " + e.getMessage());
                }
            }
        }

        if (buttons.isEmpty()) {
            channel.sendMessageEmbeds(embed.build()).queue(null, this::postFailed);
        } else {
            channel.sendMessageEmbeds(embed.build())
                .setActionRow(buttons) // No need for subList as we already limited the size
                .queue(null, this::postFailed);
        }
    }

    private void postFailed(Throwable error) {
        warning("Could not post an announcement in Discord: " + error.getMessage());
    }

    private static String limit(String text, int length) {
        return text.length() > length ? text.substring(0, length - 3) + "..." : text;
    }

    /** The text without colors and tags. */
    private static String plain(String text) {
        return ChatColor.stripColor(ColorUtils.parse(text));
    }

    private String extractUrl(String message, String contains) {
        // Strip color codes to prevent invalid characters in URLs
        String cleanMessage = plain(message);
        String[] words = cleanMessage.split(" ");

        for (String word : words) {
            // Check if the word is a full URL
            if (word.startsWith("http://") || word.startsWith("https://")) {
                if (contains == null || word.contains(contains)) {
                    return word;
                }
            }
            // Check if the word looks like a domain/URL path
            else if (word.contains(".") && (contains == null || word.contains(contains))) {
                // Basic regex to match domain-like strings (e.g., example.com, store.example.com/path)
                if (word.matches("([\\w-]+\\.)+[\\w-]+(/[\\w-./?%&=]*)?")) {
                    return "https://" + word;
                }
            }
        }
        return null;
    }
    
    private GuildMessageChannel getAnnouncementChannel(String override) {
        if (plugin.getDiscordManager() == null || !plugin.getDiscordManager().isReady()) {
            return null;
        }
        
        String name = override == null || override.isEmpty() ? announcementChannel : override;
        GuildMessageChannel channel = plugin.getDiscordManager().findMessageChannel(name);
        if (channel == null) {
            if (missingChannels.add(name)) warning("Announcements are not posted in Discord: channel '" + name + "' was not found");
        } else {
            missingChannels.remove(name);
        }
        return channel;
    }
    
    /**
     * Toggle announcement mute for a player
     */
    public void toggleAnnouncementMute(Player player) {
        UUID uuid = player.getUniqueId();

        if (mutedPlayers.contains(uuid)) {
            mutedPlayers.remove(uuid);
            plugin.getMessageManager().sendSuccess(player, "success.announcements-unmuted");
        } else {
            mutedPlayers.add(uuid);
            plugin.getMessageManager().sendSuccess(player, "success.announcements-muted");
        }
        saveMutedPlayers();
    }
    
    /**
     * List all announcements
     */
    public void listAnnouncements(Player player) {
        player.sendMessage(ColorUtils.parse("<gradient:#FFD700:#FFA500>━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━</gradient>"));
        player.sendMessage(ColorUtils.parse("&e&lAvailable Announcements:"));
        player.sendMessage("");
        
        for (Announcement announcement : announcements.values()) {
            String status = announcement.enabled ? "&a✓" : "&c✗";
            String interval = " &7(" + announcement.scheduleText() + ")";
            
            // Show destinations
            String destinations = "";
            if (announcement.sendToMinecraft && announcement.sendToDiscord) {
                destinations = " &b[MC+DC]";
            } else if (announcement.sendToMinecraft) {
                destinations = " &a[MC]";
            } else if (announcement.sendToDiscord) {
                destinations = " &9[DC]";
            }
            
            player.sendMessage(ColorUtils.parse(status + " &f" + announcement.id + interval + destinations));
            
            if (!announcement.title.isEmpty()) {
                player.sendMessage(ColorUtils.parse("  &7" + announcement.title));
            }
        }
        
        player.sendMessage("");
        player.sendMessage(ColorUtils.parse("&7[MC] = Minecraft only, [DC] = Discord only, [MC+DC] = Both"));
        player.sendMessage(ColorUtils.parse("<gradient:#FFD700:#FFA500>━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━</gradient>"));
    }
    
    /**
     * Enable or disable an announcement
     */
    public void toggleAnnouncement(String announcementId, boolean enable) {
        Announcement announcement = announcements.get(announcementId);
        if (announcement == null) return;
        
        announcement.enabled = enable;
        
        // Update scheduled task
        BukkitTask existingTask = scheduledAnnouncements.remove(announcementId);
        if (existingTask != null) existingTask.cancel();
        if (enableAutoAnnouncements) startInterval(announcement);
    }
    
    private void loadMutedPlayers(ConfigurationSection config) {
        mutedPlayers.clear();
        if (config == null) return;
        for (String id : config.getStringList("muted-players")) {
            try {
                mutedPlayers.add(UUID.fromString(id));
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    private void saveMutedPlayers() {
        List<String> mutedList = mutedPlayers.stream()
            .map(UUID::toString)
            .collect(Collectors.toList());

        getConfig().set("muted-players", mutedList);
        plugin.saveConfig();
    }
}
