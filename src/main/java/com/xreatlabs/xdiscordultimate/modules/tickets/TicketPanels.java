package com.xreatlabs.xdiscordultimate.modules.tickets;

import com.xreatlabs.xdiscordultimate.utils.EmbedTemplate;
import java.util.function.Consumer;
import java.util.HashSet;
import java.util.Set;
import net.dv8tion.jda.api.utils.messages.MessageEditData;
import net.dv8tion.jda.api.utils.messages.MessageCreateData;
import net.dv8tion.jda.api.utils.messages.MessageCreateBuilder;
import net.dv8tion.jda.api.requests.ErrorResponse;
import net.dv8tion.jda.api.exceptions.ErrorResponseException;
import net.dv8tion.jda.api.Permission;
import net.dv8tion.jda.api.interactions.components.ActionComponent;
import com.xreatlabs.xdiscordultimate.XDiscordUltimate;
import com.xreatlabs.xdiscordultimate.utils.EmbedUtils;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.channel.concrete.Category;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.interactions.components.ItemComponent;
import net.dv8tion.jda.api.interactions.components.LayoutComponent;
import net.dv8tion.jda.api.interactions.components.buttons.Button;
import net.dv8tion.jda.api.interactions.components.selections.SelectOption;
import net.dv8tion.jda.api.interactions.components.selections.StringSelectMenu;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Posts the messages people open tickets from, and edits them in place later. */
class TicketPanels {

    private final XDiscordUltimate plugin;
    private final TicketModule module;

    final Map<String, PanelConfig> panels = new LinkedHashMap<>();
    private final Map<String, Posted> posted = new ConcurrentHashMap<>();
    /** Panels that are being posted, so that two reloads in a row do not post them twice. */
    private final Set<String> busy = ConcurrentHashMap.newKeySet();

    /** Where a panel is. */
    private static final class Posted {
        final String channelId;
        final String messageId;
        final String channelName; // as in config.yml when it was posted

        Posted(String channelId, String messageId, String channelName) {
            this.channelId = channelId;
            this.messageId = messageId;
            this.channelName = channelName;
        }
    }

    TicketPanels(XDiscordUltimate plugin, TicketModule module) {
        this.plugin = plugin;
        this.module = module;
    }

    /** Read where the panels were posted. */
    void load(FileConfiguration data) {
        busy.clear();
        posted.clear();
        // Up to 1.5 the panel without an own name was stored separately
        read(data, "panel", "default");
        ConfigurationSection section = data.getConfigurationSection("panels");
        if (section == null) return;
        for (String id : section.getKeys(false)) read(data, "panels." + id, id);
    }

    private void read(FileConfiguration data, String path, String id) {
        String message = data.getString(path + ".message-id", "");
        if (message.isEmpty()) return;
        posted.put(id, new Posted(data.getString(path + ".channel-id", ""), message, data.getString(path + ".channel-name")));
    }

    void save(FileConfiguration data) {
        data.set("panel", null);
        data.set("panels", null);
        posted.forEach((id, panel) -> {
            data.set("panels." + id + ".channel-id", panel.channelId);
            data.set("panels." + id + ".message-id", panel.messageId);
            data.set("panels." + id + ".channel-name", panel.channelName);
        });
    }

    void postAll() {
        Guild guild = plugin.getDiscordManager().getMainGuild();
        if (guild == null) return;
        for (PanelConfig panel : panels.values()) post(guild, panel);
    }

    /** Update the message of a panel. A new one is only sent when there is none in the channel. */
    void post(Guild guild, PanelConfig panel) {
        if (!busy.add(panel.id)) return;
        try {
            TextChannel channel = resolvePanelChannel(guild, panel, true);
            if (channel == null) {
                module.warn("Could not find or create the panel channel for '" + panel.id + "'");
                busy.remove(panel.id);
                return;
            }
            MessageCreateData message = buildPanel(panel);

            Posted old = posted.get(panel.id);
            if (old != null && !old.channelId.isEmpty() && !old.channelId.equals(channel.getId())) {
                // The panel moved to another channel
                TextChannel oldChannel = guild.getTextChannelById(old.channelId);
                if (oldChannel != null) {
                    oldChannel.deleteMessageById(old.messageId).queue(
                        success -> module.trace("Removed old '" + panel.id + "' ticket panel"), failure -> {});
                }
                old = null;
            }
            if (old == null) {
                findOrSend(channel, panel, message);
            } else {
                String messageId = old.messageId;
                edit(channel, panel, message, messageId, () -> removeDuplicates(channel, panel, messageId));
            }
        } catch (Exception e) {
            failed(panel, e);
        }
    }

    private void failed(PanelConfig panel, Throwable reason) {
        busy.remove(panel.id);
        module.warn("Failed to set up the '" + panel.id + "' ticket panel: " + reason.getMessage());
    }

