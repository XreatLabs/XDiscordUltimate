package com.xreatlabs.xdiscordultimate.modules.tickets;

import java.util.ArrayList;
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
    String supportRole;
    String channelNameFormat;
    String subject;
    String welcomeTitle;
    String welcomeDescription;
    String color;
    String guiMaterial;
    String optionDescription;
    String pingRole;
    String transcriptChannel;
    int autoCloseHours;
    final List<String> questions;

    TicketType(String id, String label) {
        this.id = id;
        this.label = label;
        this.emoji = "";
        this.style = "PRIMARY";
        this.category = "";
        this.supportRole = "";
        this.channelNameFormat = "";
        this.subject = "";
        this.color = null;
        this.guiMaterial = "PAPER";
        this.optionDescription = "";
        this.pingRole = "";
        this.transcriptChannel = "";
        this.autoCloseHours = -1;
        this.questions = new ArrayList<>();
    }
}
