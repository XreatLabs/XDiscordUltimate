package com.xreatlabs.xdiscordultimate.modules.tickets;
import com.xreatlabs.xdiscordultimate.utils.ServerPlaceholders;
import com.xreatlabs.xdiscordultimate.utils.EmbedTemplate;
import net.dv8tion.jda.api.utils.messages.MessageEditData;
import net.dv8tion.jda.api.utils.messages.MessageCreateData;
import net.dv8tion.jda.api.utils.messages.MessageCreateBuilder;
import net.dv8tion.jda.api.entities.emoji.Emoji;

import com.xreatlabs.xdiscordultimate.XDiscordUltimate;
import com.xreatlabs.xdiscordultimate.database.DatabaseManager;
import com.xreatlabs.xdiscordultimate.modules.Module;
import com.xreatlabs.xdiscordultimate.modules.DependsOn;
import com.xreatlabs.xdiscordultimate.utils.EmbedUtils;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.entities.*;
import net.dv8tion.jda.api.entities.channel.concrete.Category;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import net.dv8tion.jda.api.interactions.commands.OptionType;
import net.dv8tion.jda.api.interactions.commands.build.Commands;
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData;
import net.dv8tion.jda.api.interactions.commands.build.SubcommandData;
import net.dv8tion.jda.api.interactions.components.buttons.Button;
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent;
import net.dv8tion.jda.api.events.interaction.component.GenericComponentInteractionCreateEvent;
import net.dv8tion.jda.api.events.interaction.component.StringSelectInteractionEvent;
import net.dv8tion.jda.api.interactions.components.text.TextInput;
import net.dv8tion.jda.api.interactions.components.text.TextInputStyle;
import net.dv8tion.jda.api.interactions.modals.Modal;
import net.dv8tion.jda.api.interactions.modals.ModalMapping;
import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;

import java.awt.*;
import java.io.File;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import com.xreatlabs.xdiscordultimate.utils.SchedulerCompat;

@DependsOn({"verification"})
public class TicketModule extends Module {

    private TicketListener listener;
    String ticketCategoryName;
    String ticketChannelName;
    String transcriptChannelName;
    int maxOpenTickets;
    boolean autoCloseInactive;
    int inactiveHours;
    private boolean autoCloseWarningEnabled;
    private int autoCloseWarningMinutes;
    private boolean playerCanClose;
    private boolean saveTranscript;
    private List<String> supportRoles = List.of();
    private ConfigurationSection config = new org.bukkit.configuration.MemoryConfiguration();
    final TicketTexts texts = new TicketTexts(this);

    // Creation limits, feedback and transcripts
    private final Map<String, Integer> maxOpenPerType = new HashMap<>();
    private boolean feedbackEnabled;
    String transcriptFormat;
    private final Map<String, Long> creationCooldowns = new ConcurrentHashMap<>();

    // Ticket types (ordered, first one is the default)
    final Map<String, TicketType> ticketTypes = new LinkedHashMap<>();

    // Panel persistence (tickets.yml)
    private File dataFile;
    private FileConfiguration data;

    // Active tickets
    final Map<String, Ticket> activeTickets = new ConcurrentHashMap<>();
    private final Map<String, String> channelToTicket = new ConcurrentHashMap<>();
    private final Map<String, Integer> userTicketCount = new ConcurrentHashMap<>();
    private org.bukkit.scheduler.BukkitTask autoCloseTask;

    // Closed tickets whose channel still exists, so they can be reopened
    private final Map<String, Ticket> closedTickets = new ConcurrentHashMap<>();
    private final Map<String, java.util.concurrent.ScheduledFuture<?>> pendingDeletions = new ConcurrentHashMap<>();
    private volatile boolean unsavedChanges;
    private volatile boolean restored;
    private org.bukkit.scheduler.BukkitTask saveTask;

    private boolean confirmClose;
    private boolean inGameReplies;
    final TicketPanels panels;
    private final TicketMenu menu;
    private final TicketTranscripts transcripts;
    private final TicketReplies replies;
    private final TicketEditor editor;
    
    public TicketModule(XDiscordUltimate plugin) {
        super(plugin);
        panels = new TicketPanels(plugin, this);
        menu = new TicketMenu(plugin, this);
        transcripts = new TicketTranscripts(plugin, this);
        replies = new TicketReplies(plugin, this);
        editor = new TicketEditor(plugin, this);
    }
    
    @Override
    public String getName() {
        return "Tickets";
    }
    
    @Override
    public String getDescription() {
        return "Support ticket system with Discord integration";
    }
    
    @Override
    protected void onEnable() {
        loadConfiguration();
        backupTicketData();
        loadData();
        Bukkit.getPluginManager().registerEvents(menu, plugin);
        Bukkit.getPluginManager().registerEvents(replies, plugin);
        saveTask = SchedulerCompat.runTaskTimerAsync(plugin, () -> {
            if (unsavedChanges) saveActiveTickets();
        }, 1200L, 1200L);
        info("Ticket module enabled - waiting for Discord...");
    }

    private void backupTicketData() {
        File source = new File(plugin.getDataFolder(), "tickets.yml");
        if (!source.exists()) return;
        try {
            File backupDir = new File(plugin.getDataFolder(), "backups");
            if (!backupDir.exists() && !backupDir.mkdirs()) return;
            String stamp = java.time.LocalDateTime.now()
                .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"));
            File backup = new File(backupDir, "tickets-" + stamp + ".yml");
            java.nio.file.Files.copy(source.toPath(), backup.toPath());

            File[] existing = backupDir.listFiles((dir, name) -> name.startsWith("tickets-") && name.endsWith(".yml"));
            if (existing != null && existing.length > 5) {
                java.util.Arrays.sort(existing, java.util.Comparator.comparingLong(File::lastModified));
                for (int i = 0; i < existing.length - 5; i++) {
                    //noinspection ResultOfMethodCallIgnored
                    existing[i].delete();
                }
            }
        } catch (Exception e) {
            warning("Could not back up tickets.yml: " + e.getMessage());
        }
    }
    
    @Override
    public void onDiscordReady() {
        // Register Discord listener
        if (plugin.getDiscordManager() != null && plugin.getDiscordManager().isReady()) {
            listener = new TicketListener();
            plugin.getDiscordManager().getJDA().addEventListener(listener);

            // Restore tickets that survived a restart
            restoreActiveTickets();

            // Rebuild tickets the local file lost but the database still knows about
            recoverOpenTicketsFromDatabase();

            // Create or update the ticket panel
            postPanels();
            
            // Start auto-close task
            if (autoCloseInactive) {
                startAutoCloseTask();
            }
            info("Ticket system connected to Discord");
        }
    }

    @Override
    public void reloadConfig() {
        loadConfiguration();
        updateTypes(activeTickets.values());
        updateTypes(closedTickets.values());
        if (plugin.getDiscordManager() != null && plugin.getDiscordManager().isReady()) {
            postPanels();
            if (autoCloseInactive) startAutoCloseTask();
        }
        // Without a limit the running task would close every ticket
        if (!autoCloseInactive && autoCloseTask != null) {
            autoCloseTask.cancel();
            autoCloseTask = null;
        }
    }

    /** Open tickets follow the new settings of their type. A type that was removed keeps its old settings. */
    private void updateTypes(java.util.Collection<Ticket> tickets) {
        for (Ticket ticket : tickets) {
            TicketType current = ticket.type == null ? null : ticketTypes.get(ticket.type.id);
            if (current != null) ticket.type = current;
        }
    }

    @Override
    public List<SlashCommandData> getSlashCommands() {
        return Collections.singletonList(
            Commands.slash("ticket", "Support ticket management")
                .addSubcommands(
                    new SubcommandData("create", "Create a new support ticket")
                        .addOption(OptionType.STRING, "subject", "Ticket subject", false)
                        .addOption(OptionType.STRING, "priority", "Priority: LOW, MEDIUM, HIGH, URGENT", false),
                    new SubcommandData("close", "Close the current ticket channel")
                        .addOption(OptionType.STRING, "reason", "Reason for closing", false),
                    new SubcommandData("adduser", "Add a member to the current ticket")
                        .addOption(OptionType.USER, "user", "Member to add", true),
                    new SubcommandData("removeuser", "Remove a member from the current ticket")
                        .addOption(OptionType.USER, "user", "Member to remove", true),
                    new SubcommandData("unclaim", "Hand the current ticket back to the team"),
                    new SubcommandData("reopen", "Open the closed ticket in this channel again"),
                    new SubcommandData("stats", "Show how many tickets the staff handled")
                        .addOption(OptionType.INTEGER, "days", "Only count the last days", false),
                    new SubcommandData("info", "Show your open tickets and active ticket count"),
                    new SubcommandData("panel", "Post or refresh a ticket panel")
                        .addOption(OptionType.STRING, "id", "Panel id from config (empty for all panels)", false),
                    new SubcommandData("priority", "Change the priority of the current ticket")
                        .addOption(OptionType.STRING, "level", "New priority: LOW, MEDIUM, HIGH, URGENT", true)
                )
                .addSubcommandGroups(
                    new net.dv8tion.jda.api.interactions.commands.build.SubcommandGroupData("edit", "Edit the current ticket")
                        .addSubcommands(
                            new SubcommandData("title", "Edit the ticket title/subject")
                                .addOption(OptionType.STRING, "title", "New ticket title", true),
                            new SubcommandData("description", "Set or update the ticket description")
                                .addOption(OptionType.STRING, "description", "New description text", true),
                            new SubcommandData("priority", "Edit the ticket priority")
                                .addOption(OptionType.STRING, "level", "New priority: LOW, MEDIUM, HIGH, URGENT", true),
                            new SubcommandData("addbutton", "Add a custom action button to the ticket")
                                .addOption(OptionType.STRING, "label", "Button label", true)
                                .addOption(OptionType.STRING, "style", "Button style: PRIMARY, SECONDARY, SUCCESS, DANGER, LINK", true)
                                .addOption(OptionType.STRING, "target", "URL (for LINK) or custom id", false),
                            new SubcommandData("removebutton", "Remove a button by label")
                                .addOption(OptionType.STRING, "label", "Exact label of the button to remove", true)
                        )
                )
        );
    }

    @Override
    public boolean handleSlashCommand(SlashCommandInteractionEvent event) {
        if (!"ticket".equals(event.getName())) {
            return false;
        }

        String subcommand = event.getSubcommandName();
        Member member = event.getMember();
        if (member == null) {
            event.replyEmbeds(EmbedUtils.errorEmbed("Guild Only",
                    "This command can only be used in a guild.").build())
                .setEphemeral(true).queue();
            return true;
        }

        // Subcommand group: /ticket edit <title|description|priority|addbutton|removebutton>
        if ("edit".equals(event.getSubcommandGroup())) {
            editor.handle(event, member, subcommand);
            return true;
        }

        if ("panel".equals(subcommand)) {
            handleSlashPanel(event, member);
            return true;
        }

        if ("close".equals(subcommand)) {
            handleSlashCloseTicket(event, member);
            return true;
        }

        if ("adduser".equals(subcommand)) {
            handleSlashParticipant(event, member, true);
            return true;
        }

        if ("removeuser".equals(subcommand)) {
            handleSlashParticipant(event, member, false);
            return true;
        }

        if ("unclaim".equals(subcommand)) {
            unclaim(event);
            return true;
        }

        if ("reopen".equals(subcommand)) {
            reopen(event, event.getChannel().getId());
            return true;
        }

        if ("stats".equals(subcommand)) {
            showStaffStats(event, member);
            return true;
        }

        if ("info".equals(subcommand)) {
            handleSlashTicketInfo(event, member);
            return true;
        }

        if ("priority".equals(subcommand)) {
            handleSlashTicketPriority(event, member);
            return true;
        }

        handleSlashCreateTicket(event, member);
        return true;
    }

    private void handleSlashPanel(SlashCommandInteractionEvent event, Member member) {
        if (!member.hasPermission(Permission.MANAGE_SERVER)
            && !member.hasPermission(Permission.MANAGE_CHANNEL)) {
            event.replyEmbeds(EmbedUtils.errorEmbed("Permission Denied",
                    "You need the Manage Server permission to post ticket panels.").build())
                .setEphemeral(true).queue();
            return;
        }
        String requested = event.getOption("id") != null ? event.getOption("id").getAsString().trim() : "";
        int posted = 0;
        for (PanelConfig panel : panels.panels.values()) {
            if (!requested.isEmpty() && !panel.id.equalsIgnoreCase(requested)) continue;
            panels.post(event.getGuild(), panel);
            posted++;
        }
        if (posted == 0) {
            event.replyEmbeds(EmbedUtils.errorEmbed("Unknown Panel",
                    "No panel matches '" + requested + "'. Check the panels section in config.yml.").build())
                .setEphemeral(true).queue();
            return;
        }
        event.replyEmbeds(EmbedUtils.successEmbed("Panels Updated",
                requested.isEmpty() ? "Reposting all ticket panels." : "Reposting the '" + requested + "' panel.").build())
            .setEphemeral(true).queue();
    }

