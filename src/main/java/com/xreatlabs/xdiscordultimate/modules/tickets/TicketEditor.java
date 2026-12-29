package com.xreatlabs.xdiscordultimate.modules.tickets;

import com.xreatlabs.xdiscordultimate.XDiscordUltimate;
import com.xreatlabs.xdiscordultimate.utils.EmbedUtils;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent;
import net.dv8tion.jda.api.interactions.components.buttons.Button;

/** The /ticket edit commands. */
class TicketEditor {

    /** Functions of the bot that check for themselves who may use them. */
    private static final java.util.Set<String> TICKET_BUTTONS = java.util.Set.of("close_ticket", "claim_ticket", "unclaim_ticket");

    private final XDiscordUltimate plugin;
    private final TicketModule module;

    TicketEditor(XDiscordUltimate plugin, TicketModule module) {
        this.plugin = plugin;
        this.module = module;
    }

    void handle(SlashCommandInteractionEvent event, Member member, String editType) {
        module.resolveTicketFromEvent(event, ticket -> applyTicketEdit(event, member, editType, ticket));
    }


    private void applyTicketEdit(SlashCommandInteractionEvent event, Member member, String editType, Ticket ticket) {
        if (!module.checkEditPermission(event, member, ticket)) return;

        switch (editType == null ? "" : editType.toLowerCase()) {
            case "title":
                handleEditTitle(event, member, ticket);
                break;
            case "description":
                handleEditDescription(event, member, ticket);
                break;
            case "priority":
                handleEditPriority(event, member, ticket);
                break;
            case "addbutton":
                if (staffOnly(event, member, ticket)) handleEditAddButton(event, member, ticket);
                break;
            case "removebutton":
                if (staffOnly(event, member, ticket)) handleEditRemoveButton(event, member, ticket);
                break;
            default:
                event.replyEmbeds(EmbedUtils.errorEmbed("Unknown Edit",
                        "Unknown ticket edit operation.").build())
                    .setEphemeral(true).queue();
        }
    }


    private void handleEditTitle(SlashCommandInteractionEvent event, Member member, Ticket ticket) {
        String newTitle = event.getOption("title").getAsString().trim();
        if (newTitle.isEmpty() || newTitle.length() > 100) {
            event.replyEmbeds(EmbedUtils.errorEmbed("Invalid Title",
                    "Title must be between 1 and 100 characters.").build())
                .setEphemeral(true).queue();
            return;
        }
        String oldTitle = ticket.subject;
        ticket.subject = newTitle;
        persistSubjectChange(ticket, newTitle);
        module.refreshWelcomeMessage(ticket);
        module.updateChannelTopic(ticket);
        event.replyEmbeds(module.texts.success("title-changed", "%old%", oldTitle, "%subject%", newTitle).build())
            .queue();
        module.log("Ticket #" + ticket.id + " title changed from '" + oldTitle + "' to '" + newTitle
            + "' by " + member.getEffectiveName());
        module.logTicketAction(ticket.id, "title-edited", member.getEffectiveName());
        module.saveActiveTickets();
    }


    private void handleEditDescription(SlashCommandInteractionEvent event, Member member, Ticket ticket) {
        String newDescription = event.getOption("description").getAsString().trim();
        if (newDescription.isEmpty() || newDescription.length() > 1000) {
            event.replyEmbeds(EmbedUtils.errorEmbed("Invalid Description",
                    "Description must be between 1 and 1000 characters.").build())
                .setEphemeral(true).queue();
            return;
        }
        ticket.description = newDescription;
        module.refreshWelcomeMessage(ticket);
        module.changed();
        event.replyEmbeds(module.texts.success("description-changed").build()).queue();
        module.log("Ticket #" + ticket.id + " description updated by " + member.getEffectiveName());
        module.logTicketAction(ticket.id, "description-edited", member.getEffectiveName());
    }


    private void handleEditPriority(SlashCommandInteractionEvent event, Member member, Ticket ticket) {
        String levelStr = event.getOption("level").getAsString();
        TicketPriority newPriority = TicketPriority.fromString(levelStr);
        TicketPriority oldPriority = ticket.priority != null ? ticket.priority : TicketPriority.MEDIUM;
        ticket.priority = newPriority;
        module.refreshWelcomeMessage(ticket);
        module.updateChannelTopic(ticket);

        event.replyEmbeds(module.texts.embed("priority-changed", newPriority.color, module.placeholders(ticket)).build()).queue();
        module.log("Ticket #" + ticket.id + " priority changed from " + oldPriority.label
            + " to " + newPriority.label + " by " + member.getEffectiveName());
        module.logTicketAction(ticket.id, "priority-edited", member.getEffectiveName());
        module.saveActiveTickets();
    }


    /** Buttons speak for the server, so the player who created the ticket may not change them. */
    private boolean staffOnly(SlashCommandInteractionEvent event, Member member, Ticket ticket) {
        if (module.isSupport(member, ticket)) return true;
        event.replyEmbeds(module.texts.error("staff-only").build()).setEphemeral(true).queue();
        return false;
    }

