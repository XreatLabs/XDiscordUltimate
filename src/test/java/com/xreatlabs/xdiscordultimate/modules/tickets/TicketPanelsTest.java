package com.xreatlabs.xdiscordultimate.modules.tickets;

import com.xreatlabs.xdiscordultimate.XDiscordUltimate;
import com.xreatlabs.xdiscordultimate.discord.DiscordManager;
import com.xreatlabs.xdiscordultimate.utils.ConfigManager;
import com.xreatlabs.xdiscordultimate.utils.EmbedUtils;
import net.dv8tion.jda.api.JDA;
import net.dv8tion.jda.api.entities.Guild;
import net.dv8tion.jda.api.entities.Member;
import net.dv8tion.jda.api.entities.Message;
import net.dv8tion.jda.api.entities.MessageHistory;
import net.dv8tion.jda.api.entities.SelfUser;
import net.dv8tion.jda.api.entities.channel.concrete.TextChannel;
import net.dv8tion.jda.api.exceptions.ErrorResponseException;
import net.dv8tion.jda.api.interactions.components.ActionRow;
import net.dv8tion.jda.api.interactions.components.buttons.Button;
import net.dv8tion.jda.api.requests.ErrorResponse;
import net.dv8tion.jda.api.requests.RestAction;
import net.dv8tion.jda.api.requests.restaction.AuditableRestAction;
import net.dv8tion.jda.api.requests.restaction.MessageCreateAction;
import net.dv8tion.jda.api.requests.restaction.MessageEditAction;
import net.dv8tion.jda.api.utils.messages.MessageCreateData;
import net.dv8tion.jda.api.utils.messages.MessageEditData;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Plays through restarts with a Discord channel that only exists in memory. */
class TicketPanelsTest {

    private final Map<String, Message> channelMessages = new java.util.LinkedHashMap<>();
    private final List<String> sent = new ArrayList<>();
    private final List<String> edited = new ArrayList<>();
    private final YamlConfiguration config = YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml"));
    private Throwable editFailure;
    private boolean mayReadHistory = true;
    private Guild guild;
    private TextChannel channel;
    private SelfUser self;
    private XDiscordUltimate plugin;

    @BeforeEach
    void createDiscord() {
        JDA jda = mock(JDA.class);
        self = mock(SelfUser.class);
        when(jda.getSelfUser()).thenReturn(self);
        guild = mock(Guild.class);
        channel = mock(TextChannel.class);
        when(channel.getId()).thenReturn("500");
        when(channel.getName()).thenReturn("create-ticket");
        when(channel.getGuild()).thenReturn(guild);
        when(guild.getTextChannels()).thenReturn(List.of(channel));
        when(guild.getTextChannelById("500")).thenReturn(channel);
        Member bot = mock(Member.class);
        when(guild.getSelfMember()).thenReturn(bot);
        when(bot.hasPermission(any(net.dv8tion.jda.api.entities.channel.middleman.GuildChannel.class),
            any(net.dv8tion.jda.api.Permission[].class))).thenAnswer(call -> mayReadHistory);

        when(channel.sendMessage(any(MessageCreateData.class))).thenAnswer(call -> {
            String id = String.valueOf(1000 + sent.size());
            sent.add(id);
            Message message = message(jda, id, call.getArgument(0, MessageCreateData.class).getComponents());
            return answer(MessageCreateAction.class, message, null);
        });
        when(channel.editMessageById(anyString(), any(MessageEditData.class))).thenAnswer(call -> {
            String id = call.getArgument(0);
            Throwable failure = editFailure != null ? editFailure : channelMessages.containsKey(id) ? null : gone();
            if (failure == null) edited.add(id);
            return answer(MessageEditAction.class, channelMessages.get(id), failure);
        });
        MessageHistory history = mock(MessageHistory.class);
        when(channel.getHistory()).thenReturn(history);
        when(history.retrievePast(anyInt())).thenAnswer(call -> {
            List<Message> newestFirst = new ArrayList<>(channelMessages.values());
            java.util.Collections.reverse(newestFirst);
            return answer(RestAction.class, newestFirst, null);
        });

        plugin = mock(XDiscordUltimate.class);
        ConfigManager settings = mock(ConfigManager.class);
        DiscordManager discord = mock(DiscordManager.class);
        when(plugin.getLogger()).thenReturn(Logger.getLogger("test"));
        when(plugin.getConfig()).thenReturn(config);
        when(plugin.getConfigManager()).thenReturn(settings);
        when(settings.getFeatureConfig(anyString())).thenReturn(config.getConfigurationSection("features.tickets"));
        when(plugin.getDiscordManager()).thenReturn(discord);
        when(discord.isReady()).thenReturn(true);
        when(discord.getMainGuild()).thenReturn(guild);
        when(plugin.getEmbedUtils()).thenReturn(new EmbedUtils(plugin));
    }