    private void edit(TextChannel channel, PanelConfig panel, MessageCreateData message, String messageId, Runnable then) {
        channel.editMessageById(messageId, MessageEditData.fromCreateData(message)).queue(
            success -> {
                remember(channel, panel, messageId);
                module.trace("Updated '" + panel.id + "' ticket panel in #" + channel.getName());
                then.run();
            },
            failure -> {
                // Anything else, such as an outage of Discord, does not mean that the panel is gone
                if (isGone(failure)) {
                    posted.remove(panel.id);
                    findOrSend(channel, panel, message);
                } else {
                    failed(panel, failure);
                }
            });
    }

    /** The message was deleted, or it belongs to the bot that was used before. */
    static boolean isGone(Throwable failure) {
        if (!(failure instanceof ErrorResponseException)) return false;
        ErrorResponse response = ((ErrorResponseException) failure).getErrorResponse();
        return response == ErrorResponse.UNKNOWN_MESSAGE || response == ErrorResponse.INVALID_AUTHOR_EDIT;
    }

    private void findOrSend(TextChannel channel, PanelConfig panel, MessageCreateData message) {
        findPanels(channel, panel, found -> {
            if (found.isEmpty()) {
                send(channel, panel, message);
            } else {
                String messageId = found.get(0).getId();
                edit(channel, panel, message, messageId, () -> removeDuplicates(channel, panel, messageId));
            }
        });
    }

    /** Find the messages of a panel, the newest first. */
    private void findPanels(TextChannel channel, PanelConfig panel, Consumer<List<Message>> then) {
        Consumer<List<Message>> safely = messages -> {
            try {
                List<Message> found = new ArrayList<>();
                for (Message message : messages) {
                    if (message.getAuthor().equals(message.getJDA().getSelfUser())
                        && !isOtherPanel(message.getId(), panel.id)
                        && belongsTo(panel.id, buttonIds(panel), panels.size() == 1, componentIds(message))) found.add(message);
                }
                then.accept(found);
            } catch (Exception e) {
                failed(panel, e);
            }
        };
        if (!channel.getGuild().getSelfMember().hasPermission(channel, Permission.MESSAGE_HISTORY)) {
            safely.accept(List.of());
            return;
        }
        channel.getHistory().retrievePast(100).queue(safely, failure -> failed(panel, failure));
    }

    /** Older versions could post a new panel on every start. Remove what is left of them. */
    private void removeDuplicates(TextChannel channel, PanelConfig panel, String keep) {
        findPanels(channel, panel, found -> {
            for (Message message : found) {
                if (!message.getId().equals(keep)) message.delete().queue(success -> {}, failure -> {});
            }
            busy.remove(panel.id);
        });
    }

    private void send(TextChannel channel, PanelConfig panel, MessageCreateData message) {
        channel.sendMessage(message).queue(
            sent -> {
                remember(channel, panel, sent.getId());
                busy.remove(panel.id);
                module.trace("Posted '" + panel.id + "' ticket panel in #" + channel.getName());
            },
            failure -> failed(panel, failure));
    }

    private void remember(TextChannel channel, PanelConfig panel, String messageId) {
        posted.put(panel.id, new Posted(channel.getId(), messageId, channelName(panel)));
        module.saveActiveTickets();
    }

    private boolean isOtherPanel(String messageId, String panelId) {
        return posted.entrySet().stream().anyMatch(entry -> !entry.getKey().equals(panelId)
            && panels.containsKey(entry.getKey()) && messageId.equals(entry.getValue().messageId));
    }

    /**
     * Whether a message is this panel.
     *
     * @param buttons the buttons the panel has now
     * @param onlyPanel whether it is the only panel, so that every panel message must be from it
     * @param components the ids of the buttons and menus of the message
     */
    static boolean belongsTo(String panelId, Set<String> buttons, boolean onlyPanel, Set<String> components) {
        if (components.stream().noneMatch(id -> id.startsWith("create_ticket"))) return false;
        return onlyPanel || components.contains("create_ticket_menu:" + panelId) || components.equals(buttons);
    }

    private Set<String> buttonIds(PanelConfig panel) {
        Set<String> ids = new HashSet<>();
        for (Button button : buildPanelButtons(panel)) ids.add(button.getId());
        return ids;
    }

    private static Set<String> componentIds(Message message) {
        Set<String> ids = new HashSet<>();
        for (LayoutComponent row : message.getComponents()) {
            for (ItemComponent item : row) {
                if (item instanceof ActionComponent && ((ActionComponent) item).getId() != null) ids.add(((ActionComponent) item).getId());
            }
        }
        return ids;
    }