    /** Bring the topic, and with some settings the name and category, in line with the ticket. */
    void updateChannelTopic(Ticket ticket) {
        // Creating a missing category waits for Discord, which is not possible in its event threads
        SchedulerCompat.runTaskAsync(plugin, () -> {
            try {
                updateChannel(ticket);
            } catch (RuntimeException e) { // The bot may not manage the channel
                warning("Failed to update the channel of ticket #" + ticket.id + ": " + e.getMessage());
            }
        });
    }

    private void updateChannel(Ticket ticket) {
        Guild guild = isDiscordReady() ? plugin.getDiscordManager().getMainGuild() : null;
        TextChannel channel = guild == null ? null : guild.getTextChannelById(ticket.channelId);
        if (channel == null) return;
        TicketType type = ticket.type != null ? ticket.type : defaultTicketType();
        boolean closed = closedTickets.containsKey(ticket.id);
        net.dv8tion.jda.api.managers.channel.concrete.TextChannelManager manager = channel.getManager().setTopic(topicOf(ticket));
        // Staff can rename channels, so only touch the name when config.yml has one for the state
        if (!type.claimedNameFormat.isBlank() || !type.closedNameFormat.isBlank()) {
            String format = closed && !type.closedNameFormat.isBlank() ? type.closedNameFormat
                : ticket.claimedBy != null && !type.claimedNameFormat.isBlank() ? type.claimedNameFormat : type.channelNameFormat;
            String name = channelNameOf(ticket, format);
            if (!channelName(name).equals(channel.getName())) manager = manager.setName(name);
        }
        if (!type.closedCategory.isBlank()) {
            try {
                Category category = getOrCreateCategory(guild, closed ? type.closedCategory : type.category);
                if (!category.equals(channel.getParentCategory())) manager = manager.setParent(category);
            } catch (Exception e) {
                warning("Could not find the category for ticket #" + ticket.id + ": " + e.getMessage());
            }
        }
        manager.queue(
            success -> debug("Updated the channel of ticket #" + ticket.id),
            error -> warning("Failed to update the channel of ticket #" + ticket.id + ": " + error.getMessage())
        );
    }

    private String channelNameOf(Ticket ticket, String format) {
        Map<String, String> values = placeholders(ticket);
        values.put("%user%", values.get("%user_name%"));
        String name = applyPlaceholders(format, values).trim();
        return name.isEmpty() ? "ticket-" + ticket.id : limitName(name);
    }

    private static String limitName(String name) {
        return name.length() > 100 ? name.substring(0, 100) : name;
    }

    private String topicOf(Ticket ticket) {
        String format = (ticket.type != null ? ticket.type : defaultTicketType()).channelTopicFormat;
        String topic = applyPlaceholders(format, placeholders(ticket));
        if (ticket.claimedBy != null && !format.contains("%claimed_by%") && !format.contains("%status%")) {
            topic += " | " + placeholders(ticket).get("%status%");
        }
        return limit(topic, 1024);
    }

    /** Everything the texts of config.yml can show about a ticket. */
    Map<String, String> placeholders(Ticket ticket) {
        TicketPriority priority = ticket.priority != null ? ticket.priority : TicketPriority.MEDIUM;
        TicketType type = ticket.type != null ? ticket.type : defaultTicketType();
        Guild guild = isDiscordReady() ? plugin.getDiscordManager().getMainGuild() : null;
        Member member = guild == null || ticket.userId == null ? null : guild.getMemberById(ticket.userId);

        Map<String, String> values = new HashMap<>();
        values.put("%id%", ticket.id);
        values.put("%user%", ticket.userId == null ? ticket.minecraftName : "<@" + ticket.userId + ">");
        values.put("%user_name%", member != null ? member.getEffectiveName() : ticket.minecraftName);
        values.put("%user_id%", ticket.userId);
        values.put("%user_avatar%", member != null ? member.getEffectiveAvatarUrl() : "");
        values.put("%minecraft%", ticket.minecraftName);
        values.put("%subject%", ticket.subject);
        values.put("%priority%", priority.label);
        values.put("%priority_emoji%", priority.emoji);
        values.put("%type%", type.label);
        values.put("%type_emoji%", type.emoji);
        values.put("%created%", "<t:" + (ticket.createdAt / 1000) + ":R>");
        values.put("%duration%", formatDuration(System.currentTimeMillis() - ticket.createdAt));
        values.put("%claimed_by%", ticket.claimedBy != null ? ticket.claimedBy : config.getString("welcome.nobody", "Nobody"));
        values.put("%status%", EmbedTemplate.fill(ticket.claimedBy != null
            ? config.getString("welcome.status-claimed", "Claimed by %claimed_by%") : config.getString("welcome.status-open", "Open"),
            TicketTexts.values("%claimed_by%", ticket.claimedBy)));
        values.put("%description%", ticket.description != null && !ticket.description.isEmpty()
            ? "**Description:**\n" + ticket.description : "");
        List<String> mentions = new ArrayList<>();
        for (String id : ticket.participants.keySet()) mentions.add("<@" + id + ">");
        values.put("%participants%", String.join(", ", mentions));
        for (int i = 0; i < 5; i++) values.put("%answer_" + (i + 1) + "%", i < ticket.answers.size() ? ticket.answers.get(i) : "");
        return values;
    }

    /** Placeholders of PlaceholderAPI, for the player who opened the ticket. A panel has no player. */
    EmbedTemplate fillServerPlaceholders(EmbedTemplate embed, String minecraftName) {
        if (!plugin.isPlaceholderAPIEnabled() || embed.texts().stream().noneMatch(ServerPlaceholders::isIn)) return embed;
        @SuppressWarnings("deprecation")
        org.bukkit.OfflinePlayer player = minecraftName == null ? null : Bukkit.getOfflinePlayer(minecraftName);
        return embed.fillServerPlaceholders(plugin, player);
    }

    private void handleSlashTicketInfo(SlashCommandInteractionEvent event, Member member) {
        event.deferReply(true).queue();
        plugin.getDatabaseManager().getMinecraftUuid(member.getId()).thenAccept(uuid -> {
            if (uuid == null) {
                event.getHook().sendMessageEmbeds(EmbedUtils.infoEmbed("Ticket Info",
                    "You are not verified, so you have no tickets.").build()).queue();
                return;
            }
            plugin.getDatabaseManager().getOpenTicketsCount(uuid).thenAccept(count -> {
                int active = (int) activeTickets.values().stream()
                    .filter(t -> member.getId().equals(t.userId)).count();
                StringBuilder myTickets = new StringBuilder();
                for (Ticket t : activeTickets.values()) {
                    if (!member.getId().equals(t.userId)) continue;
                    myTickets.append("• #").append(t.id)
                        .append(" [").append(t.priority != null ? t.priority.label : "MEDIUM").append("]")
                        .append(" - ").append(t.subject).append("\n");
                }
                EmbedBuilder embed = EmbedUtils.infoEmbed("Ticket Information",
                    "Active server tickets: **" + activeTickets.size() + "**\n"
                        + "Your open tickets: **" + count + "**")
                    .addField("Your Active Channels", myTickets.length() == 0
                        ? "None currently open." : myTickets.toString(), false);
                event.getHook().sendMessageEmbeds(embed.build()).queue();
            });
        });
    }

    private void handleSlashTicketPriority(SlashCommandInteractionEvent event, Member member) {
        String channelId = event.getChannel().getId();
        resolveTicketChannel(channelId,
            ticketId -> applyTicketPriority(event, member, channelId, ticketId),
            () -> replyNotATicketChannel(event));
    }

    private void applyTicketPriority(SlashCommandInteractionEvent event, Member member, String channelId, String ticketId) {
        Ticket ticket = activeTickets.get(ticketId);
        if (ticket == null) {
            event.replyEmbeds(texts.error("not-active").build())
                .setEphemeral(true).queue();
            return;
        }
        if (!member.getId().equals(ticket.userId) && !isSupport(member, ticket)) {
            event.replyEmbeds(texts.error("priority-denied").build())
                .setEphemeral(true).queue();
            return;
        }
        String levelStr = event.getOption("level").getAsString();
        TicketPriority priority = TicketPriority.fromString(levelStr);
        ticket.priority = priority;
        saveActiveTickets();

        event.replyEmbeds(texts.embed("priority-changed", priority.color, placeholders(ticket)).build()).queue();
        updateChannelTopic(ticket);
        refreshWelcomeMessage(ticket);
        info("Ticket #" + ticket.id + " priority changed to " + priority.label + " by " + member.getEffectiveName());
    }

    @Override
    public boolean handleTextCommand(MessageReceivedEvent event, String command, String args) {
        if (!"ticket".equals(command)) {
            return false;
        }

        Member member = event.getMember();
        if (member == null) {
            event.getMessage().reply("This command can only be used in a guild.").queue();
            return true;
        }

        String trimmed = args.trim();
        String subcommand = trimmed.isEmpty() ? "create" : trimmed.split(" ", 2)[0].toLowerCase();
        String subArgs = trimmed.isEmpty() ? "" : (trimmed.split(" ", 2).length > 1 ? trimmed.split(" ", 2)[1] : "");

        if ("close".equals(subcommand)) {
            handleTextCloseTicket(event, member, subArgs.trim());
            return true;
        }

        if ("create".equals(subcommand)) {
            handleTextCreateTicket(event, member, subArgs.trim());
            return true;
        }

        event.getMessage().reply("Usage: `!ticket create [subject]` or `!ticket close`").queue();
        return true;
    }

    private void handleTextCreateTicket(MessageReceivedEvent event, Member member, String subject) {
        String userId = member.getId();
        Refusal refusal = checkMember(member, defaultTicketType());
        if (refusal != null) {
            event.getMessage().replyEmbeds(texts.error(refusal.message, refusal.values).build()).queue();
            return;
        }

        final String ticketSubject = subject.isEmpty() ? defaultTicketType().subject : subject;

        plugin.getDatabaseManager().getMinecraftName(userId)
            .thenAccept(minecraftName -> {
                if (minecraftName == null) {
                    event.getMessage().replyEmbeds(texts.warning("not-verified").build()).queue();
                    return;
                }
                event.getMessage().replyEmbeds(texts.info("creating").build()).queue();
                createDiscordTicket(userId, minecraftName, ticketSubject);
            })
            .exceptionally(throwable -> {
                event.getMessage().replyEmbeds(texts.error("check-failed").build()).queue();
                return null;
            });
    }

    private void handleTextCloseTicket(MessageReceivedEvent event, Member member, String reason) {
        resolveTicketChannel(event.getChannel().getId(),
            ticketId -> applyTextCloseTicket(event, member, reason, ticketId),
            () -> event.getMessage().replyEmbeds(texts.error("not-a-ticket").build()).queue());
    }

    private void applyTextCloseTicket(MessageReceivedEvent event, Member member, String reason, String ticketId) {
        Ticket ticket = activeTickets.get(ticketId);
        if (ticket == null) {
            event.getMessage().replyEmbeds(texts.error("not-active").build()).queue();
            return;
        }

        if (!canMemberClose(member, ticket)) {
            event.getMessage().replyEmbeds(texts.error("close-denied").build()).queue();
            return;
        }

        event.getMessage().replyEmbeds(texts.info("closing").build()).queue();
        closeTicket(ticketId, member, reason.isEmpty() ? null : reason);
    }

    private boolean canMemberClose(Member member, Ticket ticket) {
        if (isSupport(member, ticket)) return true;
        return playerCanClose && member.getId().equals(ticket.userId);
    }

    private void handleSlashCreateTicket(SlashCommandInteractionEvent event, Member member) {
        String userId = member.getId();
        Refusal refusal = checkMember(member, defaultTicketType());
        if (refusal != null) {
            event.replyEmbeds(texts.error(refusal.message, refusal.values).build())
                .setEphemeral(true).queue();
            return;
        }

        final TicketPriority priority = event.getOption("priority") != null
            ? TicketPriority.fromString(event.getOption("priority").getAsString())
            : defaultTicketType().priority;

        plugin.getDatabaseManager().getMinecraftName(userId)
            .thenAccept(minecraftName -> {
                if (minecraftName == null) {
                    event.replyEmbeds(texts.warning("not-verified").build())
                        .setEphemeral(true).queue();
                    return;
                }

                String subject = event.getOption("subject") != null
                    ? event.getOption("subject").getAsString()
                    : defaultTicketType().subject;
                event.replyEmbeds(texts.info("creating").build())
                    .setEphemeral(true).queue();
                createDiscordTicket(userId, minecraftName, subject, priority);
            })
            .exceptionally(throwable -> {
                plugin.getLogger().severe("Error checking verification status: " + throwable.getMessage());
                event.replyEmbeds(texts.error("check-failed").build())
                    .setEphemeral(true).queue();
                return null;
            });
    }

