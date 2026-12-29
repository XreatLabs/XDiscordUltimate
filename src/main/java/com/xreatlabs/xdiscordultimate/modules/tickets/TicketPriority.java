package com.xreatlabs.xdiscordultimate.modules.tickets;

import java.awt.Color;

public enum TicketPriority {
    LOW("LOW", "🟢", new Color(0x4CAF50)),
    MEDIUM("MEDIUM", "🟡", new Color(0xFFC107)),
    HIGH("HIGH", "🟠", new Color(0xFF9800)),
    URGENT("URGENT", "🔴", new Color(0xE53935));

    // Configurable display values
    public String label;
    public String emoji;
    public Color color;

    TicketPriority(String label, String emoji, Color color) {
        this.label = label;
        this.emoji = emoji;
        this.color = color;
    }

    public static TicketPriority fromString(String value) {
        if (value == null) return MEDIUM;
        switch (value.toUpperCase().trim()) {
            case "LOW": return LOW;
            case "HIGH": return HIGH;
            case "URGENT":
            case "CRITICAL": return URGENT;
            case "MEDIUM":
            default: return MEDIUM;
        }
    }
}
