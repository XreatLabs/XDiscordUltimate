package com.xreatlabs.xdiscordultimate.modules.tickets;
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
    private String supportRoleName;
    int maxOpenTickets;
    boolean autoCloseInactive;
    int inactiveHours;
    private boolean autoCloseWarningEnabled;
    private int autoCloseWarningMinutes;
    private boolean playerCanClose;
    private boolean saveTranscript;
    private int closeDeleteDelaySeconds;
    private String channelNameFormat;
    private String channelTopicFormat;

    // Panel customization
    private String panelTitle;
    private String panelDescription;
    private String panelColorHex;
    private String panelFooter;
    private String panelImage;
    private String panelThumbnail;
    String panelButtonLabel;
    private String panelButtonEmoji;
    private String panelButtonStyle;
    private String panelMode;
    private String panelSelectPlaceholder;

    // Welcome embed customization
    private String welcomeTitle;
    private String welcomeDescription;
    private String welcomeColorHex;
    private String welcomeFooter;
    private String welcomeThumbnail;
    private boolean welcomeShowInfoField;

    // Ticket action buttons
    private String closeButtonLabel;
    private String closeButtonEmoji;
    private String claimButtonLabel;
    private String claimButtonEmoji;

    // Creation limits, feedback and transcripts
    private int creationCooldownSeconds;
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
    private final TicketPanels panels;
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

    void updateChannelTopic(Ticket ticket) {
        if (plugin.getDiscordManager() == null || !plugin.getDiscordManager().isReady()) return;
        Guild guild = plugin.getDiscordManager().getMainGuild();
        if (guild == null) return;
        TextChannel channel = guild.getTextChannelById(ticket.channelId);
        if (channel == null) return;
        TicketPriority priority = ticket.priority != null ? ticket.priority : TicketPriority.MEDIUM;
        TicketType type = ticket.type != null ? ticket.type : defaultTicketType();
        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("%id%", ticket.id);
        placeholders.put("%type%", type.label);
        placeholders.put("%minecraft%", ticket.minecraftName);
        placeholders.put("%user%", "<@" + ticket.userId + ">");
        placeholders.put("%subject%", ticket.subject);
        placeholders.put("%priority%", priority.label);
        String topic = applyPlaceholders(channelTopicFormat, placeholders);
        if (ticket.claimedBy != null) {
            topic = topic + " | Claimed by " + ticket.claimedBy;
        }
        if (topic.length() > 1024) topic = topic.substring(0, 1024);
        channel.getManager().setTopic(topic).queue(
            success -> debug("Updated channel topic for ticket #" + ticket.id),
            error -> warning("Failed to update topic for ticket #" + ticket.id + ": " + error.getMessage())
        );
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
            event.replyEmbeds(EmbedUtils.errorEmbed("Ticket Not Found",
                    "This ticket is no longer active.").build())
                .setEphemeral(true).queue();
            return;
        }
        String priorityRole = ticket.type != null ? ticket.type.supportRole : supportRoleName;
        boolean isSupport = member.hasPermission(Permission.MANAGE_CHANNEL)
            || memberHasRole(member, priorityRole);
        if (!member.getId().equals(ticket.userId) && !isSupport) {
            event.replyEmbeds(EmbedUtils.errorEmbed("Permission Denied",
                    "Only the ticket creator or support staff may change this ticket's priority.").build())
                .setEphemeral(true).queue();
            return;
        }
        String levelStr = event.getOption("level").getAsString();
        TicketPriority priority = TicketPriority.fromString(levelStr);
        ticket.priority = priority;
        saveActiveTickets();

        EmbedBuilder reply = EmbedUtils.successEmbed("Priority Updated",
                "Ticket #" + ticket.id + " priority is now " + priority.label + ".")
            .setColor(priority.color);
        event.replyEmbeds(reply.build()).queue();
        info("Ticket #" + ticket.id + " priority changed to " + priority.label + " by " + member.getEffectiveName());

        TextChannel channel = event.getGuild().getTextChannelById(channelId);
        if (channel != null) {
            EmbedBuilder embed = EmbedUtils.infoEmbed("Priority Updated",
                "Ticket #" + ticket.id + " is now " + priority.label)
                .setColor(priority.color);
            channel.sendMessageEmbeds(embed.build()).queue();
        }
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
        int currentTickets = userTicketCount.getOrDefault(userId, 0);
        if (currentTickets >= maxOpenTickets) {
            event.getMessage().reply("You have reached the maximum number of open tickets (" + maxOpenTickets + ")").queue();
            return;
        }
        String limitError = checkTicketLimits(userId, defaultTicketType().id);
        if (limitError != null) {
            event.getMessage().reply(formatLimitError(limitError)).queue();
            return;
        }

        final String ticketSubject = subject.isEmpty() ? "General Support" : subject;

        plugin.getDatabaseManager().getMinecraftName(userId)
            .thenAccept(minecraftName -> {
                if (minecraftName == null) {
                    event.getMessage().reply("You must verify your Minecraft account first! Use `/verify` in-game.").queue();
                    return;
                }
                event.getMessage().reply("Creating your ticket...").queue();
                createDiscordTicket(userId, minecraftName, ticketSubject);
            })
            .exceptionally(throwable -> {
                event.getMessage().reply("An error occurred while checking your verification status.").queue();
                return null;
            });
    }

    private void handleTextCloseTicket(MessageReceivedEvent event, Member member, String reason) {
        resolveTicketChannel(event.getChannel().getId(),
            ticketId -> applyTextCloseTicket(event, member, reason, ticketId),
            () -> event.getMessage().reply("This is not a valid ticket channel!").queue());
    }

    private void applyTextCloseTicket(MessageReceivedEvent event, Member member, String reason, String ticketId) {
        Ticket ticket = activeTickets.get(ticketId);
        if (ticket == null) {
            event.getMessage().reply("Ticket not found.").queue();
            return;
        }

        if (!canMemberClose(member, ticket)) {
            event.getMessage().reply("You don't have permission to close this ticket!").queue();
            return;
        }

        event.getMessage().reply("Closing ticket...").queue();
        closeTicket(ticketId, member, reason.isEmpty() ? null : reason);
    }

    private boolean canMemberClose(Member member, Ticket ticket) {
        if (member.hasPermission(Permission.MANAGE_CHANNEL)) return true;
        String roleSpec = ticket.type != null ? ticket.type.supportRole : supportRoleName;
        if (memberHasRole(member, roleSpec)) {
            return true;
        }
        return playerCanClose && member.getId().equals(ticket.userId);
    }

    private void handleSlashCreateTicket(SlashCommandInteractionEvent event, Member member) {
        String userId = member.getId();
        int currentTickets = userTicketCount.getOrDefault(userId, 0);
        if (currentTickets >= maxOpenTickets) {
            event.replyEmbeds(EmbedUtils.errorEmbed("Limit Reached",
                    "You have reached the maximum number of open tickets (" + maxOpenTickets + ").").build())
                .setEphemeral(true).queue();
            return;
        }
        String limitError = checkTicketLimits(userId, defaultTicketType().id);
        if (limitError != null) {
            event.replyEmbeds(EmbedUtils.errorEmbed("Limit Reached",
                    formatLimitError(limitError)).build())
                .setEphemeral(true).queue();
            return;
        }

        final TicketPriority priority = event.getOption("priority") != null
            ? TicketPriority.fromString(event.getOption("priority").getAsString())
            : TicketPriority.MEDIUM;

        plugin.getDatabaseManager().getMinecraftName(userId)
            .thenAccept(minecraftName -> {
                if (minecraftName == null) {
                    event.replyEmbeds(EmbedUtils.warningEmbed("Verification Required",
                            "You must verify your Minecraft account first. Use `/verify` in-game.").build())
                        .setEphemeral(true).queue();
                    return;
                }

                String subject = event.getOption("subject") != null
                    ? event.getOption("subject").getAsString()
                    : "General Support";
                event.replyEmbeds(EmbedUtils.infoEmbed("Creating Ticket",
                        "Your support ticket is being created...").build())
                    .setEphemeral(true).queue();
                createDiscordTicket(userId, minecraftName, subject, priority);
            })
            .exceptionally(throwable -> {
                plugin.getLogger().severe("Error checking verification status: " + throwable.getMessage());
                event.replyEmbeds(EmbedUtils.errorEmbed("Verification Check Failed",
                        "An error occurred while checking your verification status.").build())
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
            event.replyEmbeds(EmbedUtils.errorEmbed("Ticket Not Found",
                    "This ticket is no longer active.").build())
                .setEphemeral(true).queue();
            return;
        }

        if (!canMemberClose(member, ticket)) {
            event.replyEmbeds(EmbedUtils.errorEmbed("Permission Denied",
                    "Only the ticket creator or support staff may close this ticket.").build())
                .setEphemeral(true).queue();
            return;
        }

        String reason = event.getOption("reason") != null
            ? event.getOption("reason").getAsString().trim()
            : null;
        event.replyEmbeds(EmbedUtils.infoEmbed("Closing Ticket",
                "This ticket will be closed shortly.").build()).queue();
        closeTicket(ticketId, member, reason == null || reason.isEmpty() ? null : reason);
    }

    private void handleSlashParticipant(SlashCommandInteractionEvent event, Member member, boolean add) {
        resolveTicketFromEvent(event, ticket -> applyParticipantChange(event, member, add, ticket));
    }

    private void applyParticipantChange(SlashCommandInteractionEvent event, Member member, boolean add, Ticket ticket) {
        if (!checkEditPermission(event, member, ticket)) return;

        Member target = event.getOption("user").getAsMember();
        if (target == null) {
            event.replyEmbeds(EmbedUtils.errorEmbed("Member Not Found",
                    "That member could not be found in this server.").build())
                .setEphemeral(true).queue();
            return;
        }
        if (target.getId().equals(ticket.userId)) {
            event.replyEmbeds(EmbedUtils.errorEmbed("Invalid Member",
                    "The ticket creator is already part of this ticket.").build())
                .setEphemeral(true).queue();
            return;
        }

        TextChannel channel = event.getGuild().getTextChannelById(ticket.channelId);
        if (channel == null) {
            event.replyEmbeds(EmbedUtils.errorEmbed("Ticket Not Found",
                    "This ticket is no longer active.").build())
                .setEphemeral(true).queue();
            return;
        }

        if (add) {
            if (ticket.participants.containsKey(target.getId())) {
                event.replyEmbeds(EmbedUtils.warningEmbed("Already Added",
                        target.getAsMention() + " is already part of this ticket.").build())
                    .setEphemeral(true).queue();
                return;
            }
            ticket.participants.put(target.getId(), target.getEffectiveName());
            channel.upsertPermissionOverride(target)
                .setAllowed(Permission.VIEW_CHANNEL, Permission.MESSAGE_SEND)
                .queue();
            event.replyEmbeds(EmbedUtils.successEmbed("Member Added",
                    target.getAsMention() + " was added to the ticket.").build()).queue();
            channel.sendMessage(target.getAsMention() + " was added to this ticket by "
                + member.getEffectiveName()).queue();
            logTicketAction(ticket.id, "participant-added", member.getEffectiveName());
        } else {
            if (ticket.participants.remove(target.getId()) == null) {
                event.replyEmbeds(EmbedUtils.errorEmbed("Not A Participant",
                        target.getAsMention() + " is not part of this ticket.").build())
                    .setEphemeral(true).queue();
                return;
            }
            channel.upsertPermissionOverride(target)
                .setDenied(Permission.VIEW_CHANNEL)
                .queue();
            event.replyEmbeds(EmbedUtils.successEmbed("Member Removed",
                    target.getAsMention() + " was removed from the ticket.").build()).queue();
            logTicketAction(ticket.id, "participant-removed", member.getEffectiveName());
        }
        refreshWelcomeMessage(ticket);
        saveActiveTickets();
    }

    private String checkTicketLimits(String userId, String typeId) {
        if (creationCooldownSeconds > 0) {
            Long last = creationCooldowns.get(userId);
            if (last != null) {
                long remaining = (last + creationCooldownSeconds * 1000L) - System.currentTimeMillis();
                if (remaining > 0) {
                    return "cooldown:" + ((remaining + 999) / 1000);
                }
            }
        }
        int perTypeLimit = typeId != null ? maxOpenPerType.getOrDefault(typeId, 0) : 0;
        if (perTypeLimit > 0) {
            long count = activeTickets.values().stream()
                .filter(t -> userId.equals(t.userId))
                .filter(t -> t.type != null && typeId.equals(t.type.id))
                .count();
            if (count >= perTypeLimit) {
                return "type:" + typeId + ":" + perTypeLimit;
            }
        }
        return null;
    }

    private String formatLimitError(String limitError) {
        if (limitError.startsWith("cooldown:")) {
            return "Please wait " + limitError.substring("cooldown:".length())
                + " more second(s) before creating another ticket.";
        }
        String[] parts = limitError.split(":", 3);
        String label = resolveTicketType(parts[1]).label;
        return "You already have the maximum number of open '" + label + "' tickets (" + parts[2] + ").";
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

    private void loadConfiguration() {
        ConfigurationSection config = getConfig() != null ? getConfig() : new org.bukkit.configuration.MemoryConfiguration();

        ticketCategoryName = config.getString("ticket-category", "Support Tickets");
        ticketChannelName = config.getString("ticket-panel-channel", config.getString("transcript-channel", "ticket-logs"));
        transcriptChannelName = config.getString("transcript-channel", "ticket-logs");
        supportRoleName = config.getString("support-role", "Support");
        maxOpenTickets = config.getInt("max-open-tickets", 3);
        autoCloseInactive = config.getInt("auto-close-hours", 48) > 0;
        inactiveHours = config.getInt("auto-close-hours", 48);
        autoCloseWarningEnabled = config.getBoolean("auto-close-warning-enabled", true);
        // Default: warn 1 hour before close
        autoCloseWarningMinutes = config.getInt("auto-close-warning-minutes", 60);
        playerCanClose = config.getBoolean("player-close", true);
        saveTranscript = config.getBoolean("save-transcript", true);
        closeDeleteDelaySeconds = config.getInt("close-delete-delay-seconds", 10);
        channelNameFormat = config.getString("channel-name-format", "ticket-%id%");
        channelTopicFormat = config.getString("channel-topic-format",
            "Support ticket for %user% | MC: %minecraft% | Priority: %priority% | Type: %type%");

        panelTitle = config.getString("panel.title", "Support Tickets");
        panelDescription = config.getString("panel.description",
            "Create a ticket for help from staff.\n\n"
                + "• Max %max_tickets% open tickets per user\n"
                + "• Tickets close after %auto_close_hours% hours of inactivity\n"
                + "• Be respectful to support staff");
        panelColorHex = config.getString("panel.color", "");
        panelFooter = config.getString("panel.footer", "XDiscordUltimate Tickets");
        panelImage = config.getString("panel.image", "");
        panelThumbnail = config.getString("panel.thumbnail", "");
        panelButtonLabel = config.getString("panel.button-label", "Create Ticket");
        panelButtonEmoji = config.getString("panel.button-emoji", "🎫");
        panelButtonStyle = config.getString("panel.button-style", "PRIMARY");
        panelMode = config.getString("panel.mode", "buttons");
        panelSelectPlaceholder = config.getString("panel.select-placeholder", "Select a ticket type");

        welcomeTitle = config.getString("welcome.title", "Ticket #%id% - %priority%");
        welcomeDescription = config.getString("welcome.description",
            "Welcome %user%!\n\n"
                + "**Type:** %type%\n"
                + "**Subject:** %subject%\n"
                + "**Minecraft:** %minecraft%\n"
                + "**Priority:** %priority%\n"
                + "%description%\n"
                + "A support team member will be with you shortly.\n"
                + "Please describe your issue in detail.");
        welcomeColorHex = config.getString("welcome.color", "");
        welcomeFooter = config.getString("welcome.footer", "XDiscordUltimate Tickets");
        welcomeThumbnail = config.getString("welcome.thumbnail", "https://minotar.net/helm/%minecraft%/64.png");
        welcomeShowInfoField = config.getBoolean("welcome.show-info-field", true);

        closeButtonLabel = config.getString("buttons.close-label", "Close Ticket");
        closeButtonEmoji = config.getString("buttons.close-emoji", "🔒");
        claimButtonLabel = config.getString("buttons.claim-label", "Claim Ticket");
        claimButtonEmoji = config.getString("buttons.claim-emoji", "✋");

        confirmClose = config.getBoolean("close-confirmation", true);
        inGameReplies = config.getBoolean("in-game-replies", true);
        creationCooldownSeconds = config.getInt("creation-cooldown-seconds", 60);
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
        loadPanels(config);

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
                TicketType type = new TicketType(safeId, entry.getString("label", id));
                type.emoji = entry.getString("emoji", panelButtonEmoji);
                type.style = entry.getString("style", panelButtonStyle);
                type.category = entry.getString("category", ticketCategoryName);
                type.supportRole = entry.getString("support-role", supportRoleName);
                type.channelNameFormat = entry.getString("channel-name-format", channelNameFormat);
                type.subject = entry.getString("subject", entry.getString("label", "General Support"));
                type.welcomeTitle = entry.getString("welcome-title", null);
                type.welcomeDescription = entry.getString("welcome-description", null);
                type.color = entry.getString("color", null);
                type.guiMaterial = entry.getString("gui-material", "PAPER");
                type.optionDescription = entry.getString("description", "");
                type.pingRole = entry.getString("ping-role", "");
                type.transcriptChannel = entry.getString("transcript-channel", "");
                type.autoCloseHours = entry.getInt("auto-close-hours", -1);
                for (String question : entry.getStringList("questions")) {
                    if (question != null && !question.trim().isEmpty() && type.questions.size() < 5) {
                        type.questions.add(question.trim());
                    }
                }
                ticketTypes.put(safeId, type);
            }
        }
        if (ticketTypes.isEmpty()) {
            TicketType type = new TicketType("default", panelButtonLabel);
            type.emoji = panelButtonEmoji;
            type.style = panelButtonStyle;
            type.category = ticketCategoryName;
            type.supportRole = supportRoleName;
            type.channelNameFormat = channelNameFormat;
            type.subject = "General Support";
            ticketTypes.put("default", type);
        }
    }

    private void loadPanels(ConfigurationSection ticketsRoot) {
        panels.panels.clear();
        ConfigurationSection section = ticketsRoot != null
            ? ticketsRoot.getConfigurationSection("panels") : null;

        if (section == null || section.getKeys(false).isEmpty()) {
            PanelConfig panel = new PanelConfig("default");
            panel.title = panelTitle;
            panel.description = panelDescription;
            panel.color = panelColorHex;
            panel.image = panelImage;
            panel.thumbnail = panelThumbnail;
            panel.footer = panelFooter;
            panel.mode = panelMode;
            panel.selectPlaceholder = panelSelectPlaceholder;
            panels.panels.put("default", panel);
            return;
        }

        for (String id : section.getKeys(false)) {
            ConfigurationSection entry = section.getConfigurationSection(id);
            if (entry == null) continue;
            String safeId = id.toLowerCase().replaceAll("[^a-z0-9_-]", "_");
            PanelConfig panel = new PanelConfig(safeId);
            panel.channelSpec = entry.getString("channel", "");
            panel.mode = entry.getString("mode", panelMode);
            panel.title = entry.getString("title", panelTitle);
            panel.description = entry.getString("description", panelDescription);
            panel.color = entry.getString("color", panelColorHex);
            panel.image = entry.getString("image", panelImage);
            panel.thumbnail = entry.getString("thumbnail", panelThumbnail);
            panel.footer = entry.getString("footer", panelFooter);
            panel.selectPlaceholder = entry.getString("select-placeholder", panelSelectPlaceholder);
            panel.typeIds.addAll(entry.getStringList("types"));
            panels.panels.put(safeId, panel);
        }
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
        createTicket(player, subject, TicketPriority.MEDIUM);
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
        if (userTicketCount.getOrDefault(userId, 0) >= maxOpenTickets) {
            return "You have reached the maximum number of open tickets (" + maxOpenTickets + ").";
        }
        String limitError = checkTicketLimits(userId, type.id);
        return limitError == null ? null : formatLimitError(limitError);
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
                String limitError = checkTicketLimits(userId, finalType.id);
                if (limitError != null) {
                    SchedulerCompat.runTask(plugin, () ->
                        plugin.getMessageManager().sendRawMessage(player, "&c" + formatLimitError(limitError)));
                    return;
                }

                Guild guild = plugin.getDiscordManager() == null || !plugin.getDiscordManager().isReady()
                    ? null : plugin.getDiscordManager().getMainGuild();
                if (guild == null || guild.getMemberById(userId) == null) {
                    SchedulerCompat.runTask(plugin, () ->
                        plugin.getMessageManager().sendError(player, "errors.ticket-create-failed"));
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
        return guild.getTextChannelsByName(value, true).stream().findFirst().orElse(null);
    }

    private boolean memberHasRole(Member member, String roleSpec) {
        if (member == null || roleSpec == null || roleSpec.trim().isEmpty()) return false;
        String value = roleSpec.trim();
        if (value.matches("\\d+")) {
            return member.getRoles().stream().anyMatch(role -> role.getId().equals(value));
        }
        return member.getRoles().stream().anyMatch(role -> role.getName().equalsIgnoreCase(value));
    }

    private void notifyTicketFailure(String userId, String minecraftName, String reason) {
        SchedulerCompat.runTask(plugin, () -> {
            Player player = minecraftName == null ? null : plugin.getServer().getPlayerExact(minecraftName);
            if (player != null) {
                plugin.getMessageManager().sendRawMessage(player, "&cYour ticket could not be created: " + reason);
            }
        });
        Guild guild = plugin.getDiscordManager() != null ? plugin.getDiscordManager().getMainGuild() : null;
        if (guild == null) return;
        TextChannel panel = panels.resolvePanelChannel(guild);
        if (panel == null) return;
        panel.sendMessage("<@" + userId + "> Your ticket could not be created: " + reason).queue();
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
        createDiscordTicket(userId, minecraftName, subject, TicketPriority.MEDIUM, defaultTicketType());
    }

    private void createDiscordTicket(String userId, String minecraftName, String subject, TicketPriority priority) {
        createDiscordTicket(userId, minecraftName, subject, priority, defaultTicketType());
    }

    private void createDiscordTicket(String userId, String minecraftName, String subject,
                                     TicketPriority priority, TicketType type) {
        createDiscordTicket(userId, minecraftName, subject, priority, type, null);
    }

    private void createDiscordTicket(String userId, String minecraftName, String subject,
                                     TicketPriority priority, TicketType type, List<String> answers) {
        Guild guild = plugin.getDiscordManager().getMainGuild();
        if (guild == null) return;

        Member member = guild.getMemberById(userId);
        if (member == null) return;

        final TicketPriority finalPriority = priority != null ? priority : TicketPriority.MEDIUM;
        final TicketType finalType = type != null ? type : defaultTicketType();

        // Get Minecraft UUID for database operations
        plugin.getDatabaseManager().getMinecraftUuid(userId)
            .thenAccept(minecraftUuid -> {
                if (minecraftUuid == null) {
                    warning("Ticket not created for " + member.getEffectiveName() + ": no linked Minecraft account");
                    notifyTicketFailure(userId, minecraftName, "your Minecraft account is not linked.");
                    return;
                }

                // Check if user already has too many open tickets
                plugin.getDatabaseManager().getOpenTicketsCount(minecraftUuid)
                    .thenAccept(openCount -> {
                        if (openCount >= maxOpenTickets) {
                            notifyTicketFailure(userId, minecraftName, "you already have the maximum number of open tickets.");
                            return;
                        }
                        if (checkTicketLimits(userId, finalType.id) != null) {
                            return; // Already handled in button interaction
                        }

                        // Create ticket in database first
                        plugin.getDatabaseManager().createTicket(minecraftUuid, subject)
                            .thenAccept(dbTicketId -> {
                                if (dbTicketId <= 0) {
                                    plugin.getLogger().severe("Failed to create ticket in database");
                                    notifyTicketFailure(userId, minecraftName, "the ticket could not be saved. Please try again.");
                                    return;
                                }
                                
                                // Create Discord channel
                                createDiscordChannel(guild, member, userId, minecraftName, subject,
                                    dbTicketId, finalPriority, finalType, answers);
                            })
                            .exceptionally(throwable -> {
                                warning("Could not create ticket for " + member.getEffectiveName()
                                    + ": " + throwable.getMessage());
                                notifyTicketFailure(userId, minecraftName, "the ticket could not be saved. Please try again.");
                                return null;
                            });
                    })
                    .exceptionally(throwable -> {
                        warning("Could not read the open ticket count for " + member.getEffectiveName()
                            + ": " + throwable.getMessage());
                        notifyTicketFailure(userId, minecraftName, "the database did not answer. Please try again.");
                        return null;
                    });
            })
            .exceptionally(throwable -> {
                warning("Could not read the linked account of " + member.getEffectiveName() + ": " + throwable.getMessage());
                notifyTicketFailure(userId, minecraftName, "the database did not answer. Please try again.");
                return null;
            });
    }

    private void createDiscordChannel(Guild guild, Member member, String userId, String minecraftName,
                                       String subject, int dbTicketId, TicketPriority priority, TicketType type,
                                       List<String> answers) {
        TicketPriority finalPriority = priority != null ? priority : TicketPriority.MEDIUM;
        TicketType finalType = type != null ? type : defaultTicketType();

        Map<String, String> channelPlaceholders = new HashMap<>();
        channelPlaceholders.put("%id%", String.valueOf(dbTicketId));
        channelPlaceholders.put("%type%", finalType.label);
        channelPlaceholders.put("%minecraft%", minecraftName);
        channelPlaceholders.put("%user%", member.getEffectiveName());
        channelPlaceholders.put("%subject%", subject);
        channelPlaceholders.put("%priority%", finalPriority.label);

        String channelName = applyPlaceholders(finalType.channelNameFormat, channelPlaceholders);
        if (channelName.length() > 100) channelName = channelName.substring(0, 100);

        // Create ticket channel
        Category category = getOrCreateCategory(guild, finalType.category);
        TextChannel ticketChannel;
        try {
            ticketChannel = guild.createTextChannel(channelName)
                .setParent(category)
                .setTopic(applyPlaceholders(channelTopicFormat, channelPlaceholders))
                .addPermissionOverride(guild.getPublicRole(), null, EnumSet.of(Permission.VIEW_CHANNEL))
                .addPermissionOverride(member, EnumSet.of(Permission.VIEW_CHANNEL, Permission.MESSAGE_SEND), null)
                .complete();
        } catch (Exception e) {
            warning("Could not create a channel for ticket #" + dbTicketId + ": " + e.getMessage());
            plugin.getDatabaseManager().closeTicket(dbTicketId);
            notifyTicketFailure(userId, minecraftName, "the ticket channel could not be created. Please contact an administrator.");
            return;
        }

        // Add support role permissions
        Role supportRole = resolveRole(guild, finalType.supportRole);
        if (supportRole != null) {
            ticketChannel.upsertPermissionOverride(supportRole)
                .setAllowed(Permission.VIEW_CHANNEL, Permission.MESSAGE_SEND, Permission.MESSAGE_MANAGE)
                .queue();
        }

        // Update database with channel ID
        plugin.getDatabaseManager().updateTicketChannel(dbTicketId, ticketChannel.getId());

        // Create ticket object
        Ticket ticket = new Ticket(String.valueOf(dbTicketId), userId, minecraftName, subject, ticketChannel.getId());
        ticket.dbId = dbTicketId;
        ticket.priority = finalPriority;
        ticket.type = finalType;
        if (answers != null) {
            ticket.answers.addAll(answers);
        }
        activeTickets.put(String.valueOf(dbTicketId), ticket);
        channelToTicket.put(ticketChannel.getId(), String.valueOf(dbTicketId));
        userTicketCount.merge(userId, 1, Integer::sum);
        creationCooldowns.put(userId, System.currentTimeMillis());

        // Send welcome message
        EmbedBuilder welcomeEmbed = buildWelcomeEmbed(ticket);
        setActionButtons(ticket);

        ticketChannel.sendMessageEmbeds(welcomeEmbed.build())
            .setActionRow(new ArrayList<>(ticket.welcomeButtons))
            .queue(sentMessage -> {
                ticket.welcomeMessageId = sentMessage.getId();
                saveActiveTickets();
                debug("Captured welcome message id " + ticket.welcomeMessageId + " for ticket #" + ticket.id);
            });

        // Notify support role
        if (supportRole != null) {
            ticketChannel.sendMessage(supportRole.getAsMention() + " - New ticket created! (" + finalPriority.label + ")").queue();
        }
        if (finalType.pingRole != null && !finalType.pingRole.isEmpty()
            && (supportRole == null || (!finalType.pingRole.equals(supportRole.getId())
                && !finalType.pingRole.equalsIgnoreCase(supportRole.getName())))) {
            Role pingRole = resolveRole(guild, finalType.pingRole);
            if (pingRole != null) {
                ticketChannel.sendMessage(pingRole.getAsMention() + " - New " + finalType.label + " ticket").queue();
            }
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

    private Button buildActionButton(String style, String customId, String label, String emoji) {
        Button button = createButton(style, customId, label);
        if (button == null) button = Button.secondary(customId, label);
        if (emoji != null && !emoji.isEmpty()) {
            try {
                button = button.withEmoji(Emoji.fromUnicode(emoji));
            } catch (Exception ignored) {
            }
        }
        return button;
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
                resolveTicketChannel(event.getChannel().getId(), ticketId -> confirmedClose(event, ticketId, null), () -> { });
            } else if (buttonId.equals("close_ticket_reason")) {
                event.replyModal(Modal.create("close_ticket_reason", "Close ticket")
                    .addActionRow(TextInput.create("reason", "Reason", TextInputStyle.PARAGRAPH).setMaxLength(500).build())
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
                resolveTicketChannel(event.getChannel().getId(), ticketId -> confirmedClose(event, ticketId, reason), () -> { });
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

        // Check ticket limit
        int currentTickets = userTicketCount.getOrDefault(userId, 0);
        if (currentTickets >= maxOpenTickets) {
            event.replyEmbeds(EmbedUtils.errorEmbed("Limit Reached",
                    "You have reached the maximum number of open tickets (" + maxOpenTickets + ").").build())
                .setEphemeral(true).queue();
            return;
        }
        String limitError = checkTicketLimits(userId, type.id);
        if (limitError != null) {
            event.replyEmbeds(EmbedUtils.errorEmbed("Limit Reached",
                    formatLimitError(limitError)).build())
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
                    event.replyEmbeds(EmbedUtils.warningEmbed("Verification Required",
                            "You must verify your Minecraft account first. Use `/verify` in-game.").build())
                        .setEphemeral(true).queue();
                    return;
                }

                event.replyEmbeds(EmbedUtils.infoEmbed("Creating Ticket",
                        "Your support ticket is being created...").build())
                    .setEphemeral(true).queue();
                createDiscordTicket(userId, minecraftName, type.subject, TicketPriority.MEDIUM, type, answers);
            })
            .exceptionally(throwable -> {
                plugin.getLogger().severe("Error checking verification status: " + throwable.getMessage());
                event.replyEmbeds(EmbedUtils.errorEmbed("Verification Check Failed",
                        "An error occurred while checking your verification status.").build())
                    .setEphemeral(true).queue();
                return null;
            });
    }

    private void openQuestionsModal(GenericComponentInteractionCreateEvent event, TicketType type) {
        Modal.Builder modal = Modal.create("ticket_questions:" + type.id, "New " + type.label + " Ticket");
        int index = 0;
        for (String question : type.questions) {
            String placeholder = question.length() > 100 ? question.substring(0, 97) + "..." : question;
            TextInput input = TextInput
                .create("q" + index, String.valueOf(index + 1) + ". " + shortLabel(question),
                    TextInputStyle.PARAGRAPH)
                .setPlaceholder(placeholder)
                .setRequired(false)
                .setMaxLength(500)
                .build();
            modal.addActionRow(input);
            index++;
        }
        try {
            event.replyModal(modal.build()).queue();
        } catch (Exception e) {
            debug("Could not open the ticket questions modal: " + e.getMessage());
        }
    }

    private String shortLabel(String question) {
        if (question.length() <= 42) return question;
        return question.substring(0, 39) + "...";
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

        int currentTickets = userTicketCount.getOrDefault(userId, 0);
        if (currentTickets >= maxOpenTickets) {
            event.getHook().sendMessageEmbeds(EmbedUtils.errorEmbed("Limit Reached",
                    "You have reached the maximum number of open tickets (" + maxOpenTickets + ").").build()).queue();
            return;
        }
        String limitError = checkTicketLimits(userId, type.id);
        if (limitError != null) {
            event.getHook().sendMessageEmbeds(EmbedUtils.errorEmbed("Limit Reached",
                    formatLimitError(limitError)).build()).queue();
            return;
        }

        plugin.getDatabaseManager().getMinecraftName(userId)
            .thenAccept(minecraftName -> {
                if (minecraftName == null) {
                    event.getHook().sendMessageEmbeds(EmbedUtils.warningEmbed("Verification Required",
                            "You must verify your Minecraft account first. Use `/verify` in-game.").build()).queue();
                    return;
                }
                event.getHook().sendMessageEmbeds(EmbedUtils.infoEmbed("Creating Ticket",
                        "Your support ticket is being created...").build()).queue();
                createDiscordTicket(userId, minecraftName, type.subject, TicketPriority.MEDIUM, type, answers);
            })
            .exceptionally(throwable -> {
                plugin.getLogger().severe("Error checking verification status: " + throwable.getMessage());
                event.getHook().sendMessageEmbeds(EmbedUtils.errorEmbed("Verification Check Failed",
                        "An error occurred while checking your verification status.").build()).queue();
                return null;
            });
    }

    private void handleCloseTicket(ButtonInteractionEvent event) {
        resolveTicketChannel(event.getChannel().getId(),
            ticketId -> applyCloseTicketButton(event, ticketId),
            () -> event.replyEmbeds(EmbedUtils.errorEmbed("Not a Ticket Channel",
                    "This button can only be used inside an active ticket channel.").build())
                .setEphemeral(true).queue());
    }

    private void applyCloseTicketButton(ButtonInteractionEvent event, String ticketId) {
        Ticket ticket = activeTickets.get(ticketId);
        if (ticket == null) return;

        // Check permissions
        Member member = event.getMember();
        if (!canMemberClose(member, ticket)) {
            event.replyEmbeds(EmbedUtils.errorEmbed("Permission Denied",
                    "Only the ticket creator or support staff may close this ticket.").build())
                .setEphemeral(true).queue();
            return;
        }

        if (confirmClose) {
            event.replyEmbeds(EmbedUtils.warningEmbed("Close this ticket?",
                    closeDeleteDelaySeconds > 0 ? "The channel is deleted after closing." : "It can be reopened later.").build())
                .addActionRow(Button.danger("close_ticket_confirm", "Close"),
                    Button.secondary("close_ticket_reason", "Close with reason"))
                .setEphemeral(true).queue();
            return;
        }
        confirmedClose(event, ticketId, null);
    }

    private void confirmedClose(net.dv8tion.jda.api.interactions.callbacks.IReplyCallback event, String ticketId, String reason) {
        Ticket ticket = activeTickets.get(ticketId);
        if (ticket == null || event.getMember() == null || !canMemberClose(event.getMember(), ticket)) {
            event.replyEmbeds(EmbedUtils.errorEmbed("Not Closed", "This ticket is already closed, or you may not close it.").build())
                .setEphemeral(true).queue();
            return;
        }
        event.replyEmbeds(EmbedUtils.infoEmbed("Closing Ticket", "This ticket will be closed shortly.").build())
            .setEphemeral(true).queue();
        closeTicket(ticketId, event.getMember(), reason);
    }

    private void handleClaimTicket(ButtonInteractionEvent event) {
        resolveTicketChannel(event.getChannel().getId(),
            ticketId -> applyClaimTicket(event, ticketId),
            () -> { });
    }

    private void applyClaimTicket(ButtonInteractionEvent event, String ticketId) {
        Member member = event.getMember();

        Ticket ticket = activeTickets.get(ticketId);
        if (ticket == null) return;

        // Check if member has support role
        String roleSpec = ticket.type != null ? ticket.type.supportRole : supportRoleName;
        boolean isSupport = memberHasRole(member, roleSpec);

        if (!isSupport) {
            event.replyEmbeds(EmbedUtils.errorEmbed("Permission Denied",
                    "Only support staff can claim tickets.").build())
                .setEphemeral(true).queue();
            return;
        }

        if (ticket.claimedBy != null) {
            event.replyEmbeds(EmbedUtils.warningEmbed("Already Claimed",
                    "This ticket is already claimed by " + ticket.claimedBy + ".").build())
                .setEphemeral(true).queue();
            return;
        }

        ticket.claimedBy = member.getEffectiveName();
        ticket.claimedById = member.getId();

        event.replyEmbeds(EmbedUtils.successEmbed("Ticket Claimed",
                "You have claimed this ticket.").build()).queue();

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

    private void closeTicket(String ticketId, String closedBy, Member closer, String reason) {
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
            ticket.deleteAt = closeDeleteDelaySeconds > 0 ? System.currentTimeMillis() + closeDeleteDelaySeconds * 1000L : 0;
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
        EmbedBuilder closeEmbed = new EmbedBuilder()
            .setColor(EmbedUtils.BRAND_SECONDARY)
            .setTitle("Ticket Closed")
            .setDescription("This ticket has been closed by **" + closedBy + "**."
                + (reason != null && !reason.isEmpty() ? "\n**Reason:** " + reason : "")
                + (ticket.deleteAt > 0 ? "\nThis channel is deleted <t:" + (System.currentTimeMillis() / 1000 + closeDeleteDelaySeconds) + ":R>." : ""))
            .addField("Ticket ID", ticket.id, true)
            .addField("Priority", ticket.priority != null ? ticket.priority.label : "MEDIUM", true)
            .addField("Duration", formatDuration(System.currentTimeMillis() - ticket.createdAt), true)
            .addField("Claimed By", ticket.claimedBy != null ? ticket.claimedBy : "Nobody", true)
            .setFooter("XDiscordUltimate Tickets", null)
            .setTimestamp(Instant.now());
        plugin.getEmbedUtils().applyStyle("ticket-closed", closeEmbed);
        channel.sendMessageEmbeds(closeEmbed.build())
            .setActionRow(Button.success("reopen_ticket", "Reopen"))
            .queue(null, error -> warning("Could not post in ticket #" + ticket.id + ": " + error.getMessage()));

        if (ticket.deleteAt > 0) {
            deleteLater(ticket, channel, closeDeleteDelaySeconds);
        } else {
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
            event.replyEmbeds(EmbedUtils.errorEmbed("Nothing to Reopen", "There is no closed ticket in this channel.").build())
                .setEphemeral(true).queue();
            return;
        }
        if (event.getMember() == null || !canMemberClose(event.getMember(), ticket)) {
            event.replyEmbeds(EmbedUtils.errorEmbed("Permission Denied",
                "Only the ticket creator or support staff may reopen this ticket.").build()).setEphemeral(true).queue();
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
        if (channel != null) setCreatorAccess(ticket, channel, true);
        event.replyEmbeds(EmbedUtils.successEmbed("Ticket Reopened",
            event.getMember().getAsMention() + " reopened this ticket.").build()).queue();
        logTicketAction(ticket.id, "reopened", event.getMember().getEffectiveName());
    }

    private void unclaim(net.dv8tion.jda.api.interactions.callbacks.IReplyCallback event) {
        resolveTicketChannel(((net.dv8tion.jda.api.interactions.Interaction) event).getMessageChannel().getId(), ticketId -> {
            Ticket ticket = activeTickets.get(ticketId);
            Member member = event.getMember();
            if (ticket == null || member == null) return;
            if (ticket.claimedBy == null) {
                event.replyEmbeds(EmbedUtils.warningEmbed("Not Claimed", "Nobody has claimed this ticket.").build())
                    .setEphemeral(true).queue();
                return;
            }
            if (!member.getId().equals(ticket.claimedById) && !member.hasPermission(Permission.MANAGE_CHANNEL)) {
                event.replyEmbeds(EmbedUtils.errorEmbed("Permission Denied",
                    "Only " + ticket.claimedBy + " can hand this ticket back.").build()).setEphemeral(true).queue();
                return;
            }
            ticket.claimedBy = null;
            ticket.claimedById = null;
            setActionButtons(ticket);
            updateChannelTopic(ticket);
            refreshWelcomeMessage(ticket);
            saveActiveTickets();
            event.replyEmbeds(EmbedUtils.infoEmbed("Ticket Released",
                "This ticket can be claimed by someone else now.").build()).queue();
            logTicketAction(ticketId, "released", member.getEffectiveName());
        }, () -> event.replyEmbeds(EmbedUtils.errorEmbed("Not a Ticket Channel",
            "This only works inside an open ticket.").build()).setEphemeral(true).queue());
    }

    /** Close and claim (or release) buttons, followed by the ones staff added. */
    private void setActionButtons(Ticket ticket) {
        ticket.welcomeButtons.removeIf(button -> button.getId() != null
            && (button.getId().equals("close_ticket") || button.getId().endsWith("claim_ticket")));
        ticket.welcomeButtons.add(0, buildActionButton("DANGER", "close_ticket", closeButtonLabel, closeButtonEmoji));
        ticket.welcomeButtons.add(1, ticket.claimedBy == null
            ? buildActionButton("SECONDARY", "claim_ticket", claimButtonLabel, claimButtonEmoji)
            : buildActionButton("SECONDARY", "unclaim_ticket", "Release Ticket", claimButtonEmoji));
    }

    private void showStaffStats(SlashCommandInteractionEvent event, Member member) {
        if (!member.hasPermission(Permission.MANAGE_CHANNEL) && !memberHasRole(member, supportRoleName)) {
            event.replyEmbeds(EmbedUtils.errorEmbed("Permission Denied", "Only support staff can see this.").build())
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

        EmbedBuilder embed = EmbedUtils.infoEmbed("Ticket Feedback",
            "Ticket #" + ticket.id + " was closed."
                + (reason != null && !reason.isEmpty() ? "\n**Reason:** " + reason : "")
                + "\n\nHow was the support you received? Rate it from 1 (poor) to 5 (great).");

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

        event.replyEmbeds(EmbedUtils.successEmbed("Thanks!",
                "You rated ticket #" + ticketId + " " + stars + "/5.").build())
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

        EmbedBuilder embed = EmbedUtils.warningEmbed("Auto-close Warning",
            "This ticket will be automatically closed in approximately **" + warningMinutes
                + " minute(s)** due to inactivity.")
            .addField("Ticket", "#" + ticket.id, true)
            .addField("Inactive Limit", inactiveHours + " hours", true)
            .setFooter("Reply in this channel to reset the inactivity timer", null);

        channel.sendMessageEmbeds(embed.build()).queue();
        info("Sent auto-close warning for ticket #" + ticket.id);
    }
    
    String supportRoleLabel() {
        Guild guild = isDiscordReady() ? plugin.getDiscordManager().getMainGuild() : null;
        Role role = guild != null ? resolveRole(guild, supportRoleName) : null;
        return role != null ? role.getName() : supportRoleName;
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
        if (template == null) return "";
        String result = template;
        for (Map.Entry<String, String> entry : placeholders.entrySet()) {
            result = result.replace(entry.getKey(), entry.getValue() == null ? "" : entry.getValue());
        }
        return result;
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
            userTicketCount.merge(ticket.userId, 1, Integer::sum);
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

            String userId = entry.getString("user-id", "");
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
     * Build the welcome embed for a ticket. Used for initial send and in-place edits.
     */
    private EmbedBuilder buildWelcomeEmbed(Ticket ticket) {
        TicketPriority priority = ticket.priority != null ? ticket.priority : TicketPriority.MEDIUM;
        TicketType type = ticket.type != null ? ticket.type : defaultTicketType();

        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("%id%", ticket.id);
        placeholders.put("%user%", "<@" + ticket.userId + ">");
        placeholders.put("%minecraft%", ticket.minecraftName);
        placeholders.put("%subject%", ticket.subject);
        placeholders.put("%priority%", priority.label);
        placeholders.put("%priority_emoji%", priority.emoji);
        placeholders.put("%type%", type.label);
        placeholders.put("%claimed_by%", ticket.claimedBy != null ? ticket.claimedBy : "Nobody");
        placeholders.put("%created%", "<t:" + (ticket.createdAt / 1000) + ":R>");
        placeholders.put("%description%", ticket.description != null && !ticket.description.isEmpty()
            ? "**Description:**\n" + ticket.description : "");

        String titleTemplate = type.welcomeTitle != null && !type.welcomeTitle.isEmpty()
            ? type.welcomeTitle : welcomeTitle;
        String descriptionTemplate = type.welcomeDescription != null && !type.welcomeDescription.isEmpty()
            ? type.welcomeDescription : welcomeDescription;

        Color color = priority.color;
        if (type.color != null && !type.color.isEmpty()) {
            color = parseColor(type.color, color);
        } else {
            color = parseColor(welcomeColorHex, color);
        }

        EmbedBuilder embed = new EmbedBuilder()
            .setColor(color)
            .setTitle(applyPlaceholders(titleTemplate, placeholders))
            .setDescription(applyPlaceholders(descriptionTemplate, placeholders))
            .setTimestamp(Instant.now());

        String footer = applyPlaceholders(welcomeFooter, placeholders);
        if (!footer.isEmpty()) {
            embed.setFooter(footer, null);
        }

        String thumbnail = applyPlaceholders(welcomeThumbnail, placeholders);
        if (!thumbnail.isEmpty()) {
            try {
                embed.setThumbnail(thumbnail);
            } catch (IllegalArgumentException ignored) {
            }
        }

        if (welcomeShowInfoField) {
            StringBuilder info = new StringBuilder();
            info.append("Created: ").append(placeholders.get("%created%")).append("\n");
            info.append("Status: ").append(ticket.claimedBy != null
                ? "Claimed by " + ticket.claimedBy : "Open").append("\n");
            info.append("Priority: ").append(priority.emoji).append(" ").append(priority.label);
            if (!ticket.participants.isEmpty()) {
                List<String> mentions = new ArrayList<>();
                for (String id : ticket.participants.keySet()) {
                    mentions.add("<@" + id + ">");
                }
                info.append("\nParticipants: ").append(String.join(", ", mentions));
            }
            embed.addField("Ticket Information", info.toString(), false);
        }

        if (!ticket.answers.isEmpty() && ticket.type != null) {
            StringBuilder form = new StringBuilder();
            List<String> questions = ticket.type.questions;
            for (int i = 0; i < ticket.answers.size(); i++) {
                String question = i < questions.size() ? questions.get(i) : "Question " + (i + 1);
                if (form.length() > 0) form.append("\n\n");
                form.append("**").append(question).append("**\n").append(ticket.answers.get(i));
            }
            String value = form.toString();
            if (value.length() > 1024) value = value.substring(0, 1021) + "...";
            embed.addField("Form Answers", value, false);
        }
        plugin.getEmbedUtils().applyStyle("ticket-welcome", embed);
        return embed;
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
            channel.editMessageEmbedsById(ticket.welcomeMessageId, buildWelcomeEmbed(ticket).build())
                .setActionRow(new ArrayList<>(ticket.welcomeButtons))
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
                    event.replyEmbeds(EmbedUtils.errorEmbed("Ticket Not Found",
                            "This ticket is no longer active.").build())
                        .setEphemeral(true).queue();
                    return;
                }
                onResolved.accept(ticket);
            },
            () -> replyNotATicketChannel(event));
    }

    private void replyNotATicketChannel(SlashCommandInteractionEvent event) {
        if (panels.isPanelChannel(event.getChannel().getId())) {
            event.replyEmbeds(EmbedUtils.infoEmbed("Ticket Panel",
                    "This is the ticket panel channel. Open a ticket with the panel button first, then use this command inside the ticket channel.").build())
                .setEphemeral(true).queue();
            return;
        }
        event.replyEmbeds(EmbedUtils.errorEmbed("Not a Ticket Channel",
                "This command can only be used inside an active ticket channel.").build())
            .setEphemeral(true).queue();
    }

    /**
     * Permission gate for ticket edits. Returns true if the member may edit the ticket.
     * Sends an ephemeral error embed and returns false otherwise.
     */
    boolean checkEditPermission(SlashCommandInteractionEvent event, Member member, Ticket ticket) {
        if (member == null) {
            event.replyEmbeds(EmbedUtils.errorEmbed("Permission Denied",
                    "This command can only be used in a guild.").build())
                .setEphemeral(true).queue();
            return false;
        }
        boolean isCreator = member.getId().equals(ticket.userId);
        String roleSpec = ticket.type != null ? ticket.type.supportRole : supportRoleName;
        boolean isSupport = member.hasPermission(Permission.MANAGE_CHANNEL)
            || memberHasRole(member, roleSpec);
        if (!isCreator && !isSupport) {
            event.replyEmbeds(EmbedUtils.errorEmbed("Permission Denied",
                    "Only the ticket creator or support staff may edit this ticket.").build())
                .setEphemeral(true).queue();
            return false;
        }
        return true;
    }

}