    private void handleSlashCloseTicket(SlashCommandInteractionEvent event, Member member) {
        resolveTicketChannel(event.getChannel().getId(),
            ticketId -> applySlashCloseTicket(event, member, ticketId),
            () -> replyNotATicketChannel(event));
    }

    private void applySlashCloseTicket(SlashCommandInteractionEvent event, Member member, String ticketId) {
        Ticket ticket = activeTickets.get(ticketId);
        if (ticket == null) {
            event.replyEmbeds(texts.error("not-active").build())
                .setEphemeral(true).queue();
            return;
        }

        if (!canMemberClose(member, ticket)) {
            event.replyEmbeds(texts.error("close-denied").build())
                .setEphemeral(true).queue();
            return;
        }

        String reason = event.getOption("reason") != null
            ? event.getOption("reason").getAsString().trim()
            : null;
        event.replyEmbeds(texts.info("closing").build()).queue();
        closeTicket(ticketId, member, reason == null || reason.isEmpty() ? null : reason);
    }

    private void handleSlashParticipant(SlashCommandInteractionEvent event, Member member, boolean add) {
        resolveTicketFromEvent(event, ticket -> applyParticipantChange(event, member, add, ticket));
    }

    private void applyParticipantChange(SlashCommandInteractionEvent event, Member member, boolean add, Ticket ticket) {
        if (!checkEditPermission(event, member, ticket)) return;

        Member target = event.getOption("user").getAsMember();
        if (target == null) {
            event.replyEmbeds(texts.error("member-not-found").build())
                .setEphemeral(true).queue();
            return;
        }
        if (target.getId().equals(ticket.userId)) {
            event.replyEmbeds(texts.error("member-is-creator").build())
                .setEphemeral(true).queue();
            return;
        }

        TextChannel channel = event.getGuild().getTextChannelById(ticket.channelId);
        if (channel == null) {
            event.replyEmbeds(texts.error("not-active").build())
                .setEphemeral(true).queue();
            return;
        }

        if (add) {
            if (ticket.participants.containsKey(target.getId())) {
                event.replyEmbeds(texts.warning("member-already-added", "%member%", target.getAsMention()).build())
                    .setEphemeral(true).queue();
                return;
            }
            ticket.participants.put(target.getId(), target.getEffectiveName());
            channel.upsertPermissionOverride(target)
                .setAllowed(Permission.VIEW_CHANNEL, Permission.MESSAGE_SEND)
                .queue();
            event.replyEmbeds(texts.success("member-added", "%member%", target.getAsMention()).build()).queue();
            channel.sendMessage(target.getAsMention()).queue(); // so that they get a notification
            logTicketAction(ticket.id, "participant-added", member.getEffectiveName());
        } else {
            if (ticket.participants.remove(target.getId()) == null) {
                event.replyEmbeds(texts.error("member-not-added", "%member%", target.getAsMention()).build())
                    .setEphemeral(true).queue();
                return;
            }
            channel.upsertPermissionOverride(target)
                .setDenied(Permission.VIEW_CHANNEL)
                .queue();
            event.replyEmbeds(texts.success("member-removed", "%member%", target.getAsMention()).build()).queue();
            logTicketAction(ticket.id, "participant-removed", member.getEffectiveName());
        }
        refreshWelcomeMessage(ticket);
        saveActiveTickets();
    }

    /** Why a ticket cannot be opened: the message in config.yml and its placeholders. */
    static final class Refusal {
        final String message;
        final String[] values;

        Refusal(String message, String... values) {
            this.message = message;
            this.values = values;
        }
    }

    private Refusal checkLimits(String userId, TicketType type) {
        if (userTicketCount.getOrDefault(userId, 0) >= maxOpenTickets) {
            return new Refusal("limit-reached", "%max%", String.valueOf(maxOpenTickets));
        }
        Long last = creationCooldowns.get(userId);
        if (type.cooldownSeconds > 0 && last != null) {
            long remaining = last + type.cooldownSeconds * 1000L - System.currentTimeMillis();
            if (remaining > 0) return new Refusal("cooldown", "%seconds%", String.valueOf((remaining + 999) / 1000));
        }
        if (type.maxOpen > 0) {
            long count = activeTickets.values().stream()
                .filter(ticket -> userId.equals(ticket.userId) && ticket.type != null && type.id.equals(ticket.type.id)).count();
            if (count >= type.maxOpen) {
                return new Refusal("type-limit-reached", "%type%", type.label, "%max%", String.valueOf(type.maxOpen));
            }
        }
        return null;
    }

    private Refusal checkMember(Member member, TicketType type) {
        Refusal refusal = checkLimits(member.getId(), type);
        if (refusal != null) return refusal;
        if (!type.requiredRoles.isEmpty() && !memberHasRole(member, type.requiredRoles)) {
            return new Refusal("role-required", "%type%", type.label, "%roles%", roleNames(member.getGuild(), type.requiredRoles));
        }
        if (memberHasRole(member, type.blockedRoles)) return new Refusal("role-blocked", "%type%", type.label);
        return null;
    }

    private String roleNames(Guild guild, List<String> specs) {
        List<String> names = new ArrayList<>();
        for (String spec : specs) {
            Role role = resolveRole(guild, spec);
            names.add(role != null ? role.getName() : spec);
        }
        return String.join(", ", names);
    }

    @Override
    protected void onDisable() {
        // Unregister Discord listener
        if (listener != null && plugin.getDiscordManager() != null && plugin.getDiscordManager().getJDA() != null) {
            plugin.getDiscordManager().getJDA().removeEventListener(listener);
        }
        if (autoCloseTask != null) {
            autoCloseTask.cancel();
            autoCloseTask = null;
        }
        saveTask.cancel();
        menu.closeAll();
        org.bukkit.event.HandlerList.unregisterAll(menu);
        org.bukkit.event.HandlerList.unregisterAll(replies);
        pendingDeletions.values().forEach(deletion -> deletion.cancel(false)); // continues after the next start
        pendingDeletions.clear();

        // Save active tickets, then forget them so enabling again does not count them twice
        saveActiveTickets();
        restored = false;
        activeTickets.clear();
        closedTickets.clear();
        channelToTicket.clear();
        userTicketCount.clear();
        
        info("Ticket module disabled");
    }
    
    private void postPanels() {
        Guild guild = plugin.getDiscordManager().getMainGuild();
        if (guild != null) panels.postAll();
    }

    void log(String message) {
        info(message);
    }

    void warn(String message) {
        warning(message);
    }

    void trace(String message) {
        debug(message);
    }

    void loadConfiguration() {
        config = getConfig() != null ? getConfig() : new org.bukkit.configuration.MemoryConfiguration();
        texts.load(config);

        ticketCategoryName = config.getString("ticket-category", "Support Tickets");
        ticketChannelName = config.getString("ticket-panel-channel", "create-ticket");
        transcriptChannelName = config.getString("transcript-channel", "ticket-logs");
        supportRoles = roles(config, "support-role", List.of("Support"));
        maxOpenTickets = config.getInt("max-open-tickets", 3);
        autoCloseInactive = config.getInt("auto-close-hours", 48) > 0;
        inactiveHours = config.getInt("auto-close-hours", 48);
        autoCloseWarningEnabled = config.getBoolean("auto-close-warning-enabled", true);
        // Default: warn 1 hour before close
        autoCloseWarningMinutes = config.getInt("auto-close-warning-minutes", 60);
        playerCanClose = config.getBoolean("player-close", true);
        saveTranscript = config.getBoolean("save-transcript", true);
        confirmClose = config.getBoolean("close-confirmation", true);
        inGameReplies = config.getBoolean("in-game-replies", true);
        feedbackEnabled = config.getBoolean("feedback-enabled", true);
        transcriptFormat = config.getString("transcript-format", "text");
        maxOpenPerType.clear();
        ConfigurationSection perType = config.getConfigurationSection("max-open-tickets-per-type");
        if (perType != null) {
            for (String id : perType.getKeys(false)) {
                maxOpenPerType.put(id.toLowerCase(), perType.getInt(id, 0));
            }
        }

        loadPriorityOverrides(config.getConfigurationSection("priorities"));
        loadTicketTypes(config.getConfigurationSection("types"));
        loadPanels();

        debug("Ticket category: " + ticketCategoryName + ", types: " + ticketTypes.keySet());
    }

    private void loadPriorityOverrides(ConfigurationSection section) {
        // Reset to defaults before applying overrides
        TicketPriority.LOW.label = "LOW";
        TicketPriority.LOW.emoji = "🟢";
        TicketPriority.LOW.color = new Color(0x4CAF50);
        TicketPriority.MEDIUM.label = "MEDIUM";
        TicketPriority.MEDIUM.emoji = "🟡";
        TicketPriority.MEDIUM.color = new Color(0xFFC107);
        TicketPriority.HIGH.label = "HIGH";
        TicketPriority.HIGH.emoji = "🟠";
        TicketPriority.HIGH.color = new Color(0xFF9800);
        TicketPriority.URGENT.label = "URGENT";
        TicketPriority.URGENT.emoji = "🔴";
        TicketPriority.URGENT.color = new Color(0xE53935);

        if (section == null) return;
        for (TicketPriority priority : TicketPriority.values()) {
            ConfigurationSection entry = section.getConfigurationSection(priority.name());
            if (entry == null) continue;
            priority.label = entry.getString("label", priority.label);
            priority.emoji = entry.getString("emoji", priority.emoji);
            priority.color = parseColor(entry.getString("color", ""), priority.color);
        }
    }

    private void loadTicketTypes(ConfigurationSection section) {
        ticketTypes.clear();
        if (section != null) {
            for (String id : section.getKeys(false)) {
                ConfigurationSection entry = section.getConfigurationSection(id);
                if (entry == null) continue;
                String safeId = id.toLowerCase().replaceAll("[^a-z0-9_-]", "_");
                ticketTypes.put(safeId, readType(new TicketType(safeId, entry.getString("label", id)), entry));
            }
        }
        if (ticketTypes.isEmpty()) {
            ticketTypes.put("default", readType(new TicketType("default", config.getString("panel.button-label", "Create Ticket")),
                new org.bukkit.configuration.MemoryConfiguration()));
        }
    }

    /** Read the settings of a type. What it does not set is taken from the settings for all tickets. */
    private TicketType readType(TicketType type, ConfigurationSection entry) {
        type.emoji = entry.getString("emoji", config.getString("panel.button-emoji", "🎫"));
        type.style = entry.getString("style", config.getString("panel.button-style", "PRIMARY"));
        type.category = entry.getString("category", ticketCategoryName);
        type.subject = entry.getString("subject", entry.getString("label", "General Support"));
        type.guiMaterial = entry.getString("gui-material", "PAPER");
        type.optionDescription = entry.getString("description", "");
        type.transcriptChannel = entry.getString("transcript-channel", "");
        type.autoCloseHours = entry.getInt("auto-close-hours", -1);

        type.supportRoles = roles(entry, "support-role", supportRoles);
        type.pingRoles = roles(entry, "ping-role", roles(config, "ping-role", List.of()));
        type.requiredRoles = roles(entry, "required-role", roles(config, "required-role", List.of()));
        type.blockedRoles = roles(entry, "blocked-role", roles(config, "blocked-role", List.of()));
        type.pingMessage = setting(entry, "ping-message");

        type.channelNameFormat = entry.getString("channel-name-format", config.getString("channel-name-format", "ticket-%id%"));
        type.channelTopicFormat = setting(entry, "channel-topic-format");
        type.claimedNameFormat = setting(entry, "claimed-channel-name-format");
        type.closedNameFormat = setting(entry, "closed-channel-name-format");
        type.closedCategory = setting(entry, "closed-category");

        type.priority = TicketPriority.fromString(entry.getString("default-priority", config.getString("default-priority", "MEDIUM")));
        type.maxOpen = entry.getInt("max-open-tickets", maxOpenPerType.getOrDefault(type.id, 0));
        type.cooldownSeconds = entry.getInt("creation-cooldown-seconds", config.getInt("creation-cooldown-seconds", 60));
        type.deleteDelaySeconds = entry.getInt("close-delete-delay-seconds", config.getInt("close-delete-delay-seconds", 10));

        type.welcome = EmbedTemplate.read(entry, "welcome.", EmbedTemplate.read(config, "welcome.", null));
        type.welcome.override("title", entry.getString("welcome-title"));
        type.welcome.override("description", entry.getString("welcome-description"));
        type.welcome.override("color", entry.getString("color"));
        type.questions = TicketQuestion.read(entry);
        return type;
    }

    String setting(String key, String fallback) {
        return config.getString(key, fallback);
    }

