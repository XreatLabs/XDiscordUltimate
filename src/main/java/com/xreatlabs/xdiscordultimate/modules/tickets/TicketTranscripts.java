package com.xreatlabs.xdiscordultimate.modules.tickets;

import com.xreatlabs.xdiscordultimate.XDiscordUltimate;
import com.xreatlabs.xdiscordultimate.utils.EmbedUtils;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;

/** Collects the messages of a ticket when it closes, and saves and uploads them. */
class TicketTranscripts {

    private static final int MAX_MESSAGES = 2000;

    private final XDiscordUltimate plugin;
    private final TicketModule module;

    TicketTranscripts(XDiscordUltimate plugin, TicketModule module) {
        this.plugin = plugin;
        this.module = module;
    }

    /**
     * Read the messages from Discord, which also knows the ones from before a restart. Falls back to
     * the messages seen since the last start when the channel is gone.
     */
    CompletableFuture<List<TicketMessage>> collect(Ticket ticket, TextChannel channel) {
        if (channel == null) return CompletableFuture.completedFuture(ticket.messages());
        return channel.getIterableHistory().takeAsync(MAX_MESSAGES).handle((history, failure) -> {
            if (failure != null) {
                module.warn("Could not read the messages of ticket #" + ticket.id + " from Discord: " + failure.getMessage());
                return ticket.messages();
            }
            List<TicketMessage> messages = new ArrayList<>();
            for (Message message : history) {
                String content = content(message);
                if (!content.isEmpty()) {
                    messages.add(new TicketMessage(message.getAuthor().getName(), content,
                        message.getTimeCreated().toInstant().toEpochMilli()));
                }
            }
            Collections.reverse(messages);
            return messages;
        });
    }

    private static String content(Message message) {
        StringBuilder text = new StringBuilder(message.getContentDisplay());
        for (Message.Attachment attachment : message.getAttachments()) {
            if (text.length() > 0) text.append('\n');
            text.append("[File: ").append(attachment.getFileName()).append("] ").append(attachment.getUrl());
        }
        return text.toString().trim();
    }

    /** Save the transcript to a file and the database, and post it in the transcript channel. */
    void archive(Ticket ticket, List<TicketMessage> messages, String closedBy) {
        boolean html = "html".equalsIgnoreCase(module.transcriptFormat);
        String transcript = html ? ticket.htmlTranscript(messages) : ticket.textTranscript(messages);
        File file;
        try {
            File folder = new File(plugin.getDataFolder(), "transcripts");
            Files.createDirectories(folder.toPath());
            file = new File(folder, "ticket_" + ticket.id + "_" + System.currentTimeMillis() + (html ? ".html" : ".txt"));
            Files.write(file.toPath(), transcript.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            module.warn("Could not save the transcript of ticket #" + ticket.id + ": " + e.getMessage());
            return;
        }
        if (ticket.dbId > 0) plugin.getDatabaseManager().saveTicketMessages(ticket.dbId, lines(messages));
        upload(ticket, file, closedBy);
    }

    private static List<String> lines(List<TicketMessage> messages) {
        List<String> lines = new ArrayList<>();
        for (TicketMessage message : messages) lines.add(message.author + ": " + message.content);
        return lines;
    }

    private void upload(Ticket ticket, File file, String closedBy) {
        Guild guild = plugin.getDiscordManager().getMainGuild();
        if (guild == null) return;
        String target = ticket.type != null && ticket.type.transcriptChannel != null && !ticket.type.transcriptChannel.isEmpty()
            ? ticket.type.transcriptChannel : module.transcriptChannelName;
        TextChannel channel = module.resolveTextChannel(guild, target);
        if (channel == null) {
            module.trace("Transcript channel '" + target + "' not found - skipping the upload");
            return;
        }
        EmbedBuilder summary = new EmbedBuilder()
            .setColor(EmbedUtils.BRAND_PRIMARY)
            .setTitle("Ticket #" + ticket.id + " Transcript")
            .setDescription("Closed by: **" + closedBy + "**")
            .addField("Subject", ticket.subject, false)
            .addField("Minecraft", ticket.minecraftName, true)
            .addField("Priority", ticket.priority != null ? ticket.priority.label : "MEDIUM", true)
            .addField("Claimed By", ticket.claimedBy != null ? ticket.claimedBy : "Nobody", true)
            .setFooter("XDiscordUltimate Tickets", null)
            .setTimestamp(Instant.now());
        channel.sendMessageEmbeds(summary.build())
            .addFiles(net.dv8tion.jda.api.utils.FileUpload.fromData(file))
            .queue(
                success -> module.log("Uploaded the transcript of ticket #" + ticket.id),
                error -> module.warn("Could not upload the transcript of ticket #" + ticket.id + ": " + error.getMessage()));
    }
}
