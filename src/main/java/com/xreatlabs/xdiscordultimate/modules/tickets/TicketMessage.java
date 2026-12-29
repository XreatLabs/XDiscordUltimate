package com.xreatlabs.xdiscordultimate.modules.tickets;

class TicketMessage {
    final String author;
    final String content;
    final long timestamp;
    
    TicketMessage(String author, String content, long timestamp) {
        this.author = author;
        this.content = content;
        this.timestamp = timestamp;
    }
}