    /** A setting of a type, or the one for all tickets. */
    private String setting(ConfigurationSection entry, String key) {
        String value = entry.getString(key);
        if (value == null) value = config.getString(key);
        return value == null ? "" : value;
    }

    /** Role names or IDs, written as a list or as one text with commas. */
    static List<String> roles(ConfigurationSection section, String key, List<String> fallback) {
        List<String> values = section.isList(key) ? section.getStringList(key)
            : section.isSet(key) || section.getString(key) != null ? List.of(String.valueOf(section.get(key)).split(",")) : null;
        if (values == null) return fallback;
        List<String> roles = new ArrayList<>();
        for (String value : values) {
            if (!value.trim().isEmpty()) roles.add(value.trim());
        }
        return roles;
    }

    private void loadPanels() {
        panels.panels.clear();
        ConfigurationSection section = config.getConfigurationSection("panels");
        if (section == null || section.getKeys(false).isEmpty()) {
            panels.panels.put("default", readPanel("default", new org.bukkit.configuration.MemoryConfiguration()));
            return;
        }
        for (String id : section.getKeys(false)) {
            ConfigurationSection entry = section.getConfigurationSection(id);
            if (entry == null) continue;
            String safeId = id.toLowerCase().replaceAll("[^a-z0-9_-]", "_");
            panels.panels.put(safeId, readPanel(safeId, entry));
        }
    }

    private PanelConfig readPanel(String id, ConfigurationSection entry) {
        PanelConfig panel = new PanelConfig(id);
        panel.channelSpec = entry.getString("channel", "");
        panel.mode = entry.getString("mode", config.getString("panel.mode", "buttons"));
        panel.selectPlaceholder = entry.getString("select-placeholder", config.getString("panel.select-placeholder", "Select a ticket type"));
        panel.buttonsPerRow = Math.max(1, Math.min(5, entry.getInt("buttons-per-row", config.getInt("panel.buttons-per-row", 5))));
        panel.embed = EmbedTemplate.read(entry, "", EmbedTemplate.read(config, "panel.", null));
        panel.typeIds.addAll(entry.getStringList("types"));
        return panel;
    }

    TicketType defaultTicketType() {
        return ticketTypes.values().iterator().next();
    }

    private TicketType resolveTicketType(String id) {
        if (id != null) {
            TicketType type = ticketTypes.get(id);
            if (type != null) return type;
        }
        return defaultTicketType();
    }

    Color parseColor(String hex, Color fallback) {
        return plugin.getEmbedUtils().parseColor(hex, fallback);
    }

    /**
     * Create a new ticket
     */
    public void createTicket(Player player, String subject) {
        createTicket(player, subject, defaultTicketType().priority);
    }

    public void createTicket(Player player, String subject, TicketPriority priority) {
        createTicket(player, subject, priority, (TicketType) null);
    }

    public void createTicket(Player player, String subject, TicketPriority priority, String typeId) {
        createTicket(player, subject, priority, resolveTicketType(typeId));
    }

    public void createTicket(Player player, String subject, TicketPriority priority, TicketType type) {
        createTicket(player, subject, priority, type, null);
    }

    /** Why this player cannot open a ticket of this type now, or null when they can. */
    String whyNoTicket(Player player, TicketType type) {
        String userId = plugin.getAdminUtils().getDiscordId(player);
        if (userId == null) return null; // createTicket explains how to link
        Guild guild = isDiscordReady() ? plugin.getDiscordManager().getMainGuild() : null;
        Member member = guild == null ? null : guild.getMemberById(userId);
        Refusal refusal = member == null ? checkLimits(userId, type) : checkMember(member, type);
        return refusal == null ? null : texts.text(refusal.message, refusal.values);
    }

    public void openTicketGui(Player player) {
        menu.open(player);
    }

    /** Answer a ticket from in-game. Without a ticket number the player's only ticket is used. */
    public void replyFromGame(Player player, String ticketId, String message) {
        replies.reply(player, ticketId, message);
    }

    public void listTickets(Player player) {
        replies.list(player);
    }

    void createTicket(Player player, String subject, TicketPriority priority, TicketType type, List<String> answers) {
        plugin.getDatabaseManager().getDiscordId(player.getUniqueId())
            .thenAccept(userId -> {
                if (userId == null) {
                    SchedulerCompat.runTask(plugin, () ->
                        plugin.getMessageManager().sendError(player, "errors.discord-not-linked"));
                    return;
                }

                // Check ticket limit
                int currentTickets = userTicketCount.getOrDefault(userId, 0);
                if (currentTickets >= maxOpenTickets) {
                    Map<String, String> placeholders = new HashMap<>();
                    placeholders.put("%max%", String.valueOf(maxOpenTickets));
                    SchedulerCompat.runTask(plugin, () ->
                        plugin.getMessageManager().sendError(player, "errors.max-tickets", placeholders));
                    return;
                }
                TicketType finalType = type != null ? type : defaultTicketType();
                Guild guild = plugin.getDiscordManager() == null || !plugin.getDiscordManager().isReady()
                    ? null : plugin.getDiscordManager().getMainGuild();
                Member member = guild == null ? null : guild.getMemberById(userId);
                if (member == null) {
                    SchedulerCompat.runTask(plugin, () ->
                        plugin.getMessageManager().sendError(player, "errors.ticket-create-failed"));
                    return;
                }
                Refusal refusal = checkMember(member, finalType);
                if (refusal != null) {
                    String text = texts.text(refusal.message, refusal.values);
                    SchedulerCompat.runTask(plugin, () -> plugin.getMessageManager().sendRawMessage(player, "&c" + text));
                    return;
                }

                // Create ticket in Discord. The player is told when the channel exists.
                createDiscordTicket(userId, player.getName(), subject, priority, finalType, answers);
            })
            .exceptionally(throwable -> {
                SchedulerCompat.runTask(plugin, () ->
                    plugin.getMessageManager().sendError(player, "verification.verification-failed"));
                plugin.getLogger().warning("Failed to create ticket for " + player.getName() + ": " + throwable.getMessage());
                return null;
            });
    }
    
    Button createButton(String style, String customId, String label) {
        if (style == null) return null;
        switch (style.toUpperCase()) {
            case "PRIMARY":
                return Button.primary(customId, label);
            case "SECONDARY":
                return Button.secondary(customId, label);
            case "SUCCESS":
                return Button.success(customId, label);
            case "DANGER":
                return Button.danger(customId, label);
            case "LINK":
                if (customId.startsWith("http://") || customId.startsWith("https://")) {
                    return Button.link(customId, label);
                }
                return null;
            default:
                return null;
        }
    }

    TextChannel resolveTextChannel(Guild guild, String idOrName) {
        if (idOrName == null || idOrName.trim().isEmpty()) return null;
        String value = idOrName.trim();
        if (value.matches("\\d+")) {
            TextChannel byId = guild.getTextChannelById(value);
            if (byId != null) return byId;
            byId = plugin.getDiscordManager().getTextChannelById(value);
            if (byId != null) return byId;
        }
        String name = channelName(value);
        return guild.getTextChannels().stream().filter(channel -> name.equals(channelName(channel.getName()))).findFirst().orElse(null);
    }

    /** Discord writes the name of a new text channel in small letters and with dashes. */
    static String channelName(String name) {
        return name.trim().replaceFirst("^#", "").toLowerCase(java.util.Locale.ROOT).replaceAll("[\\s-]+", "-");
    }

    private static boolean memberHasRole(Member member, List<String> roles) {
        return member != null && member.getRoles().stream().anyMatch(role -> roles.stream()
            .anyMatch(wanted -> wanted.equals(role.getId()) || wanted.equalsIgnoreCase(role.getName())));
    }

    private void notifyTicketFailure(String userId, String minecraftName, String message, String... values) {
        String text = texts.text(message, values);
        SchedulerCompat.runTask(plugin, () -> {
            Player player = minecraftName == null ? null : plugin.getServer().getPlayerExact(minecraftName);
            if (player != null) plugin.getMessageManager().sendRawMessage(player, "&c" + text);
        });
        Guild guild = isDiscordReady() ? plugin.getDiscordManager().getMainGuild() : null;
        TextChannel channel = guild == null ? null : panels.findPanelChannel(guild);
        if (channel == null) return;
        channel.sendMessage("<@" + userId + ">").addEmbeds(texts.error(message, values).build())
            .queue(sent -> sent.delete().queueAfter(60, TimeUnit.SECONDS, deleted -> {}, failure -> {}), failure -> {});
    }

    private List<Role> resolveRoles(Guild guild, List<String> specs) {
        List<Role> roles = new ArrayList<>();
        for (String spec : specs) {
            Role role = resolveRole(guild, spec);
            if (role != null && !roles.contains(role)) roles.add(role);
        }
        return roles;
    }

    private Role resolveRole(Guild guild, String idOrName) {
        if (idOrName == null || idOrName.trim().isEmpty()) return null;
        String value = idOrName.trim();
        if (value.matches("\\d+")) {
            Role byId = guild.getRoleById(value);
            if (byId != null) return byId;
        }
        return guild.getRolesByName(value, true).stream().findFirst().orElse(null);
    }
    
    private void createDiscordTicket(String userId, String minecraftName, String subject) {
        createDiscordTicket(userId, minecraftName, subject, defaultTicketType().priority, defaultTicketType());
    }

    private void createDiscordTicket(String userId, String minecraftName, String subject, TicketPriority priority) {
        createDiscordTicket(userId, minecraftName, subject, priority, defaultTicketType());
    }

    private void createDiscordTicket(String userId, String minecraftName, String subject,
                                     TicketPriority priority, TicketType type) {
        createDiscordTicket(userId, minecraftName, subject, priority, type, null);
    }

    private void createDiscordTicket(String userId, String minecraftName, String fullSubject,
                                     TicketPriority priority, TicketType type, List<String> answers) {
        Guild guild = plugin.getDiscordManager().getMainGuild();
        if (guild == null) return;

        Member member = guild.getMemberById(userId);
        if (member == null) return;

        final TicketPriority finalPriority = priority != null ? priority : TicketPriority.MEDIUM;
        final TicketType finalType = type != null ? type : defaultTicketType();
        final String subject = limit(fullSubject, 100);

        // Get Minecraft UUID for database operations
        plugin.getDatabaseManager().getMinecraftUuid(userId)
            .thenAccept(minecraftUuid -> {
                if (minecraftUuid == null) {
                    warning("Ticket not created for " + member.getEffectiveName() + ": no linked Minecraft account");
                    notifyTicketFailure(userId, minecraftName, "not-verified");
                    return;
                }

                // Check if user already has too many open tickets
                plugin.getDatabaseManager().getOpenTicketsCount(minecraftUuid)
                    .thenAccept(openCount -> {
                        if (openCount >= maxOpenTickets) {
                            notifyTicketFailure(userId, minecraftName, "limit-reached", "%max%", String.valueOf(maxOpenTickets));
                            return;
                        }
                        if (checkLimits(userId, finalType) != null) {
                            return; // Already handled in button interaction
                        }

                        // Create ticket in database first
                        plugin.getDatabaseManager().createTicket(minecraftUuid, subject)
                            .thenAccept(dbTicketId -> {
                                if (dbTicketId <= 0) {
                                    plugin.getLogger().severe("Failed to create ticket in database");
                                    notifyTicketFailure(userId, minecraftName, "create-failed");
                                    return;
                                }
                                
                                // Create Discord channel
                                createDiscordChannel(guild, member, userId, minecraftName, subject,
                                    dbTicketId, finalPriority, finalType, answers);
                            })
                            .exceptionally(throwable -> {
                                warning("Could not create ticket for " + member.getEffectiveName()
                                    + ": " + throwable.getMessage());
                                notifyTicketFailure(userId, minecraftName, "create-failed");
                                return null;
                            });
                    })
                    .exceptionally(throwable -> {
                        warning("Could not read the open ticket count for " + member.getEffectiveName()
                            + ": " + throwable.getMessage());
                        notifyTicketFailure(userId, minecraftName, "create-failed");
                        return null;
                    });
            })
            .exceptionally(throwable -> {
                warning("Could not read the linked account of " + member.getEffectiveName() + ": " + throwable.getMessage());
                notifyTicketFailure(userId, minecraftName, "create-failed");
                return null;
            });
    }

    /** What the bot needs in a channel that is hidden from everyone. It can only pass on what it has itself. */
    private static EnumSet<Permission> botPermissions(Guild guild) {
        EnumSet<Permission> needed = EnumSet.of(Permission.VIEW_CHANNEL, Permission.MESSAGE_SEND, Permission.MESSAGE_HISTORY,
            Permission.MESSAGE_EMBED_LINKS, Permission.MESSAGE_ATTACH_FILES, Permission.MANAGE_CHANNEL);
        needed.removeIf(permission -> !guild.getSelfMember().hasPermission(permission));
        return needed;
    }

    static String limit(String text, int length) {
        return EmbedTemplate.limit(text, length);
    }