    private static ErrorResponseException gone() {
        ErrorResponseException failure = mock(ErrorResponseException.class);
        when(failure.getErrorResponse()).thenReturn(ErrorResponse.UNKNOWN_MESSAGE);
        return failure;
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static <T extends RestAction> T answer(Class<T> type, Object result, Throwable failure) {
        T action = mock(type);
        doAnswer(call -> {
            if (failure != null) {
                call.getArgument(1, Consumer.class).accept(failure);
            } else {
                call.getArgument(0, Consumer.class).accept(result);
            }
            return null;
        }).when(action).queue(any(), any());
        return action;
    }

    private Message message(JDA jda, String id, List<net.dv8tion.jda.api.interactions.components.LayoutComponent> components) {
        Message message = mock(Message.class);
        when(message.getId()).thenReturn(id);
        when(message.getJDA()).thenReturn(jda);
        when(message.getAuthor()).thenReturn(self);
        when(message.getComponents()).thenReturn((List) components);
        when(message.delete()).thenAnswer(call -> {
            channelMessages.remove(id);
            return answer(AuditableRestAction.class, null, null);
        });
        channelMessages.put(id, message);
        return message;
    }

    /** Start the panels as after a restart, with what was saved before. */
    private YamlConfiguration start(YamlConfiguration saved) {
        TicketModule module = new TicketModule(plugin);
        module.loadConfiguration();
        module.panels.load(saved);
        module.panels.postAll();
        YamlConfiguration data = new YamlConfiguration();
        module.panels.save(data);
        return data;
    }

    @Test
    void editsTheSamePanelAfterEveryRestart() {
        YamlConfiguration data = start(new YamlConfiguration());
        assertEquals(List.of("1000"), sent);
        for (int i = 0; i < 3; i++) data = start(data);
        assertEquals(List.of("1000"), sent);
        assertEquals(List.of("1000", "1000", "1000"), edited);
        assertEquals("1000", data.getString("panels.default.message-id"));
        assertEquals("500", data.getString("panels.default.channel-id"));
    }

    @Test
    void findsThePanelWhenItsIdWasNotSaved() {
        start(new YamlConfiguration());
        YamlConfiguration data = start(new YamlConfiguration());
        assertEquals(List.of("1000"), sent);
        assertEquals("1000", data.getString("panels.default.message-id"));
    }

    @Test
    void readsWhereOldVersionsPostedThePanel() {
        start(new YamlConfiguration());
        YamlConfiguration old = new YamlConfiguration();
        old.set("panel.channel-id", "500");
        old.set("panel.message-id", "1000");
        start(old);
        assertEquals(List.of("1000"), sent);
        assertEquals(List.of("1000"), edited);
    }

    @Test
    void doesNotPostAgainWhenDiscordHasProblems() {
        YamlConfiguration data = start(new YamlConfiguration());
        editFailure = new java.net.SocketTimeoutException("timeout");
        data = start(data);
        assertEquals(List.of("1000"), sent);
        assertEquals("1000", data.getString("panels.default.message-id"));
    }

    @Test
    void doesNotNeedTheHistoryToFindThePanel() {
        mayReadHistory = false;
        start(start(new YamlConfiguration()));
        assertEquals(List.of("1000"), sent);
    }

    @Test
    void postsAgainWhenSomebodyDeletedThePanel() {
        YamlConfiguration data = start(new YamlConfiguration());
        channelMessages.clear();
        data = start(data);
        assertEquals(List.of("1000", "1001"), sent);
        assertEquals("1001", data.getString("panels.default.message-id"));
    }

    @Test
    void removesTheExtraPanelsOfOlderVersions() {
        YamlConfiguration data = start(new YamlConfiguration());
        JDA jda = channelMessages.get("1000").getJDA();
        message(jda, "1", List.of(ActionRow.of(Button.primary("create_ticket", "Create"))));
        message(jda, "2", List.of(ActionRow.of(Button.primary("close_ticket", "Other"))));
        start(data);
        assertEquals(Set.of("1000", "2"), channelMessages.keySet());
    }

    @Test
    void keepsSeveralPanelsInOneChannelApart() {
        config.set("features.tickets.types.support.label", "Support");
        config.set("features.tickets.types.report.label", "Report");
        config.set("features.tickets.panels.first.types", List.of("support"));
        config.set("features.tickets.panels.second.types", List.of("report"));
        config.set("features.tickets.panels.third.mode", "dropdown");
        YamlConfiguration data = start(new YamlConfiguration());
        assertEquals(3, sent.size());
        start(data);
        start(new YamlConfiguration());
        assertEquals(3, sent.size());
        assertEquals(3, channelMessages.size());
    }

    @Test
    void usesTheChannelAfterItWasRenamedInDiscord() {
        YamlConfiguration data = start(new YamlConfiguration());
        when(channel.getName()).thenReturn("🎫-help");
        start(data);
        assertEquals(List.of("1000"), sent);
        assertEquals(List.of("1000"), edited);
    }

    @Test
    void knowsWhichMessagesAreAPanel() {
        Set<String> buttons = Set.of("create_ticket:support");
        assertTrue(TicketPanels.belongsTo("a", buttons, true, Set.of("create_ticket")));
        assertTrue(TicketPanels.belongsTo("a", buttons, false, Set.of("create_ticket:support")));
        assertTrue(TicketPanels.belongsTo("a", buttons, false, Set.of("create_ticket_menu:a")));
        assertFalse(TicketPanels.belongsTo("a", buttons, false, Set.of("create_ticket_menu:b")));
        assertFalse(TicketPanels.belongsTo("a", buttons, true, Set.of("close_ticket")));
        assertTrue(TicketPanels.isGone(gone()));
        assertFalse(TicketPanels.isGone(new RuntimeException()));
    }

    private static String plain(net.dv8tion.jda.api.entities.MessageEmbed embed) {
        StringBuilder text = new StringBuilder(embed.getTitle() + "\n" + embed.getDescription());
        embed.getFields().forEach(field -> text.append("\n[").append(field.getName()).append("] ").append(field.getValue()));
        return text.toString();
    }

    @Test
    void welcomeAndCloseMessagesLookLikeBefore() {
        TicketModule module = new TicketModule(plugin);
        module.loadConfiguration();
        Ticket ticket = new Ticket("7", "42", "Steve", "Lost %id%", "500");
        ticket.type = module.defaultTicketType();
        module.setActionButtons(ticket);
        MessageCreateData welcome = module.buildWelcome(ticket);
        String text = plain(welcome.getEmbeds().get(0));
        assertTrue(text.startsWith("Ticket #7 - MEDIUM\nWelcome <@42>!\n\n**Type:** Create Ticket\n**Subject:** Lost %id%\n"), text);
        assertTrue(text.contains("[Ticket Information] Created: <t:"), text);
        assertTrue(text.endsWith("Status: Open\nPriority: 🟡 MEDIUM"), text);
        List<Button> buttons = ((ActionRow) welcome.getComponents().get(0)).getButtons();
        assertEquals(List.of("Close Ticket", "Claim Ticket"), buttons.stream().map(Button::getLabel).collect(java.util.stream.Collectors.toList()));

        Map<String, String> values = module.placeholders(ticket);
        values.put("%by%", "Ann");
        values.put("%reason%", null);
        values.put("%deleted%", "");
        String closed = plain(module.texts.embed("closed", java.awt.Color.GRAY, values).build());
        assertTrue(closed.startsWith("Ticket Closed\nThis ticket has been closed by **Ann**.\n[Ticket ID] 7\n[Priority] MEDIUM\n[Duration] 0 hours"), closed);
    }

    @Test
    void welcomeFollowsTheSettings() {
        config.set("features.tickets.buttons.claim-enabled", false);
        config.set("features.tickets.buttons.close-label", "");
        config.set("features.tickets.buttons.close-style", "SUCCESS");
        config.set("features.tickets.buttons.links", List.of(Map.of("label", "Rules", "url", "https://example.com/%id%")));
        config.set("features.tickets.welcome.content", "Hey %user%");
        config.set("features.tickets.types.shop.label", "Shop");
        config.set("features.tickets.types.shop.welcome.author", "Shop team");
        config.set("features.tickets.types.shop.welcome-title", "Shop #%id%: %answer_1%");
        config.set("features.tickets.types.shop.questions", List.of("What?"));
        config.set("features.tickets.types.shop.default-priority", "HIGH");
        TicketModule module = new TicketModule(plugin);
        module.loadConfiguration();
        Ticket ticket = new Ticket("7", "42", "Steve", "Shop", "500");
        ticket.type = module.defaultTicketType();
        ticket.answers.add("Swords");
        ticket.claimedBy = "Ann";
        module.setActionButtons(ticket);
        MessageCreateData welcome = module.buildWelcome(ticket);
        assertEquals("Hey <@42>", welcome.getContent());
        assertEquals("Shop #7: Swords", welcome.getEmbeds().get(0).getTitle());
        assertEquals("Shop team", welcome.getEmbeds().get(0).getAuthor().getName());
        String text = plain(welcome.getEmbeds().get(0));
        assertTrue(text.contains("Status: Claimed by Ann") && text.contains("[Form Answers] **What?**\nSwords"), text);
        List<Button> buttons = ((ActionRow) welcome.getComponents().get(0)).getButtons();
        assertEquals(2, buttons.size());
        assertEquals("", buttons.get(0).getLabel());
        assertEquals(net.dv8tion.jda.api.interactions.components.buttons.ButtonStyle.SUCCESS, buttons.get(0).getStyle());
        assertEquals("https://example.com/7", buttons.get(1).getUrl());
        assertEquals(TicketPriority.HIGH, ticket.type.priority);
    }
}