    private void handleEditAddButton(SlashCommandInteractionEvent event, Member member, Ticket ticket) {
        String label = event.getOption("label").getAsString().trim();
        String styleStr = event.getOption("style").getAsString().trim().toUpperCase();
        String target = event.getOption("target") != null ? event.getOption("target").getAsString() : null;

        if (label.isEmpty() || label.length() > 80) {
            event.replyEmbeds(EmbedUtils.errorEmbed("Invalid Label",
                    "Button label must be between 1 and 80 characters.").build())
                .setEphemeral(true).queue();
            return;
        }
        // Reject duplicate labels
        if (ticket.welcomeButtons.stream().anyMatch(b -> label.equals(b.getLabel()))) {
            event.replyEmbeds(EmbedUtils.errorEmbed("Duplicate Button",
                    "A button with that label already exists.").build())
                .setEphemeral(true).queue();
            return;
        }

        final Button button;
        try {
            switch (styleStr) {
                case "LINK":
                    if (target == null || target.isEmpty()) {
                        event.replyEmbeds(EmbedUtils.errorEmbed("Missing URL",
                                "LINK style requires a URL target.").build())
                            .setEphemeral(true).queue();
                        return;
                    }
                    if (!target.startsWith("http://") && !target.startsWith("https://")) {
                        event.replyEmbeds(EmbedUtils.errorEmbed("Invalid URL",
                                "Link buttons require an http(s) URL.").build())
                            .setEphemeral(true).queue();
                        return;
                    }
                    button = Button.link(target, label);
                    break;
                case "PRIMARY":
                    button = Button.primary(sanitizeCustomId(target, label), label);
                    break;
                case "SECONDARY":
                    button = Button.secondary(sanitizeCustomId(target, label), label);
                    break;
                case "SUCCESS":
                    button = Button.success(sanitizeCustomId(target, label), label);
                    break;
                case "DANGER":
                    button = Button.danger(sanitizeCustomId(target, label), label);
                    break;
                default:
                    event.replyEmbeds(EmbedUtils.errorEmbed("Invalid Style",
                            "Style must be PRIMARY, SECONDARY, SUCCESS, DANGER, or LINK.").build())
                        .setEphemeral(true).queue();
                    return;
            }
        } catch (IllegalArgumentException e) {
            event.replyEmbeds(EmbedUtils.errorEmbed("Invalid Button",
                    "Could not create button: " + e.getMessage()).build())
                .setEphemeral(true).queue();
            return;
        }

        if (button.getId() != null && ticket.welcomeButtons.stream().anyMatch(b -> button.getId().equals(b.getId()))) {
            event.replyEmbeds(EmbedUtils.errorEmbed("Duplicate Button",
                    "A button with that function already exists.").build())
                .setEphemeral(true).queue();
            return;
        }

        // Discord allows 25 buttons, of which 5 are kept for the links in config.yml
        if (ticket.welcomeButtons.size() >= 20) {
            event.replyEmbeds(EmbedUtils.errorEmbed("Button Limit Reached",
                    "A ticket can have at most 20 buttons. Remove one first.").build())
                .setEphemeral(true).queue();
            return;
        }

        ticket.welcomeButtons.add(button);
        module.refreshWelcomeMessage(ticket);
        event.replyEmbeds(EmbedUtils.successEmbed("Button Added",
                "Button **" + label + "** (" + styleStr + ") added to the ticket.").build()).queue();
        module.log("Ticket #" + ticket.id + " button added '" + label + "' (" + styleStr + ") by "
            + member.getEffectiveName());
        module.logTicketAction(ticket.id, "button-added", member.getEffectiveName());
    }


    private void handleEditRemoveButton(SlashCommandInteractionEvent event, Member member, Ticket ticket) {
        String label = event.getOption("label").getAsString().trim();
        boolean removed = ticket.welcomeButtons.removeIf(b -> label.equals(b.getLabel()));
        if (!removed) {
            event.replyEmbeds(EmbedUtils.errorEmbed("Button Not Found",
                    "No button with label **" + label + "** exists on this ticket.").build())
                .setEphemeral(true).queue();
            return;
        }
        module.refreshWelcomeMessage(ticket);
        event.replyEmbeds(EmbedUtils.successEmbed("Button Removed",
                "Button **" + label + "** removed from the ticket.").build()).queue();
        module.log("Ticket #" + ticket.id + " button removed '" + label + "' by " + member.getEffectiveName());
        module.logTicketAction(ticket.id, "button-removed", member.getEffectiveName());
    }


    /** Own buttons get a prefix, so they can never trigger another function of the bot. */
    static String sanitizeCustomId(String target, String label) {
        if (target != null && TICKET_BUTTONS.contains(target.trim())) return target.trim();
        String id = "custom:" + (target != null && !target.isEmpty() ? target : System.currentTimeMillis() + "_" + label)
            .replaceAll("[^a-zA-Z0-9_-]", "_");
        return id.length() > 100 ? id.substring(0, 100) : id;
    }


    /**
     * Persist subject changes to the database when supported.
     */
    private void persistSubjectChange(Ticket ticket, String newSubject) {
        if (ticket.dbId <= 0) return;
        plugin.getDatabaseManager().executeAsync(() -> {
            String sql = "UPDATE tickets SET subject = ? WHERE id = ?";
            try (java.sql.Connection conn = plugin.getDatabaseManager().getConnection();
                 java.sql.PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(1, newSubject);
                stmt.setInt(2, ticket.dbId);
                stmt.executeUpdate();
            }
            return null;
        });
    }
}