    private void createDiscordChannel(Guild guild, Member member, String userId, String minecraftName,
                                       String subject, int dbTicketId, TicketPriority priority, TicketType type,
                                       List<String> answers) {
        TicketPriority finalPriority = priority != null ? priority : TicketPriority.MEDIUM;
        TicketType finalType = type != null ? type : defaultTicketType();
        Ticket ticket = new Ticket(String.valueOf(dbTicketId), userId, minecraftName, subject, "");
        ticket.priority = finalPriority;
        ticket.type = finalType;
        if (answers != null) ticket.answers.addAll(answers);

        // Create ticket channel
        Category category = getOrCreateCategory(guild, finalType.category);
        TextChannel ticketChannel;
        try {
            ticketChannel = guild.createTextChannel(channelNameOf(ticket, finalType.channelNameFormat))
                .setParent(category)
                .setTopic(topicOf(ticket))
                .addPermissionOverride(guild.getPublicRole(), null, EnumSet.of(Permission.VIEW_CHANNEL))
                .addPermissionOverride(guild.getSelfMember(), botPermissions(guild), null)
                .addPermissionOverride(member, EnumSet.of(Permission.VIEW_CHANNEL, Permission.MESSAGE_SEND), null)
                .complete();
        } catch (Exception e) {
            warning("Could not create a channel for ticket #" + dbTicketId + ": " + e.getMessage());
            plugin.getDatabaseManager().closeTicket(dbTicketId);
            notifyTicketFailure(userId, minecraftName, "channel-failed");
            return;
        }

        List<Role> supporters = resolveRoles(guild, finalType.supportRoles);
        for (Role role : supporters) {
            ticketChannel.upsertPermissionOverride(role)
                .setAllowed(Permission.VIEW_CHANNEL, Permission.MESSAGE_SEND, Permission.MESSAGE_MANAGE)
                .queue();
        }

        // Update database with channel ID
        plugin.getDatabaseManager().updateTicketChannel(dbTicketId, ticketChannel.getId());

        ticket.channelId = ticketChannel.getId();
        ticket.dbId = dbTicketId;
        activeTickets.put(String.valueOf(dbTicketId), ticket);
        channelToTicket.put(ticketChannel.getId(), String.valueOf(dbTicketId));
        userTicketCount.merge(userId, 1, Integer::sum);
        creationCooldowns.put(userId, System.currentTimeMillis());

        // Send welcome message
        setActionButtons(ticket);
        ticketChannel.sendMessage(buildWelcome(ticket))
            .queue(sentMessage -> {
                ticket.welcomeMessageId = sentMessage.getId();
                saveActiveTickets();
                debug("Captured welcome message id " + ticket.welcomeMessageId + " for ticket #" + ticket.id);
                if (config.getBoolean("welcome.pin", false)
                    && guild.getSelfMember().hasPermission(ticketChannel, Permission.MESSAGE_MANAGE)) {
                    sentMessage.pin().queue(null, failure -> {});
                }
            });

        // Tell the staff
        List<Role> pinged = config.getBoolean("ping-support", true) ? new ArrayList<>(supporters) : new ArrayList<>();
        for (Role role : resolveRoles(guild, finalType.pingRoles)) {
            if (!pinged.contains(role)) pinged.add(role);
        }
        if (!pinged.isEmpty()) {
            Map<String, String> values = placeholders(ticket);
            List<String> mentions = new ArrayList<>();
            for (Role role : pinged) mentions.add(role.getAsMention());
            values.put("%roles%", String.join(" ", mentions));
            String ping = limit(applyPlaceholders(finalType.pingMessage, values), 2000);
            if (!ping.isBlank()) ticketChannel.sendMessage(ping).queue();
        }

        // Log ticket creation
        logTicketAction(String.valueOf(dbTicketId), "created", member.getEffectiveName());
        saveActiveTickets();

        // Notify player in-game if online
        plugin.getDatabaseManager().getMinecraftUuid(userId)
            .thenAccept(uuid -> {
                if (uuid != null) {
                    Player player = Bukkit.getPlayer(uuid);
                    if (player != null && player.isOnline()) {
                        Map<String, String> placeholders = new HashMap<>();
                        placeholders.put("%id%", String.valueOf(dbTicketId));
                        placeholders.put("%type%", finalType.label);
                        placeholders.put("%priority%", finalPriority.label);
                        String ticketUrl = guild.getId() + "/" + ticketChannel.getId();
                        String link = "https://discord.com/channels/" + ticketUrl;
                        SchedulerCompat.runTask(plugin, () -> {
                            plugin.getMessageManager().sendMessage(player, "tickets.created", placeholders);
                            plugin.getMessageManager().sendClickableLink(player,
                                "&7Open your ticket in Discord: &b" + link, link);
                        });
                    }
                }
            });
    }

    /** One of the buttons in config.yml, such as "close" with close-label, close-emoji and close-style. */
    private Button configuredButton(String customId, String name) {
        String label = config.getString("buttons." + name + "-label", "");
        String emoji = config.getString("buttons." + name + "-emoji", "");
        String style = config.getString("buttons." + name + "-style", "SECONDARY");
        // Discord needs a label or an emoji
        Button button = createButton(style, customId, label.isBlank() ? customId : limit(label, 80));
        if (button == null) button = Button.secondary(customId, label.isBlank() ? customId : limit(label, 80));
        if (emoji(emoji) != null) button = button.withEmoji(emoji(emoji));
        return label.isBlank() && emoji(emoji) != null ? Button.of(button.getStyle(), customId, emoji(emoji)) : button;
    }

    /** A normal emoji, or one of the server such as <:name:id>. Returns null for an empty or broken one. */
    static Emoji emoji(String text) {
        if (text == null || text.trim().isEmpty()) return null;
        try {
            return Emoji.fromFormatted(text.trim());
        } catch (Exception e) {
            return null;
        }
    }

    static List<net.dv8tion.jda.api.interactions.components.ActionRow> rows(List<Button> buttons, int perRow) {
        List<net.dv8tion.jda.api.interactions.components.ActionRow> rows = new ArrayList<>();
        for (int i = 0; i < buttons.size() && rows.size() < 5; i += perRow) {
            rows.add(net.dv8tion.jda.api.interactions.components.ActionRow.of(buttons.subList(i, Math.min(buttons.size(), i + perRow))));
        }
        return rows;
    }
    
    private class TicketListener extends ListenerAdapter {
        @Override
        public void onButtonInteraction(ButtonInteractionEvent event) {
            String buttonId = event.getComponentId();

            // Feedback buttons are pressed in DMs, where there is no member
            if (buttonId.startsWith("feedback:")) {
                handleFeedback(event, buttonId);
                return;
            }
            if (event.getMember() == null) return;

            if (buttonId.startsWith("create_ticket")) {
                String typeId = buttonId.contains(":")
                    ? buttonId.substring(buttonId.indexOf(':') + 1)
                    : null;
                handleCreateTicket(event, typeId, null);
            } else if (buttonId.equals("close_ticket")) {
                handleCloseTicket(event);
            } else if (buttonId.equals("close_ticket_confirm")) {
                resolveTicketChannel(event.getChannel().getId(), ticketId -> confirmedClose(event, ticketId, null), () -> notATicket(event));
            } else if (buttonId.equals("close_ticket_reason")) {
                event.replyModal(Modal.create("close_ticket_reason", limit(texts.read("close-reason").get("title"), Modal.MAX_TITLE_LENGTH))
                    .addActionRow(TextInput.create("reason", limit(texts.read("close-reason").get("description"), 45), TextInputStyle.PARAGRAPH).setMaxLength(500).build())
                    .build()).queue();
            } else if (buttonId.equals("claim_ticket")) {
                handleClaimTicket(event);
            } else if (buttonId.equals("unclaim_ticket")) {
                unclaim(event);
            } else if (buttonId.equals("reopen_ticket")) {
                reopen(event, event.getChannel().getId());
            }
        }
        
        @Override
        public void onStringSelectInteraction(StringSelectInteractionEvent event) {
            String componentId = event.getComponentId();
            if (!componentId.startsWith("create_ticket_menu")) return;
            if (event.getMember() == null || event.getValues().isEmpty()) return;
            handleCreateTicket(event, event.getValues().get(0), null);
        }

        @Override
        public void onModalInteraction(ModalInteractionEvent event) {
            String modalId = event.getModalId();
            if (modalId.equals("close_ticket_reason") && event.getMember() != null) {
                String reason = event.getValue("reason").getAsString().trim();
                resolveTicketChannel(event.getChannel().getId(), ticketId -> confirmedClose(event, ticketId, reason), () -> notATicket(event));
                return;
            }
            if (!modalId.startsWith("ticket_questions")) return;
            if (event.getMember() == null) return;
            handleModalAnswers(event);
        }

        @Override
        public void onMessageReceived(MessageReceivedEvent event) {
            if (event.getAuthor().isBot()) return;
            
            String channelId = event.getChannel().getId();
            String ticketId = resolveTicketId(channelId);
            
            if (ticketId != null) {
                Ticket ticket = activeTickets.get(ticketId);
                if (ticket != null) {
                    activity(ticket);
                    ticket.addMessage(event.getAuthor().getName(), event.getMessage().getContentRaw());
                    if (event.getAuthor().getId().equals(ticket.userId)) return;
                    if (ticket.firstResponseAt == 0) ticket.firstResponseAt = System.currentTimeMillis();
                    if (inGameReplies && ticket.userId != null) {
                        String author = event.getMember() != null ? event.getMember().getEffectiveName() : event.getAuthor().getName();
                        replies.fromDiscord(ticket, event.getMessage(), author);
                    }
                }
            }
        }
    }
    
    private void handleCreateTicket(GenericComponentInteractionCreateEvent event, String typeId, List<String> answers) {
        Member member = event.getMember();
        String userId = member.getId();
        final TicketType type = resolveTicketType(typeId);

        Refusal refusal = checkMember(member, type);
        if (refusal != null) {
            event.replyEmbeds(texts.error(refusal.message, refusal.values).build())
                .setEphemeral(true).queue();
            return;
        }

        if (answers == null && !type.questions.isEmpty()) {
            openQuestionsModal(event, type);
            return;
        }

        // Check if verified and get Minecraft name
        plugin.getDatabaseManager().getMinecraftName(userId)
            .thenAccept(minecraftName -> {
                if (minecraftName == null) {
                    event.replyEmbeds(texts.warning("not-verified").build())
                        .setEphemeral(true).queue();
                    return;
                }

                event.replyEmbeds(texts.info("creating").build())
                    .setEphemeral(true).queue();
                createDiscordTicket(userId, minecraftName, type.subject, type.priority, type, answers);
            })
            .exceptionally(throwable -> {
                plugin.getLogger().severe("Error checking verification status: " + throwable.getMessage());
                event.replyEmbeds(texts.error("check-failed").build())
                    .setEphemeral(true).queue();
                return null;
            });
    }

    private void openQuestionsModal(GenericComponentInteractionCreateEvent event, TicketType type) {
        Modal.Builder modal = Modal.create("ticket_questions:" + type.id,
            limit(applyPlaceholders(config.getString("questions-title", "New %type% Ticket"), TicketTexts.values("%type%", type.label)), Modal.MAX_TITLE_LENGTH));
        for (int i = 0; i < type.questions.size(); i++) modal.addActionRow(type.questions.get(i).input(i));
        try {
            event.replyModal(modal.build()).queue();
        } catch (Exception e) {
            debug("Could not open the ticket questions modal: " + e.getMessage());
        }
    }

    private void handleModalAnswers(ModalInteractionEvent event) {
        String modalId = event.getModalId();
        String typeId = modalId.contains(":") ? modalId.substring(modalId.indexOf(':') + 1) : null;
        final TicketType type = resolveTicketType(typeId);
        Member member = event.getMember();
        if (member == null) return;
        String userId = member.getId();

        List<String> answers = new ArrayList<>();
        for (ModalMapping mapping : event.getValues()) {
            if (mapping.getId() != null && mapping.getId().startsWith("q")) {
                answers.add(mapping.getAsString());
            }
        }

        event.deferReply(true).queue();

        Refusal refusal = checkMember(member, type);
        if (refusal != null) {
            event.getHook().sendMessageEmbeds(texts.error(refusal.message, refusal.values).build()).queue();
            return;
        }

        plugin.getDatabaseManager().getMinecraftName(userId)
            .thenAccept(minecraftName -> {
                if (minecraftName == null) {
                    event.getHook().sendMessageEmbeds(texts.warning("not-verified").build()).queue();
                    return;
                }
                event.getHook().sendMessageEmbeds(texts.info("creating").build()).queue();
                createDiscordTicket(userId, minecraftName, type.subject, type.priority, type, answers);
            })
            .exceptionally(throwable -> {
                plugin.getLogger().severe("Error checking verification status: " + throwable.getMessage());
                event.getHook().sendMessageEmbeds(texts.error("check-failed").build()).queue();
                return null;
            });
    }

