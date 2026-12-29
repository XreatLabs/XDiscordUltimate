package com.xreatlabs.xdiscordultimate.modules.tickets;

import com.xreatlabs.xdiscordultimate.XDiscordUltimate;
import com.xreatlabs.xdiscordultimate.utils.ColorUtils;
import com.xreatlabs.xdiscordultimate.utils.SchedulerCompat;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.utils.MarkdownSanitizer;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/** Lets players read and answer their tickets without leaving Minecraft. */
class TicketReplies implements Listener {

    private final XDiscordUltimate plugin;
    private final TicketModule module;

    TicketReplies(XDiscordUltimate plugin, TicketModule module) {
        this.plugin = plugin;
        this.module = module;
    }

    List<Ticket> ticketsOf(Player player) {
        String discordId = plugin.getAdminUtils().getDiscordId(player);
        if (discordId == null) return Collections.emptyList();
        return module.activeTickets.values().stream()
            .filter(ticket -> discordId.equals(ticket.userId))
            .sorted(java.util.Comparator.comparingInt(ticket -> ticket.dbId))
            .collect(Collectors.toList());
    }

    /** The ticket with this number, or the only ticket when the number is null. */
    private Ticket find(Player player, String id) {
        List<Ticket> tickets = ticketsOf(player);
        if (id != null) return tickets.stream().filter(ticket -> ticket.id.equals(id)).findFirst().orElse(null);
        return tickets.size() == 1 ? tickets.get(0) : null;
    }

    void list(Player player) {
        List<Ticket> tickets = ticketsOf(player);
        if (tickets.isEmpty()) {
            plugin.getMessageManager().sendMessage(player, "tickets.none-open");
            return;
        }
        for (Ticket ticket : tickets) {
            ticket.unread = 0;
            send(player, "&b#" + ticket.id + " ", ticket.subject, ticket.id);
        }
        module.changed();
    }

    void reply(Player player, String id, String text) {
        Ticket ticket = find(player, id);
        if (ticket == null) {
            plugin.getMessageManager().sendMessage(player, ticketsOf(player).isEmpty() ? "tickets.none-open"
                : id == null ? "tickets.which-ticket" : "tickets.not-found");
            return;
        }
        TextChannel channel = plugin.getDiscordManager().isReady() && plugin.getDiscordManager().getMainGuild() != null
            ? plugin.getDiscordManager().getMainGuild().getTextChannelById(ticket.channelId) : null;
        if (channel == null) {
            plugin.getMessageManager().sendError(player, "errors.module-not-available");
            return;
        }
        String message = text.length() > 1500 ? text.substring(0, 1500) : text;
        ticket.unread = 0;
        channel.sendMessage("**" + MarkdownSanitizer.escape(player.getName()) + "** (in Minecraft): " + MarkdownSanitizer.escape(message))
            .setAllowedMentions(Collections.emptySet())
            .queue(sent -> {
                module.activity(ticket);
                ticket.addMessage(player.getName(), message);
                SchedulerCompat.runTask(plugin, () -> send(player, "&8[&bTicket #" + ticket.id + "&8] &7You: &f", message, ticket.id));
            }, error -> SchedulerCompat.runTask(plugin, () ->
                plugin.getMessageManager().sendMessage(player, "tickets.reply-failed")));
    }

    /** Show a Discord message to the player who owns the ticket. */
    void fromDiscord(Ticket ticket, Message message, String author) {
        String text = message.getContentDisplay().replace('\n', ' ').trim();
        if (!message.getAttachments().isEmpty()) {
            text = (text + " [" + message.getAttachments().size() + " file(s), see Discord]").trim();
        }
        if (text.isEmpty()) return;
        String shown = text.length() > 500 ? text.substring(0, 497) + "..." : text;
        SchedulerCompat.runTask(plugin, () -> {
            UUID uuid = plugin.getAdminUtils().getMinecraftUUID(ticket.userId);
            Player player = uuid == null ? null : Bukkit.getPlayer(uuid);
            if (player == null) {
                ticket.unread++;
                module.changed();
                return;
            }
            send(player, "&8[&bTicket #" + ticket.id + "&8] &e" + ColorUtils.stripCodes(author) + "&7: &f", shown, ticket.id);
        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        SchedulerCompat.runTaskLater(plugin, () -> {
            if (!player.isOnline() || !module.isEnabled()) return;
            for (Ticket ticket : ticketsOf(player)) {
                if (ticket.unread == 0) continue;
                String count = ticket.unread == 1 ? "1 new reply" : ticket.unread + " new replies";
                ticket.unread = 0;
                module.changed();
                TextComponent line = new TextComponent(TextComponent.fromLegacyText(
                    ColorUtils.parse("&8[&bTicket #" + ticket.id + "&8] &e" + count + " &7while you were away. &b&nOpen in Discord")));
                line.setClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, module.channelUrl(ticket)));
                player.spigot().sendMessage(line);
            }
        }, 60L);
    }

    /** The text comes from people, so color codes in it are shown as typed. */
    private void send(Player player, String prefix, String text, String ticketId) {
        TextComponent line = new TextComponent(TextComponent.fromLegacyText(ColorUtils.parse(prefix)));
        TextComponent content = new TextComponent(text.replace('§', '&'));
        content.setColor(net.md_5.bungee.api.ChatColor.WHITE);
        line.addExtra(content);
        line.setClickEvent(new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, "/support reply " + ticketId + " "));
        line.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
            new Text(new BaseComponent[]{new TextComponent("Click to reply")})));
        player.spigot().sendMessage(line);
    }
}
