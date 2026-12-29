package com.xreatlabs.xdiscordultimate.modules.chatbridge;

import com.xreatlabs.xdiscordultimate.utils.ColorUtils;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Builds the chat line for a Discord message: links open when clicked, and the author's name can
 * show details and suggest a command.
 *
 * Links and the name are replaced by characters nobody can type while the colors are applied, so
 * the "&amp;" and "_" in a link are not mistaken for formatting.
 */
final class DiscordChatLine {

    private static final char NAME_START = '\uE000';
    private static final char NAME_END = '\uE001';
    private static final char AMPERSAND = '\uE002';
    private static final char LESS_THAN = '\uE003';
    private static final char FIRST_LINK = '\uE100';
    private static final int MAX_LINKS = 100;

    private static final Pattern RESERVED = Pattern.compile("[\uE000-\uF8FF]");
    private static final Pattern URL = Pattern.compile("https?://[^\\s<>&" + LESS_THAN + "]+");

    private DiscordChatLine() {
    }

    /** Text typed by a Discord user. Without this, the "&amp;D" in "R&amp;D" would be a color. */
    static String escape(String text) {
        return RESERVED.matcher(text).replaceAll("").replace("\u00a7", "").replace('&', AMPERSAND).replace('<', LESS_THAN);
    }

    private static String unescape(String text) {
        return text.replace(AMPERSAND, '&').replace(LESS_THAN, '<');
    }

    /**
     * @param format discord-format from the config, with %user% and %message%
     * @param name the author's name, including color codes
     * @param message the text of the message; parts written by users went through {@link #escape}
     * @param styling applied to the message without its links, for example to convert Markdown
     */
    static BaseComponent[] build(String format, String name, String message, UnaryOperator<String> styling,
                                 HoverEvent nameHover, ClickEvent nameClick) {
        List<String> links = new ArrayList<>();
        Matcher matcher = URL.matcher(message);
        StringBuffer withoutLinks = new StringBuffer();
        while (matcher.find() && links.size() < MAX_LINKS) {
            matcher.appendReplacement(withoutLinks, "&9&n" + (char) (FIRST_LINK + links.size()) + "&r");
            links.add(unescape(matcher.group()));
        }
        matcher.appendTail(withoutLinks);

        String line = format
            .replace("%user%", NAME_START + name + "&r" + NAME_END)
            .replace("%message%", styling.apply(withoutLinks.toString()));

        List<BaseComponent> result = new ArrayList<>();
        boolean inName = false;
        for (BaseComponent part : TextComponent.fromLegacyText(ColorUtils.parse(line))) {
            String text = ((TextComponent) part).getText();
            StringBuilder plain = new StringBuilder();
            for (int i = 0; i <= text.length(); i++) {
                char c = i < text.length() ? text.charAt(i) : NAME_END;
                int link = c - FIRST_LINK;
                boolean special = i == text.length() || c == NAME_START || c == NAME_END || (link >= 0 && link < links.size());
                if (!special) {
                    plain.append(c);
                    continue;
                }
                if (plain.length() > 0) {
                    TextComponent piece = piece(part, unescape(plain.toString()));
                    if (inName) {
                        piece.setHoverEvent(nameHover);
                        piece.setClickEvent(nameClick);
                    }
                    result.add(piece);
                    plain.setLength(0);
                }
                if (i == text.length()) break;
                if (c == NAME_START) inName = true;
                else if (c == NAME_END) inName = false;
                else result.add(link(part, links.get(link)));
            }
        }
        return result.toArray(new BaseComponent[0]);
    }

    private static TextComponent link(BaseComponent style, String url) {
        TextComponent link = piece(style, url.length() > 60 ? url.substring(0, 57) + "..." : url);
        link.setClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, url));
        link.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT,
            new Text("Open " + (url.length() > 100 ? url.substring(0, 97) + "..." : url))));
        return link;
    }

    static HoverEvent hover(String text) {
        return new HoverEvent(HoverEvent.Action.SHOW_TEXT, new Text(TextComponent.fromLegacyText(ColorUtils.parse(text))));
    }

    private static TextComponent piece(BaseComponent style, String text) {
        TextComponent piece = new TextComponent((TextComponent) style);
        piece.setText(text);
        piece.setClickEvent(null); // Bungee makes some links clickable by itself
        return piece;
    }
}