    private void handleCloseTicket(ButtonInteractionEvent event) {
        resolveTicketChannel(event.getChannel().getId(),
            ticketId -> applyCloseTicketButton(event, ticketId),
            () -> event.replyEmbeds(texts.error("not-a-ticket").build())
                .setEphemeral(true).queue());
    }

    private void applyCloseTicketButton(ButtonInteractionEvent event, String ticketId) {
        Ticket ticket = activeTickets.get(ticketId);
        if (ticket == null) return;

        // Check permissions
        Member member = event.getMember();
        if (!canMemberClose(member, ticket)) {
            event.replyEmbeds(texts.error("close-denied").build())
                .setEphemeral(true).queue();
            return;
        }

        if (confirmClose) {
            event.replyEmbeds(texts.warning(ticket.type != null && ticket.type.deleteDelaySeconds > 0 ? "close-question" : "close-question-keep").build())
                .addActionRow(configuredButton("close_ticket_confirm", "confirm-close"),
                    configuredButton("close_ticket_reason", "close-reason"))
                .setEphemeral(true).queue();
            return;
        }
        confirmedClose(event, ticketId, null);
    }

    private void confirmedClose(net.dv8tion.jda.api.interactions.callbacks.IReplyCallback event, String ticketId, String reason) {
        Ticket ticket = activeTickets.get(ticketId);
        if (ticket == null || event.getMember() == null || !canMemberClose(event.getMember(), ticket)) {
            event.replyEmbeds(texts.error("not-closed").build())
                .setEphemeral(true).queue();
            return;
        }
        event.replyEmbeds(texts.info("closing").build())
            .setEphemeral(true).queue();
        closeTicket(ticketId, event.getMember(), reason);
    }

    private void handleClaimTicket(ButtonInteractionEvent event) {
        resolveTicketChannel(event.getChannel().getId(),
            ticketId -> applyClaimTicket(event, ticketId),
            () -> notATicket(event));
    }

    private void notATicket(net.dv8tion.jda.api.interactions.callbacks.IReplyCallback event) {
        event.replyEmbeds(texts.error("not-open").build())
            .setEphemeral(true).queue();
    }

    private void applyClaimTicket(ButtonInteractionEvent event, String ticketId) {
        Member member = event.getMember();

        Ticket ticket = activeTickets.get(ticketId);
        if (ticket == null) return;

        // Check if member has support role
        boolean isSupport = memberHasRole(member, ticket.type != null ? ticket.type.supportRoles : supportRoles);

        if (!isSupport) {
            event.replyEmbeds(texts.error("claim-denied").build())
                .setEphemeral(true).queue();
            return;
        }

        if (ticket.claimedBy != null) {
            event.replyEmbeds(texts.embed("already-claimed", EmbedUtils.WARNING, placeholders(ticket)).build())
                .setEphemeral(true).queue();
            return;
        }

        ticket.claimedBy = member.getEffectiveName();
        ticket.claimedById = member.getId();
        lockForOthers(ticket, member, true);

        event.replyEmbeds(texts.embed("claimed", EmbedUtils.SUCCESS, placeholders(ticket)).build()).queue();

        // Update channel topic and welcome embed to include the claim
        setActionButtons(ticket);
        updateChannelTopic(ticket);
        refreshWelcomeMessage(ticket);

        logTicketAction(ticketId, "claimed", member.getEffectiveName());
        saveActiveTickets();
    }
    
    private void closeTicket(String ticketId, Member closer, String reason) {
        closeTicket(ticketId, closer.getEffectiveName(), closer, reason);
    }

    private void closeTicket(String ticketId, String closedBy, Member closer, String fullReason) {
        String reason = limit(fullReason, 500);
        Ticket ticket = activeTickets.remove(ticketId);
        if (ticket == null) return;
        ticket.closeReason = reason;

        channelToTicket.remove(ticket.channelId);
        // Tickets recovered from the database have no Discord user if the account was unlinked
        if (ticket.userId != null) {
            userTicketCount.merge(ticket.userId, -1, Integer::sum);
        }

        if (ticket.dbId > 0) {
            // Whoever claimed the ticket handled it, otherwise the staff member who closed it
            boolean staffClosed = closer != null && !closer.getId().equals(ticket.userId);
            String handler = ticket.claimedById != null ? ticket.claimedById : staffClosed ? closer.getId() : null;
            int firstResponse = ticket.firstResponseAt == 0 ? -1 : (int) ((ticket.firstResponseAt - ticket.createdAt) / 1000);
            plugin.getDatabaseManager().closeTicket(ticket.dbId, handler, firstResponse);
        }

        Guild guild = plugin.getDiscordManager().getMainGuild();
        TextChannel channel = guild != null ? guild.getTextChannelById(ticket.channelId) : null;
        if (channel != null) {
            int delay = (ticket.type != null ? ticket.type : defaultTicketType()).deleteDelaySeconds;
            ticket.deleteAt = delay > 0 ? System.currentTimeMillis() + delay * 1000L : 0;
            closedTickets.put(ticketId, ticket);
        }
        saveActiveTickets();

        // Read the messages before the channel is deleted
        java.util.concurrent.CompletableFuture<?> archived = !saveTranscript
            ? java.util.concurrent.CompletableFuture.completedFuture(null)
            : transcripts.collect(ticket, channel).thenAccept(messages -> transcripts.archive(ticket, messages, closedBy));
        if (channel != null) {
            archived.whenComplete((done, failure) -> {
                if (failure != null) warning("Could not archive ticket #" + ticket.id + ": " + failure.getMessage());
                announceClosed(ticket, channel, closedBy, reason);
            });
        }

        if (feedbackEnabled && ticket.userId != null) {
            sendFeedbackPrompt(ticket, reason);
        }
        tellCreatorInGame(ticket, closedBy);
        logTicketAction(ticketId, "closed", closedBy);
    }

    private void announceClosed(Ticket ticket, TextChannel channel, String closedBy, String reason) {
        // Reopened while the transcript was being made
        if (!closedTickets.containsKey(ticket.id)) return;
        int delay = (ticket.type != null ? ticket.type : defaultTicketType()).deleteDelaySeconds;
        Map<String, String> values = placeholders(ticket);
        values.put("%by%", closedBy);
        values.put("%reason%", reason);
        values.put("%deleted%", ticket.deleteAt > 0 ? "<t:" + (System.currentTimeMillis() / 1000 + delay) + ":R>" : "");
        EmbedTemplate template = fillServerPlaceholders(texts.read("closed"), ticket.minecraftName);
        EmbedBuilder closeEmbed = texts.embed("closed", template, EmbedUtils.BRAND_SECONDARY, values);
        plugin.getEmbedUtils().applyStyle("ticket-closed", closeEmbed, values);
        net.dv8tion.jda.api.requests.restaction.MessageCreateAction message = channel.sendMessageEmbeds(closeEmbed.build());
        if (config.getBoolean("buttons.reopen-enabled", true)) message.setActionRow(configuredButton("reopen_ticket", "reopen"));
        message.queue(null, error -> warning("Could not post in ticket #" + ticket.id + ": " + error.getMessage()));

        if (ticket.deleteAt > 0) {
            deleteLater(ticket, channel, delay);
        } else {
            updateChannelTopic(ticket);
            setCreatorAccess(ticket, channel, false);
        }
    }

    private void deleteLater(Ticket ticket, TextChannel channel, long seconds) {
        // Reopened while the transcript was being made
        if (!closedTickets.containsKey(ticket.id)) return;
        pendingDeletions.put(ticket.id, channel.delete().queueAfter(seconds, TimeUnit.SECONDS, deleted -> {
            pendingDeletions.remove(ticket.id);
            closedTickets.remove(ticket.id);
            changed();
        }, error -> {
            pendingDeletions.remove(ticket.id);
            warning("Could not delete the channel of ticket #" + ticket.id + ": " + error.getMessage());
        }));
    }

    /** In a closed ticket the creator can still read, but not write. */
    private void setCreatorAccess(Ticket ticket, TextChannel channel, boolean write) {
        Member creator = ticket.userId == null ? null : channel.getGuild().getMemberById(ticket.userId);
        if (creator == null) return;
        channel.upsertPermissionOverride(creator)
            .setAllowed(write ? EnumSet.of(Permission.VIEW_CHANNEL, Permission.MESSAGE_SEND) : EnumSet.of(Permission.VIEW_CHANNEL))
            .setDenied(write ? EnumSet.noneOf(Permission.class) : EnumSet.of(Permission.MESSAGE_SEND))
            .queue(null, error -> warning("Could not change access to ticket #" + ticket.id + ": " + error.getMessage()));
    }

    private void reopen(net.dv8tion.jda.api.interactions.callbacks.IReplyCallback event, String channelId) {
        Ticket ticket = closedTickets.values().stream()
            .filter(closed -> channelId.equals(closed.channelId)).findFirst().orElse(null);
        if (ticket == null) {
            event.replyEmbeds(texts.error("nothing-to-reopen").build())
                .setEphemeral(true).queue();
            return;
        }
        if (event.getMember() == null || !canMemberClose(event.getMember(), ticket)) {
            event.replyEmbeds(texts.error("reopen-denied").build()).setEphemeral(true).queue();
            return;
        }
        // Two people can press the button at the same time
        if (!closedTickets.remove(ticket.id, ticket)) return;
        java.util.concurrent.ScheduledFuture<?> deletion = pendingDeletions.remove(ticket.id);
        if (deletion != null) deletion.cancel(false);

        ticket.deleteAt = 0;
        ticket.closeReason = null;
        ticket.autoCloseWarningSent = false;
        ticket.lastActivity = System.currentTimeMillis();
        activeTickets.put(ticket.id, ticket);
        channelToTicket.put(ticket.channelId, ticket.id);
        if (ticket.userId != null) userTicketCount.merge(ticket.userId, 1, Integer::sum);
        if (ticket.dbId > 0) plugin.getDatabaseManager().reopenTicket(ticket.dbId);
        saveActiveTickets();

        TextChannel channel = event.getGuild().getTextChannelById(ticket.channelId);
        if (channel != null) {
            setCreatorAccess(ticket, channel, true);
            updateChannelTopic(ticket);
        }
        event.replyEmbeds(texts.success("reopened", "%member%", event.getMember().getAsMention()).build()).queue();
        logTicketAction(ticket.id, "reopened", event.getMember().getEffectiveName());
    }

    private void unclaim(net.dv8tion.jda.api.interactions.callbacks.IReplyCallback event) {
        resolveTicketChannel(((net.dv8tion.jda.api.interactions.Interaction) event).getMessageChannel().getId(), ticketId -> {
            Ticket ticket = activeTickets.get(ticketId);
            Member member = event.getMember();
            if (ticket == null || member == null) return;
            if (ticket.claimedBy == null) {
                event.replyEmbeds(texts.warning("not-claimed").build())
                    .setEphemeral(true).queue();
                return;
            }
            if (!member.getId().equals(ticket.claimedById) && !member.hasPermission(Permission.MANAGE_CHANNEL)) {
                event.replyEmbeds(texts.embed("release-denied", EmbedUtils.ERROR, placeholders(ticket)).build()).setEphemeral(true).queue();
                return;
            }
            lockForOthers(ticket, ticket.claimedById == null ? null : event.getGuild().getMemberById(ticket.claimedById), false);
            ticket.claimedBy = null;
            ticket.claimedById = null;
            setActionButtons(ticket);
            updateChannelTopic(ticket);
            refreshWelcomeMessage(ticket);
            saveActiveTickets();
            event.replyEmbeds(texts.embed("released", EmbedUtils.INFO, placeholders(ticket)).build()).queue();
            logTicketAction(ticketId, "released", member.getEffectiveName());
        }, () -> event.replyEmbeds(texts.error("not-a-ticket").build()).setEphemeral(true).queue());
    }

    /** Close and claim (or release) buttons, followed by the ones staff added. */
    void setActionButtons(Ticket ticket) {
        ticket.welcomeButtons.removeIf(button -> button.getId() != null
            && (button.getId().equals("close_ticket") || button.getId().endsWith("claim_ticket")));
        int position = 0;
        if (config.getBoolean("buttons.close-enabled", true)) {
            ticket.welcomeButtons.add(position++, configuredButton("close_ticket", "close"));
        }
        if (config.getBoolean("buttons.claim-enabled", true)) {
            ticket.welcomeButtons.add(position, ticket.claimedBy == null
                ? configuredButton("claim_ticket", "claim") : configuredButton("unclaim_ticket", "release"));
        }
    }

    /** With claim-lock only the staff member who claimed a ticket can write in it. The others can still read. */
    private void lockForOthers(Ticket ticket, Member claimer, boolean lock) {
        if (!config.getBoolean("claim-lock", false)) return;
        try {
            changeAccess(ticket, claimer, lock);
        } catch (RuntimeException e) { // The bot may not manage permissions
            warning("Could not change access to ticket #" + ticket.id + ": " + e.getMessage());
        }
    }

