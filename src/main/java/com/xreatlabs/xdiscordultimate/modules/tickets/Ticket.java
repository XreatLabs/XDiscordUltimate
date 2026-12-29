package com.xreatlabs.xdiscordultimate.modules.tickets;

import net.dv8tion.jda.api.interactions.components.buttons.Button;

import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Ticket data class
 */
class Ticket {
    final String id;
    final String userId;
    final String minecraftName;
    String subject;
    String description;
    final String channelId;
    String welcomeMessageId;
    final List<Button> welcomeButtons;
    long createdAt;
    long lastActivity;
    String claimedBy;
    String claimedById;
    String closeReason;
    final Map<String, String> participants;
    TicketPriority priority;
    TicketType type;
    boolean autoCloseWarningSent;
    final List<String> answers;
    final List<TicketMessage> messages;
    int dbId; // Database ticket ID
    long firstResponseAt; // 0 until someone other than the creator writes
    int unread; // Replies the player has not seen in Minecraft
    long deleteAt; // When the closed channel is deleted, 0 = never

    Ticket(String id, String userId, String minecraftName, String subject, String channelId) {
        this.id = id;
        this.userId = userId;
        this.minecraftName = minecraftName;
        this.subject = subject;
        this.description = "";
        this.channelId = channelId;
        this.welcomeMessageId = null;
        this.welcomeButtons = new ArrayList<>();
        this.createdAt = System.currentTimeMillis();
        this.lastActivity = createdAt;
        this.closeReason = null;
        this.participants = new LinkedHashMap<>();
        this.priority = TicketPriority.MEDIUM;
        this.type = null;
        this.autoCloseWarningSent = false;
        this.answers = new ArrayList<>();
        this.messages = new ArrayList<>();
        this.dbId = -1;
    }

    void addMessage(String author, String content) {
        synchronized (messages) {
            messages.add(new TicketMessage(author, content, System.currentTimeMillis()));
        }
    }

    List<TicketMessage> messages() {
        synchronized (messages) {
            return new ArrayList<>(messages);
        }
    }

    String textTranscript(List<TicketMessage> messages) {
        StringBuilder transcript = new StringBuilder();
        transcript.append("Ticket #").append(id).append(" - ").append(subject).append("\n");
        transcript.append("User: ").append(minecraftName).append("\n");
        transcript.append("Priority: ").append(priority != null ? priority.label : "MEDIUM").append("\n");
        transcript.append("Created: ").append(new Date(createdAt)).append("\n");
        transcript.append("Claimed by: ").append(claimedBy != null ? claimedBy : "None").append("\n");
        if (!participants.isEmpty()) {
            transcript.append("Participants: ").append(String.join(", ", participants.values())).append("\n");
        }
        if (closeReason != null && !closeReason.isEmpty()) {
            transcript.append("Close reason: ").append(closeReason).append("\n");
        }
        transcript.append("\n--- Messages ---\n\n");

        for (TicketMessage msg : messages) {
            transcript.append("[").append(new Date(msg.timestamp)).append("] ");
            transcript.append(msg.author).append(": ").append(msg.content).append("\n");
        }

        return transcript.toString();
    }

    String htmlTranscript(List<TicketMessage> messages) {
        StringBuilder html = new StringBuilder();
        html.append("<!DOCTYPE html>\n<html>\n<head>\n<meta charset=\"utf-8\">\n");
        html.append("<title>Ticket #").append(escapeHtml(id)).append("</title>\n");
        html.append("<style>")
            .append("body{font-family:Arial,Helvetica,sans-serif;background:#313338;color:#dbdee1;margin:24px;}")
            .append("h1{font-size:20px;}h2{font-size:16px;}")
            .append(".meta{padding:12px;margin:16px 0;background:#2b2d31;border-radius:8px;line-height:1.6;}")
            .append(".msg{padding:8px 12px;margin:6px 0;background:#2b2d31;border-radius:6px;}")
            .append(".author{color:#5865f2;font-weight:bold;}")
            .append(".time{color:#949ba4;font-size:12px;margin-left:8px;}")
            .append("pre{white-space:pre-wrap;margin:4px 0 0;font-family:inherit;}")
            .append("</style>\n</head>\n<body>\n");

        html.append("<h1>Ticket #").append(escapeHtml(id)).append(" - ")
            .append(escapeHtml(subject)).append("</h1>\n");
        html.append("<div class=\"meta\">");
        html.append("<div><b>User:</b> ").append(escapeHtml(minecraftName)).append("</div>");
        html.append("<div><b>Priority:</b> ")
            .append(escapeHtml(priority != null ? priority.label : "MEDIUM")).append("</div>");
        html.append("<div><b>Created:</b> ").append(new Date(createdAt)).append("</div>");
        html.append("<div><b>Claimed by:</b> ")
            .append(escapeHtml(claimedBy != null ? claimedBy : "None")).append("</div>");
        if (!participants.isEmpty()) {
            html.append("<div><b>Participants:</b> ")
                .append(escapeHtml(String.join(", ", participants.values()))).append("</div>");
        }
        if (closeReason != null && !closeReason.isEmpty()) {
            html.append("<div><b>Close reason:</b> ").append(escapeHtml(closeReason)).append("</div>");
        }
        html.append("</div>\n<h2>Messages</h2>\n");

        for (TicketMessage msg : messages) {
            html.append("<div class=\"msg\"><span class=\"author\">").append(escapeHtml(msg.author))
                .append("</span><span class=\"time\">").append(new Date(msg.timestamp)).append("</span>")
                .append("<pre>").append(escapeHtml(msg.content)).append("</pre></div>\n");
        }

        html.append("</body>\n</html>\n");
        return html.toString();
    }

    private static String escapeHtml(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;").replace("<", "&lt;")
            .replace(">", "&gt;").replace("\"", "&quot;");
    }
}
