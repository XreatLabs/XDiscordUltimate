package com.xreatlabs.xdiscordultimate.modules.tickets;

import com.xreatlabs.xdiscordultimate.utils.EmbedTemplate;
import java.util.List;

/**
 * A configurable ticket type shown as a button on the panel.
 */
public class TicketType {
    final String id;
    String label;
    String emoji;
    String style;
    String category;
    String subject;
    String guiMaterial = "PAPER";
    String optionDescription = "";
    String transcriptChannel = "";
    EmbedTemplate welcome;

    // Who sees it, who is told about it and who can open it. Names or IDs
    List<String> supportRoles = List.of();
    List<String> pingRoles = List.of();
    List<String> requiredRoles = List.of();
    List<String> blockedRoles = List.of();
    String pingMessage = "";

    // Names of the channel, empty = do not rename
    String channelNameFormat = "";
    String channelTopicFormat = "";
    String claimedNameFormat = "";
    String closedNameFormat = "";
    String closedCategory = "";

    TicketPriority priority = TicketPriority.MEDIUM;
    int autoCloseHours = -1;
    int maxOpen; // 0 = only the limit for all types
    int cooldownSeconds;
    int deleteDelaySeconds;
    List<TicketQuestion> questions = List.of();

    TicketType(String id, String label) {
        this.id = id;
        this.label = label;
    }
}