    private void changeAccess(Ticket ticket, Member claimer, boolean lock) {
        Guild guild = plugin.getDiscordManager().getMainGuild();
        TextChannel channel = guild == null ? null : guild.getTextChannelById(ticket.channelId);
        if (channel == null) return;
        java.util.function.Consumer<Throwable> failed = error ->
            warning("Could not change access to ticket #" + ticket.id + ": " + error.getMessage());
        // The claimer first, so that they are never locked out
        if (claimer != null && !claimer.getId().equals(ticket.userId) && !ticket.participants.containsKey(claimer.getId())) {
            if (lock) {
                channel.upsertPermissionOverride(claimer).grant(Permission.VIEW_CHANNEL, Permission.MESSAGE_SEND).queue(null, failed);
            } else if (channel.getPermissionOverride(claimer) != null) {
                channel.getPermissionOverride(claimer).delete().queue(null, failed);
            }
        }
        for (Role role : resolveRoles(guild, (ticket.type != null ? ticket.type : defaultTicketType()).supportRoles)) {
            if (lock) {
                channel.upsertPermissionOverride(role).deny(Permission.MESSAGE_SEND).queue(null, failed);
            } else {
                channel.upsertPermissionOverride(role).grant(Permission.MESSAGE_SEND).queue(null, failed);
            }
        }
    }

    private void showStaffStats(SlashCommandInteractionEvent event, Member member) {
        if (!member.hasPermission(Permission.MANAGE_CHANNEL) && !memberHasRole(member, supportRoles)) {
            event.replyEmbeds(texts.error("staff-only").build())
                .setEphemeral(true).queue();
            return;
        }
        int days = event.getOption("days") == null ? 0 : (int) Math.max(1, Math.min(3650, event.getOption("days").getAsLong()));
        event.deferReply(true).queue();
        plugin.getDatabaseManager().getTicketStaffStats(days).whenComplete((rows, failure) -> {
            if (failure != null) {
                warning("Could not read the ticket stats: " + failure.getMessage());
                event.getHook().editOriginal("The stats could not be read. Please try again later.").queue();
                return;
            }
            StringBuilder text = new StringBuilder();
            for (DatabaseManager.TicketStaffStats row : rows) {
                text.append("<@").append(row.discordId).append("> - **").append(row.tickets).append("** tickets");
                if (row.rating > 0) text.append(String.format(java.util.Locale.ROOT, ", rated %.1f/5", row.rating));
                if (row.firstResponseSeconds >= 0) text.append(", first reply after ").append(shortDuration((long) row.firstResponseSeconds));
                text.append('\n');
            }
            event.getHook().editOriginalEmbeds(EmbedUtils.infoEmbed(
                days == 0 ? "Ticket Staff" : "Ticket Staff - last " + days + " day(s)",
                text.length() == 0 ? "No closed tickets yet." : text.toString()).build()).queue();
        });
    }

    static String shortDuration(long seconds) {
        if (seconds < 60) return seconds + "s";
        if (seconds < 3600) return seconds / 60 + "m";
        if (seconds < 86400) return seconds / 3600 + "h " + seconds % 3600 / 60 + "m";
        return seconds / 86400 + "d " + seconds % 86400 / 3600 + "h";
    }

    private void tellCreatorInGame(Ticket ticket, String closedBy) {
        java.util.UUID uuid = ticket.userId == null ? null : plugin.getAdminUtils().getMinecraftUUID(ticket.userId);
        if (uuid == null) return;
        SchedulerCompat.runTask(plugin, () -> {
            Player player = Bukkit.getPlayer(uuid);
            if (player == null) return;
            Map<String, String> placeholders = new HashMap<>();
            placeholders.put("%id%", ticket.id);
            placeholders.put("%by%", closedBy);
            placeholders.put("%handled_by%", ticket.claimedBy != null ? ticket.claimedBy : "Nobody");
            plugin.getMessageManager().sendMessage(player, "tickets.closed", placeholders);
            if (ticket.claimedBy != null) {
                plugin.getMessageManager().sendMessage(player, "tickets.handled-by", placeholders);
            }
        });
    }

    private void sendFeedbackPrompt(Ticket ticket, String reason) {
        Guild guild = plugin.getDiscordManager() != null ? plugin.getDiscordManager().getMainGuild() : null;
        if (guild == null) return;
        Member creator = guild.getMemberById(ticket.userId);
        if (creator == null) return;

        Map<String, String> values = placeholders(ticket);
        values.put("%reason%", reason);
        values.put("%server%", guild.getName());
        EmbedBuilder embed = texts.embed("feedback", EmbedUtils.INFO, values);

        List<Button> stars = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            stars.add(Button.secondary("feedback:" + ticket.id + ":" + i, String.valueOf(i)));
        }

