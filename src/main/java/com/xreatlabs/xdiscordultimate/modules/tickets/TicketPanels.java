package com.xreatlabs.xdiscordultimate.modules.tickets;

import com.xreatlabs.xdiscordultimate.XDiscordUltimate;
import com.xreatlabs.xdiscordultimate.utils.EmbedUtils;
import net.dv8tion.jda.api.EmbedBuilder;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.channel.concrete.Category;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.entities.emoji.Emoji;
import net.dv8tion.jda.api.interactions.components.ActionRow;
import net.dv8tion.jda.api.interactions.components.ItemComponent;
import net.dv8tion.jda.api.interactions.components.LayoutComponent;
import net.dv8tion.jda.api.interactions.components.buttons.Button;
import net.dv8tion.jda.api.interactions.components.selections.SelectMenu;
import net.dv8tion.jda.api.interactions.components.selections.SelectOption;
import net.dv8tion.jda.api.interactions.components.selections.StringSelectMenu;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.awt.Color;
import java.time.Instant;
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
    private final Map<String, String> panelChannelIds = new ConcurrentHashMap<>();
    private final Map<String, String> panelMessageIds = new ConcurrentHashMap<>();
    private String panelChannelId = "";
    private String panelMessageId = "";

    TicketPanels(XDiscordUltimate plugin, TicketModule module) {
        this.plugin = plugin;
        this.module = module;
    }

    /** Read where the panels were posted. */
    void load(FileConfiguration data) {
        panelChannelId = data.getString("panel.channel-id", "");
        panelMessageId = data.getString("panel.message-id", "");
        panelChannelIds.clear();
        panelMessageIds.clear();
        ConfigurationSection section = data.getConfigurationSection("panels");
        if (section == null) return;
        for (String id : section.getKeys(false)) {
            panelChannelIds.put(id, section.getString(id + ".channel-id", ""));
            panelMessageIds.put(id, section.getString(id + ".message-id", ""));
        }
    }

    void save(FileConfiguration data) {
        data.set("panel.channel-id", panelChannelId);
        data.set("panel.message-id", panelMessageId);
        data.set("panels", null);
        for (Map.Entry<String, String> entry : panelMessageIds.entrySet()) {
            if (entry.getValue() == null || entry.getValue().isEmpty()) continue;
            String base = "panels." + entry.getKey() + ".";
            data.set(base + "channel-id", panelChannelIds.getOrDefault(entry.getKey(), ""));
            data.set(base + "message-id", entry.getValue());
        }
    }

    void postAll() {
        Guild guild = plugin.getDiscordManager().getMainGuild();
        if (guild == null) return;

        for (PanelConfig panel : panels.values()) {
            try {
                post(guild, panel);
            } catch (Exception e) {
                module.warn("Failed to set up the '" + panel.id + "' ticket panel: " + e.getMessage());
            }
        }
    }

    void post(Guild guild, PanelConfig panel) {
        TextChannel panelChannel = resolvePanelChannel(guild, panel);
        if (panelChannel == null) {
            module.warn("Could not find or create the panel channel for '" + panel.id + "'");
            return;
        }

        String storedChannel = panelChannelIds.getOrDefault(panel.id, "");
        String storedMessage = panelMessageIds.getOrDefault(panel.id, "");
        if ("default".equals(panel.id)) {
            if (storedChannel.isEmpty()) storedChannel = panelChannelId;
            if (storedMessage.isEmpty()) storedMessage = panelMessageId;
        }

        // Remove the panel from the old channel if it moved
        if (!storedMessage.isEmpty() && !storedChannel.isEmpty()
            && !storedChannel.equals(panelChannel.getId())) {
            TextChannel oldChannel = guild.getTextChannelById(storedChannel);
            if (oldChannel != null) {
                oldChannel.deleteMessageById(storedMessage).queue(
                    success -> module.trace("Removed old '" + panel.id + "' ticket panel"),
                    failure -> {});
            }
            storedMessage = "";
        }

        final String panelMessage = storedMessage;
        final TextChannel target = panelChannel;
        if (!panelMessage.isEmpty()) {
            // Update the existing panel
            target.retrieveMessageById(panelMessage).queue(
                message -> message.editMessageEmbeds(buildPanelEmbed(panel).build())
                    .setActionRow(buildPanelActions(panel))
                    .queue(
                        success -> module.trace("Updated '" + panel.id + "' ticket panel in #" + target.getName()),
                        failure -> {
                            module.warn("Failed to update ticket panel: " + failure.getMessage());
                            sendNewPanel(target, panel);
                        }),
                failure -> sendNewPanel(target, panel));
        } else {
            // Remove old panels before posting a fresh one
            target.getHistory().retrievePast(20).queue(
                messages -> {
                    for (Message message : messages) {
                        if (message.getAuthor().isBot() && hasCreateTicketComponent(message)) {
                            message.delete().queue(success -> {}, failure -> {});
                        }
                    }
                    sendNewPanel(target, panel);
                },
                failure -> sendNewPanel(target, panel));
        }
    }

    private boolean hasCreateTicketComponent(Message message) {
        try {
            for (Button button : message.getButtons()) {
                String id = button.getId();
                if (id != null && id.startsWith("create_ticket")) {
                    return true;
                }
            }
            for (LayoutComponent component : message.getComponents()) {
                if (!(component instanceof ActionRow)) continue;
                for (ItemComponent item : ((ActionRow) component).getComponents()) {
                    if (item instanceof SelectMenu
                        && ((SelectMenu) item).getId().startsWith("create_ticket")) {
                        return true;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return false;
    }

    private void sendNewPanel(TextChannel channel, PanelConfig panel) {
        channel.sendMessageEmbeds(buildPanelEmbed(panel).build())
            .setActionRow(buildPanelActions(panel))
            .queue(
                sent -> {
                    panelChannelIds.put(panel.id, channel.getId());
                    panelMessageIds.put(panel.id, sent.getId());
                    if ("default".equals(panel.id)) {
                        panelChannelId = channel.getId();
                        panelMessageId = sent.getId();
                    }
                    module.saveData();
                    module.trace("Posted '" + panel.id + "' ticket panel in #" + channel.getName());
                },
                failure -> module.warn("Failed to send ticket panel: " + failure.getMessage()));
    }

    private EmbedBuilder buildPanelEmbed(PanelConfig panel) {
        Map<String, String> placeholders = new HashMap<>();
        placeholders.put("%max_tickets%", String.valueOf(module.maxOpenTickets));
        placeholders.put("%auto_close_hours%", String.valueOf(module.inactiveHours));
        placeholders.put("%support_role%", module.supportRoleLabel());
        placeholders.put("%category%", module.ticketCategoryLabel());
        placeholders.put("%enabled%", String.valueOf(module.autoCloseInactive));

        EmbedBuilder embed = new EmbedBuilder()
            .setTitle(module.applyPlaceholders(panel.title, placeholders))
            .setDescription(module.applyPlaceholders(panel.description, placeholders))
            .setTimestamp(Instant.now());

        String footer = module.applyPlaceholders(panel.footer, placeholders);
        if (footer != null && !footer.isEmpty()) {
            embed.setFooter(footer, null);
        }

        Color color = module.parseColor(panel.color, EmbedUtils.BRAND_PRIMARY);
        embed.setColor(color);
        try {
            if (panel.image != null && !panel.image.isEmpty()) embed.setImage(panel.image);
            if (panel.thumbnail != null && !panel.thumbnail.isEmpty()) embed.setThumbnail(panel.thumbnail);
        } catch (IllegalArgumentException ignored) {
        }
        plugin.getEmbedUtils().applyStyle("ticket-panel", embed);
        return embed;
    }

    private List<ItemComponent> buildPanelActions(PanelConfig panel) {
        List<ItemComponent> row = new ArrayList<>();
        if ("dropdown".equalsIgnoreCase(panel.mode)) {
            row.add(buildPanelMenu(panel));
        } else {
            row.addAll(buildPanelButtons(panel));
        }
        return row;
    }

    private ItemComponent buildPanelMenu(PanelConfig panel) {
        String placeholder = panel.selectPlaceholder != null && !panel.selectPlaceholder.isEmpty()
            ? panel.selectPlaceholder : "Select a ticket type";
        StringSelectMenu.Builder menu = StringSelectMenu
            .create("create_ticket_menu:" + panel.id)
            .setPlaceholder(placeholder)
            .setRequiredRange(1, 1);

        int added = 0;
        for (TicketType type : resolvePanelTypes(panel)) {
            if (added >= 25) break;
            SelectOption option = SelectOption.of(type.label, type.id);
            if (type.optionDescription != null && !type.optionDescription.isEmpty()) {
                option = option.withDescription(type.optionDescription);
            }
            if (type.emoji != null && !type.emoji.isEmpty()) {
                try {
                    option = option.withEmoji(Emoji.fromUnicode(type.emoji));
                } catch (Exception ignored) {
                }
            }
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
            if (buttons.size() >= 5) break;
            Button button = module.createButton(type.style, "create_ticket:" + type.id, type.label);
            if (button == null) button = Button.primary("create_ticket:" + type.id, type.label);
            if (type.emoji != null && !type.emoji.isEmpty()) {
                try {
                    button = button.withEmoji(Emoji.fromUnicode(type.emoji));
                } catch (Exception ignored) {
                }
            }
            buttons.add(button);
        }
        if (buttons.isEmpty()) {
            buttons.add(Button.primary("create_ticket", module.panelButtonLabel));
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

    private TextChannel resolvePanelChannel(Guild guild, PanelConfig panel) {
        if (panel.channelSpec != null && !panel.channelSpec.isEmpty()) {
            TextChannel channel = module.resolveTextChannel(guild, panel.channelSpec);
            if (channel != null) return channel;
        }
        return resolvePanelChannel(guild);
    }

    TextChannel resolvePanelChannel(Guild guild) {
        // 1) Global tickets channel from discord.channels.tickets (ID or name)
        String configured = plugin.getConfig().getString("discord.channels.tickets", "");
        TextChannel channel = module.resolveTextChannel(guild, configured);
        if (channel != null) return channel;

        // 2) ticket-panel-channel (ID or name)
        channel = module.resolveTextChannel(guild, module.ticketChannelName);
        if (channel != null) return channel;

        // 3) Create it in the ticket category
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
        if (panelChannelId != null && panelChannelId.equals(channelId)) {
            return true;
        }
        for (String id : panelChannelIds.values()) {
            if (channelId.equals(id)) {
                return true;
            }
        }
        String configured = plugin.getConfig().getString("discord.channels.tickets", "");
        return configured != null && configured.matches("\\d+") && configured.equals(channelId);
    }
}