    private MessageCreateData buildPanel(PanelConfig panel) {
        Map<String, String> values = new HashMap<>();
        values.put("%max_tickets%", String.valueOf(module.maxOpenTickets));
        values.put("%auto_close_hours%", String.valueOf(module.inactiveHours));
        values.put("%support_role%", module.supportRoleLabel());
        values.put("%category%", module.ticketCategoryLabel());
        values.put("%enabled%", String.valueOf(module.autoCloseInactive));

        EmbedTemplate filled = module.fillServerPlaceholders(panel.embed, null).map(text -> EmbedTemplate.fill(text, values));
        EmbedBuilder embed = filled.build(module.parseColor(filled.get("color"), EmbedUtils.BRAND_PRIMARY));
        plugin.getEmbedUtils().applyStyle("ticket-panel", embed, values);
        EmbedTemplate.fit(embed);

        MessageCreateBuilder message = new MessageCreateBuilder().setContent(TicketModule.limit(filled.get("content"), 2000));
        if (!embed.isEmpty()) message.setEmbeds(embed.build());
        if ("dropdown".equalsIgnoreCase(panel.mode)) {
            message.setActionRow(buildPanelMenu(panel));
        } else {
            message.setComponents(TicketModule.rows(buildPanelButtons(panel), panel.buttonsPerRow));
        }
        return message.build();
    }

    private ItemComponent buildPanelMenu(PanelConfig panel) {
        String placeholder = panel.selectPlaceholder != null && !panel.selectPlaceholder.isEmpty()
            ? panel.selectPlaceholder : "Select a ticket type";
        StringSelectMenu.Builder menu = StringSelectMenu
            .create("create_ticket_menu:" + panel.id)
            .setPlaceholder(TicketModule.limit(placeholder, 150))
            .setRequiredRange(1, 1);

        int added = 0;
        for (TicketType type : resolvePanelTypes(panel)) {
            if (added >= 25) break;
            SelectOption option = SelectOption.of(TicketModule.limit(type.label, 100), type.id);
            if (type.optionDescription != null && !type.optionDescription.isEmpty()) {
                option = option.withDescription(TicketModule.limit(type.optionDescription, 100));
            }
            option = option.withEmoji(TicketModule.emoji(type.emoji));
            menu.addOptions(option);
            added++;
        }
        if (added == 0) {
            TicketType fallback = module.defaultTicketType();
            menu.addOptions(SelectOption.of(fallback.label, fallback.id));
        }
        return menu.build();
    }

    private List<Button> buildPanelButtons(PanelConfig panel) {
        List<Button> buttons = new ArrayList<>();
        for (TicketType type : resolvePanelTypes(panel)) {
            if (buttons.size() >= 5 * panel.buttonsPerRow) break;
            Button button = module.createButton(type.style, "create_ticket:" + type.id, type.label);
            if (button == null) button = Button.primary("create_ticket:" + type.id, type.label);
            buttons.add(button.withEmoji(TicketModule.emoji(type.emoji)));
        }
        if (buttons.isEmpty()) {
            buttons.add(Button.primary("create_ticket", module.setting("panel.button-label", "Create Ticket")));
        }
        return buttons;
    }

    private List<TicketType> resolvePanelTypes(PanelConfig panel) {
        List<TicketType> result = new ArrayList<>();
        if (panel.typeIds.isEmpty()) {
            result.addAll(module.ticketTypes.values());
            return result;
        }
        for (String typeId : panel.typeIds) {
            TicketType type = module.ticketTypes.get(typeId.toLowerCase().replaceAll("[^a-z0-9_-]", "_"));
            if (type != null) {
                result.add(type);
            }
        }
        return result;
    }

    /** The channel as it is written in config.yml. */
    private String channelName(PanelConfig panel) {
        return panel.channelSpec != null && !panel.channelSpec.isEmpty() ? panel.channelSpec : module.ticketChannelName;
    }

    /** A channel in which users see the panel, or null. */
    TextChannel findPanelChannel(Guild guild) {
        return panels.isEmpty() ? null : resolvePanelChannel(guild, panels.values().iterator().next(), false);
    }

    private TextChannel resolvePanelChannel(Guild guild, PanelConfig panel, boolean create) {
        // 1) The channel of this panel, 2) discord.channels.tickets, 3) ticket-panel-channel
        String global = plugin.getConfig().getString("discord.channels.tickets", "");
        for (String name : new String[]{panel.channelSpec, global, module.ticketChannelName}) {
            TextChannel channel = module.resolveTextChannel(guild, name);
            if (channel != null) return channel;
        }

        // 4) Where it was posted last time, in case somebody renamed that channel in Discord
        Posted old = posted.get(panel.id);
        if (old != null && (old.channelName == null || old.channelName.equals(channelName(panel)))) {
            TextChannel channel = guild.getTextChannelById(old.channelId.isEmpty() ? "0" : old.channelId);
            if (channel != null) return channel;
        }
        if (!create) return null;

        // 5) Create it in the ticket category
        try {
            Category category = module.getOrCreateCategory(guild, module.ticketCategoryName);
            return guild.createTextChannel(module.ticketChannelName)
                .setParent(category)
                .setTopic("Create a support ticket")
                .complete();
        } catch (Exception e) {
            module.warn("Failed to create ticket panel channel: " + e.getMessage());
            return null;
        }
    }

    boolean isPanelChannel(String channelId) {
        if (posted.values().stream().anyMatch(panel -> channelId.equals(panel.channelId))) return true;
        String configured = plugin.getConfig().getString("discord.channels.tickets", "");
        return configured != null && configured.matches("\\d+") && configured.equals(channelId);
    }
}
