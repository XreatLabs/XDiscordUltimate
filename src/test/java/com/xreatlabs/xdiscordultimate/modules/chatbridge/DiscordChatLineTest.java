package com.xreatlabs.xdiscordultimate.modules.chatbridge;

import net.md_5.bungee.api.ChatColor;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ClickEvent;
import org.junit.jupiter.api.Test;

import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class DiscordChatLineTest {

    private static final ClickEvent REPLY = new ClickEvent(ClickEvent.Action.SUGGEST_COMMAND, "/dreply #1 ");

    private static BaseComponent[] line(String format, String message) {
        return DiscordChatLine.build(format, "&cAlex", DiscordChatLine.escape(message), text -> text.replaceAll("_(.+?)_", "&o$1&r"),
            DiscordChatLine.hover("info"), REPLY);
    }

    private static String plain(BaseComponent[] line) {
        StringBuilder text = new StringBuilder();
        for (BaseComponent part : line) text.append(part.toPlainText());
        return text.toString();
    }

    @Test
    void linksKeepTheirCharacters() {
        String url = "https://example.com/a_b_c?x=1&b=2$1";
        BaseComponent[] line = line("&7[D] %user%&7: &f%message%", "look _here_ " + url + " and http://b.co");
        assertEquals("[D] Alex: look here " + url + " and http://b.co", plain(line));
        BaseComponent[] links = Arrays.stream(line)
            .filter(part -> part.getClickEvent() != null && part.getClickEvent().getAction() == ClickEvent.Action.OPEN_URL)
            .toArray(BaseComponent[]::new);
        assertEquals(2, links.length);
        assertEquals(url, links[0].getClickEvent().getValue());
        assertEquals(ChatColor.BLUE, links[0].getColor());
    }

    @Test
    void onlyTheNameCanBeClicked() {
        BaseComponent[] line = line("%user%: %message%", "hi");
        assertEquals(REPLY, line[0].getClickEvent());
        assertEquals(ChatColor.RED, line[0].getColor());
        assertNotNull(line[0].getHoverEvent());
        assertNull(line[line.length - 1].getClickEvent());
    }

    @Test
    void discordUsersCannotAddColors() {
        BaseComponent[] line = line("%message%", "R&D <b> &kx");
        assertEquals("R&D <b> &kx", plain(line));
        assertTrue(Arrays.stream(line).noneMatch(BaseComponent::isObfuscated));
    }

    @Test
    void codesAfterALinkAreNotPartOfIt() {
        BaseComponent[] line = DiscordChatLine.build("%message%", "", "&7" + DiscordChatLine.escape("https://b.co/a?b=1&r=2") + "&r",
            text -> text, null, null);
        assertEquals("https://b.co/a?b=1&r=2", plain(line));
    }

    @Test
    void worksInsideAGradient() {
        BaseComponent[] line = line("<gradient:#FF0000:#0000FF>%user%: %message%</gradient>", "hi $5 https://b.co/x");
        assertEquals("Alex: hi $5 https://b.co/x", plain(line));
    }
}