        creator.getUser().openPrivateChannel().queue(
            privateChannel -> privateChannel.sendMessageEmbeds(embed.build())
                .setActionRow(stars)
                .queue(
                    success -> debug("Sent feedback prompt for ticket #" + ticket.id),
                    error -> debug("Failed to send feedback prompt: " + error.getMessage())),
            error -> debug("Could not open DM for feedback prompt: " + error.getMessage()));
    }

    private void handleFeedback(ButtonInteractionEvent event, String buttonId) {
        // The question is only sent to the creator of the ticket, as a private message
        if (event.isFromGuild()) return;
        String[] parts = buttonId.split(":", 3);
        if (parts.length < 3) return;
        int stars;
        try {
            stars = Integer.parseInt(parts[2]);
        } catch (NumberFormatException e) {
            return;
        }
        if (stars < 1 || stars > 5) return;

        String ticketId = parts[1];
        String base = "feedback." + ticketId + ".";
        data.set(base + "user-id", event.getUser().getId());
        data.set(base + "stars", stars);
        data.set(base + "closed-at", System.currentTimeMillis());
        saveData();
        try {
            plugin.getDatabaseManager().rateTicket(Integer.parseInt(ticketId), stars);
        } catch (NumberFormatException ignored) {
        }

        event.replyEmbeds(texts.success("feedback-thanks", "%id%", ticketId, "%stars%", String.valueOf(stars)).build())
            .setEphemeral(true).queue();
        info("Ticket #" + ticketId + " rated " + stars + "/5 by " + event.getUser().getName());
    }

    private void startAutoCloseTask() {
        if (autoCloseTask != null) {
            autoCloseTask.cancel();
        }
        autoCloseTask = SchedulerCompat.runTaskTimerAsync(plugin, () -> {
            long warningMillis = (long) autoCloseWarningMinutes * 60 * 1000L;
            long currentTime = System.currentTimeMillis();

            for (Ticket ticket : activeTickets.values()) {
                int hours = ticket.type != null && ticket.type.autoCloseHours > 0
                    ? ticket.type.autoCloseHours : inactiveHours;
                long inactiveMillis = hours * 60 * 60 * 1000L;
                long inactiveFor = currentTime - ticket.lastActivity;
                if (inactiveFor > inactiveMillis) {
                    final String tid = ticket.id;
                    SchedulerCompat.runTask(plugin, () ->
                        closeTicket(tid, "System (Inactivity)", null, "Inactivity"));
                } else if (autoCloseWarningEnabled
                    && !ticket.autoCloseWarningSent
                    && inactiveFor > (inactiveMillis - warningMillis)) {
                    ticket.autoCloseWarningSent = true;
                    sendAutoCloseWarning(ticket, hours, autoCloseWarningMinutes);
                }
            }
        }, 20L * 60 * 30, 20L * 60 * 30); // Check every 30 minutes
    }

    private void sendAutoCloseWarning(Ticket ticket, int inactiveHours, int warningMinutes) {
        if (plugin.getDiscordManager() == null
            || !plugin.getDiscordManager().isReady()
            || plugin.getDiscordManager().getMainGuild() == null) {
            return;
        }
        TextChannel channel = plugin.getDiscordManager().getMainGuild()
            .getTextChannelById(ticket.channelId);
        if (channel == null) return;

        Map<String, String> values = placeholders(ticket);
        values.put("%minutes%", String.valueOf(warningMinutes));
        values.put("%hours%", String.valueOf(inactiveHours));
        EmbedBuilder embed = texts.embed("auto-close-warning", EmbedUtils.WARNING, values);

        channel.sendMessageEmbeds(embed.build()).queue();
        info("Sent auto-close warning for ticket #" + ticket.id);
    }
    
    String supportRoleLabel() {
        Guild guild = isDiscordReady() ? plugin.getDiscordManager().getMainGuild() : null;
        return guild == null ? String.join(", ", supportRoles) : roleNames(guild, supportRoles);
    }

    String ticketCategoryLabel() {
        Guild guild = isDiscordReady() ? plugin.getDiscordManager().getMainGuild() : null;
        Category category = guild != null && ticketCategoryName.matches("\\d+") ? guild.getCategoryById(ticketCategoryName) : null;
        return category != null ? category.getName() : ticketCategoryName;
    }

    Category getOrCreateCategory(Guild guild, String name) {
        String categoryName = name == null || name.isEmpty() ? ticketCategoryName : name;
        if (categoryName.matches("\\d+")) {
            Category byId = guild.getCategoryById(categoryName);
            if (byId != null) return byId;
        }
        return guild.getCategoriesByName(categoryName, true).stream()
            .findFirst()
            .orElseGet(() -> guild.createCategory(categoryName).complete());
    }

    String applyPlaceholders(String template, Map<String, String> placeholders) {
        return EmbedTemplate.fill(template, placeholders);
    }
    
    void logTicketAction(String ticketId, String action, String user) {
        info("Ticket #" + ticketId + " " + action + " by " + user);
    }
    
    private void loadData() {
        dataFile = new File(plugin.getDataFolder(), "tickets.yml");
        if (!dataFile.exists()) {
            try {
                if (!dataFile.getParentFile().exists()) {
                    dataFile.getParentFile().mkdirs();
                }
                dataFile.createNewFile();
            } catch (Exception e) {
                warning("Could not create tickets.yml: " + e.getMessage());
            }
        }
        data = YamlConfiguration.loadConfiguration(dataFile);
        panels.load(data);
    }

    synchronized void saveData() {
        if (data == null || dataFile == null) return;
        try {
            data.save(dataFile);
        } catch (Exception e) {
            warning("Could not save tickets.yml: " + e.getMessage());
        }
    }

    synchronized void saveActiveTickets() {
        if (data == null) return;

        unsavedChanges = false;
        // Until the bot is connected, the file knows more than the memory
        if (restored) {
            saveTickets("active", activeTickets);
            saveTickets("closed", closedTickets);
        }
        panels.save(data);
        saveData();
    }

    private void saveTickets(String path, Map<String, Ticket> tickets) {
        data.set(path, null);
        for (Ticket ticket : tickets.values()) {
            String base = path + "." + ticket.id + ".";
            data.set(base + "user-id", ticket.userId);
            data.set(base + "minecraft", ticket.minecraftName);
            data.set(base + "subject", ticket.subject);
            data.set(base + "description", ticket.description);
            data.set(base + "answers", new ArrayList<>(ticket.answers));
            data.set(base + "channel-id", ticket.channelId);
            data.set(base + "message-id", ticket.welcomeMessageId);
            data.set(base + "priority", ticket.priority != null ? ticket.priority.name() : "MEDIUM");
            data.set(base + "type", ticket.type != null ? ticket.type.id : "default");
            data.set(base + "claimed-by", ticket.claimedBy);
            data.set(base + "claimed-by-id", ticket.claimedById);
            data.set(base + "created-at", ticket.createdAt);
            data.set(base + "last-activity", ticket.lastActivity);
            data.set(base + "first-response-at", ticket.firstResponseAt);
            data.set(base + "unread", ticket.unread);
            if (ticket.deleteAt > 0) data.set(base + "delete-at", ticket.deleteAt);
            List<String> participantEntries = new ArrayList<>();
            for (Map.Entry<String, String> participant : ticket.participants.entrySet()) {
                participantEntries.add(participant.getKey() + "|" + participant.getValue());
            }
            data.set(base + "participants", participantEntries);
        }
    }

    /** Save soon, for things that change often. */
    void changed() {
        unsavedChanges = true;
    }

    void activity(Ticket ticket) {
        ticket.lastActivity = System.currentTimeMillis();
        ticket.autoCloseWarningSent = false;
        changed();
    }

    String channelUrl(Ticket ticket) {
        Guild guild = plugin.getDiscordManager().getMainGuild();
        return "https://discord.com/channels/" + (guild == null ? "@me" : guild.getId()) + "/" + ticket.channelId;
    }

    /**
     * Restore tickets that survived a server restart.
     */
    private void restoreActiveTickets() {
        if (data == null) return;
        Guild guild = plugin.getDiscordManager().getMainGuild();
        if (guild == null) return;

        for (Ticket ticket : readTickets("closed", guild)) {
            closedTickets.put(ticket.id, ticket);
            if (ticket.deleteAt > 0) {
                long seconds = Math.max(5, (ticket.deleteAt - System.currentTimeMillis()) / 1000);
                deleteLater(ticket, guild.getTextChannelById(ticket.channelId), seconds);
            }
        }
        List<Ticket> open = readTickets("active", guild);
        for (Ticket ticket : open) {
            if (activeTickets.putIfAbsent(ticket.id, ticket) != null) continue;
            channelToTicket.put(ticket.channelId, ticket.id);
            if (ticket.userId != null) userTicketCount.merge(ticket.userId, 1, Integer::sum);
        }
        if (!open.isEmpty()) {
            info("Restored " + open.size() + " active ticket(s)");
        }
        restored = true;
        saveActiveTickets();
    }

    private List<Ticket> readTickets(String path, Guild guild) {
        List<Ticket> tickets = new ArrayList<>();
        ConfigurationSection section = data.getConfigurationSection(path);
        if (section == null) return tickets;
        for (String id : section.getKeys(false)) {
            ConfigurationSection entry = section.getConfigurationSection(id);
            if (entry == null) continue;

            String channelId = entry.getString("channel-id", "");
            if (channelId.isEmpty() || guild.getTextChannelById(channelId) == null) {
                continue;
            }

            String userId = entry.getString("user-id", "").isEmpty() ? null : entry.getString("user-id");
            String minecraftName = entry.getString("minecraft", "Unknown");
            String subject = entry.getString("subject", "General Support");

            Ticket ticket = new Ticket(id, userId, minecraftName, subject, channelId);
            try {
                ticket.dbId = Integer.parseInt(id);
            } catch (NumberFormatException ignored) {
                ticket.dbId = -1;
            }
            ticket.welcomeMessageId = entry.getString("message-id", null);
            ticket.priority = TicketPriority.fromString(entry.getString("priority", "MEDIUM"));
            ticket.type = resolveTicketType(entry.getString("type", null));
            ticket.claimedBy = entry.getString("claimed-by", null);
            ticket.claimedById = entry.getString("claimed-by-id", null);
            ticket.description = entry.getString("description", "");
            ticket.answers.addAll(entry.getStringList("answers"));
            ticket.firstResponseAt = entry.getLong("first-response-at");
            ticket.unread = entry.getInt("unread");
            ticket.deleteAt = entry.getLong("delete-at");
            ticket.createdAt = entry.getLong("created-at", System.currentTimeMillis());
            ticket.lastActivity = entry.getLong("last-activity", System.currentTimeMillis());
            for (String participantEntry : entry.getStringList("participants")) {
                String[] parts = participantEntry.split("\\|", 2);
                if (parts.length == 2 && !parts[0].isEmpty()) {
                    ticket.participants.put(parts[0], parts[1]);
                }
            }
            setActionButtons(ticket);

            tickets.add(ticket);
        }
        return tickets;
    }

    /**
     * Resolve the active ticket for a channel, repairing the lookup map if it
     * went stale (for example after a reload or a missed event).
     */
    private String resolveTicketId(String channelId) {
        if (channelId == null) return null;
        String ticketId = channelToTicket.get(channelId);
        if (ticketId != null) return ticketId;
        for (Map.Entry<String, Ticket> entry : activeTickets.entrySet()) {
            Ticket ticket = entry.getValue();
            if (ticket != null && channelId.equals(ticket.channelId)) {
                channelToTicket.put(channelId, entry.getKey());
                return entry.getKey();
            }
        }
        return null;
    }

    /**
     * Resolve the ticket for a channel, rebuilding it from the database when
     * the in-memory registry no longer knows about it.
     */
    private void resolveTicketChannel(String channelId, Consumer<String> onResolved, Runnable onMissing) {
        String ticketId = resolveTicketId(channelId);
        if (ticketId != null) {
            onResolved.accept(ticketId);
            return;
        }
        plugin.getDatabaseManager().getOpenTicketByChannel(channelId)
            .thenAccept(recovery -> {
                if (recovery == null) {
                    onMissing.run();
                    return;
                }
                registerRecoveredTicket(recovery);
                onResolved.accept(String.valueOf(recovery.id));
            })
            .exceptionally(throwable -> {
                warning("Ticket recovery failed for channel " + channelId + ": " + throwable.getMessage());
                onMissing.run();
                return null;
            });
    }

    /**
     * Rebuild an in-memory ticket from a database row and register its channel.
     */
    private void registerRecoveredTicket(DatabaseManager.TicketRecovery recovery) {
        String ticketId = String.valueOf(recovery.id);
        if (activeTickets.containsKey(ticketId)) return;
        String subject = recovery.subject != null && !recovery.subject.isEmpty()
            ? recovery.subject : "General Support";
        String minecraftName = recovery.minecraftName != null ? recovery.minecraftName : "Unknown";
        Ticket ticket = new Ticket(ticketId, recovery.discordId, minecraftName, subject, recovery.channelId);
        ticket.dbId = recovery.id;
        setActionButtons(ticket);
        activeTickets.put(ticketId, ticket);
        channelToTicket.put(recovery.channelId, ticketId);
        if (recovery.discordId != null) {
            userTicketCount.merge(recovery.discordId, 1, Integer::sum);
        }
        info("Recovered ticket #" + ticketId + " from the database");
        SchedulerCompat.runTask(plugin, this::saveActiveTickets);
    }

    /**
     * Rebuild open tickets that exist in the database but not in memory.
     */
    private void recoverOpenTicketsFromDatabase() {
        Guild guild = plugin.getDiscordManager() != null ? plugin.getDiscordManager().getMainGuild() : null;
        if (guild == null) return;
        plugin.getDatabaseManager().closeTicketsWithoutChannel()
            .thenCompose(closed -> {
                if (closed > 0) {
                    info("Closed " + closed + " ticket(s) that never got a Discord channel");
                }
                return plugin.getDatabaseManager().getOpenTicketChannels();
            })
            .thenAccept(rows -> {
                int recovered = 0;
                int closed = 0;
                for (DatabaseManager.TicketRecovery row : rows) {
                    if (row.channelId == null || row.channelId.isEmpty()) continue;
                    if (channelToTicket.containsKey(row.channelId)) continue;
                    if (guild.getTextChannelById(row.channelId) == null) {
                        plugin.getDatabaseManager().closeTicket(row.id);
                        closed++;
                        continue;
                    }
                    registerRecoveredTicket(row);
                    recovered++;
                }
                if (recovered > 0) {
                    info("Recovered " + recovered + " ticket(s) from the database");
                }
                if (closed > 0) {
                    info("Closed " + closed + " ticket(s) whose Discord channel no longer exists");
                }
            })
            .exceptionally(throwable -> {
                warning("Could not recover tickets from the database: " + throwable.getMessage());
                return null;
            });
    }

    private String formatDuration(long millis) {
        long hours = TimeUnit.MILLISECONDS.toHours(millis);
        long minutes = TimeUnit.MILLISECONDS.toMinutes(millis) % 60;
        return String.format("%d hours, %d minutes", hours, minutes);
    }

    /**
     * Build the welcome message of a ticket. Used for initial send and in-place edits.
     */
    MessageCreateData buildWelcome(Ticket ticket) {
        TicketType type = ticket.type != null ? ticket.type : defaultTicketType();
        Map<String, String> values = placeholders(ticket);
        EmbedTemplate filled = fillServerPlaceholders(type.welcome, ticket.minecraftName).map(text -> EmbedTemplate.fill(text, values));
        EmbedBuilder embed = filled.build(parseColor(filled.get("color"), (ticket.priority != null ? ticket.priority : TicketPriority.MEDIUM).color));

        if (config.getBoolean("welcome.show-info-field", true)) {
            addField(embed, applyPlaceholders(config.getString("welcome.info-title", "Ticket Information"), values),
                TicketTexts.fillLines(config.getString("welcome.info-text",
                    "Created: %created%\nStatus: %status%\nPriority: %priority_emoji% %priority%\nParticipants: %participants%"), values));
        }
        if (!ticket.answers.isEmpty() && config.getBoolean("welcome.show-answers", true)) {
            StringBuilder form = new StringBuilder();
            for (int i = 0; i < ticket.answers.size(); i++) {
                String question = i < type.questions.size() ? type.questions.get(i).question : "Question " + (i + 1);
                if (form.length() > 0) form.append("\n\n");
                form.append("**").append(question).append("**\n").append(ticket.answers.get(i));
            }
            addField(embed, applyPlaceholders(config.getString("welcome.answers-title", "Form Answers"), values), form.toString());
        }
        plugin.getEmbedUtils().applyStyle("ticket-welcome", embed, values);
        EmbedTemplate.fit(embed);

        List<Button> buttons = new ArrayList<>(ticket.welcomeButtons);
        for (Map<?, ?> link : config.getMapList("buttons.links")) {
            try {
                buttons.add(Button.link(applyPlaceholders(String.valueOf(link.get("url")), values), limit(String.valueOf(link.get("label")), 80))
                    .withEmoji(emoji(link.get("emoji") == null ? null : link.get("emoji").toString())));
            } catch (IllegalArgumentException e) {
                warning("A button in features.tickets.buttons.links is not valid: " + e.getMessage());
            }
        }
        MessageCreateBuilder message = new MessageCreateBuilder().setContent(limit(filled.get("content"), 2000));
        if (!embed.isEmpty()) message.setEmbeds(embed.build());
        return message.setComponents(rows(buttons, 5)).build();
    }

    private static void addField(EmbedBuilder embed, String title, String text) {
        if (embed.getFields().size() < 25 && !title.isBlank() && !text.isBlank()) embed.addField(limit(title, 256), limit(text, 1024), false);
    }

    /**
     * Re-render and in-place edit the welcome message for a ticket.
     */
    void refreshWelcomeMessage(Ticket ticket) {
        if (ticket.welcomeMessageId == null) {
            debug("Cannot refresh welcome message for ticket #" + ticket.id + " - no message id captured yet");
            return;
        }
        Guild guild = plugin.getDiscordManager() != null ? plugin.getDiscordManager().getMainGuild() : null;
        if (guild == null) return;
        TextChannel channel = guild.getTextChannelById(ticket.channelId);
        if (channel == null) return;

        try {
            channel.editMessageById(ticket.welcomeMessageId, MessageEditData.fromCreateData(buildWelcome(ticket)))
                .queue(
                    success -> debug("Refreshed welcome embed for ticket #" + ticket.id),
                    error -> warning("Failed to refresh welcome embed for ticket #" + ticket.id
                        + ": " + error.getMessage())
                );
        } catch (Exception e) {
            warning("Exception while refreshing welcome embed for ticket #" + ticket.id + ": " + e.getMessage());
        }
    }

    /**
     * Resolve a ticket from a slash command event's channel, falling back to
     * the database when the in-memory registry lost it. Sends an ephemeral
     * error embed when the channel really has no open ticket.
     */
    void resolveTicketFromEvent(SlashCommandInteractionEvent event, Consumer<Ticket> onResolved) {
        resolveTicketChannel(event.getChannel().getId(),
            ticketId -> {
                Ticket ticket = activeTickets.get(ticketId);
                if (ticket == null) {
                    event.replyEmbeds(texts.error("not-active").build())
                        .setEphemeral(true).queue();
                    return;
                }
                onResolved.accept(ticket);
            },
            () -> replyNotATicketChannel(event));
    }

    private void replyNotATicketChannel(SlashCommandInteractionEvent event) {
        if (panels.isPanelChannel(event.getChannel().getId())) {
            event.replyEmbeds(texts.info("panel-channel").build())
                .setEphemeral(true).queue();
            return;
        }
        event.replyEmbeds(texts.error("not-a-ticket").build())
            .setEphemeral(true).queue();
    }

    /**
     * Permission gate for ticket edits. Returns true if the member may edit the ticket.
     * Sends an ephemeral error embed and returns false otherwise.
     */
    boolean isSupport(Member member, Ticket ticket) {
        return member.hasPermission(Permission.MANAGE_CHANNEL)
            || memberHasRole(member, ticket.type != null ? ticket.type.supportRoles : supportRoles);
    }

    boolean checkEditPermission(SlashCommandInteractionEvent event, Member member, Ticket ticket) {
        if (member == null) {
            event.replyEmbeds(EmbedUtils.errorEmbed("Permission Denied",
                    "This command can only be used in a guild.").build())
                .setEphemeral(true).queue();
            return false;
        }
        boolean isCreator = member.getId().equals(ticket.userId);
        if (!isCreator && !isSupport(member, ticket)) {
            event.replyEmbeds(texts.error("edit-denied").build())
                .setEphemeral(true).queue();
            return false;
        }
        return true;
    }

}