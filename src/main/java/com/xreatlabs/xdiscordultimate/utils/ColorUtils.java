package com.xreatlabs.xdiscordultimate.utils;

import java.awt.Color;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns the formatting of messages into Minecraft color codes. Understands &amp; and § codes, hex colors
 * (&amp;#RRGGBB, &lt;#RRGGBB&gt;) and tags such as &lt;bold&gt;, &lt;red&gt;, &lt;rainbow&gt; and
 * &lt;gradient:#RRGGBB:#RRGGBB:...&gt;. Tags can be put inside each other, and a closing tag brings back
 * the look from before the tag. Unknown tags stay as they are.
 */
public class ColorUtils {

    private static final char SECTION = '§';
    private static final String COLOR_CODES = "0123456789abcdef";
    /** In the order of the format bits below. */
    private static final String FORMAT_CODES = "klmno";
    private static final String RESET = "r";

    private static final Pattern TAG = Pattern.compile("<(/?)([#a-zA-Z_]+[a-zA-Z0-9_]*)(?::?([^<>]*))?>");
    private static final Pattern HEX = Pattern.compile("#[A-Fa-f0-9]{6}");
    private static final Pattern CHARACTER = Pattern.compile("\\X");

    private static final Map<String, String> COLOR_NAMES = Map.ofEntries(
        Map.entry("black", "0"), Map.entry("dark_blue", "1"), Map.entry("dark_green", "2"), Map.entry("dark_aqua", "3"),
        Map.entry("dark_red", "4"), Map.entry("dark_purple", "5"), Map.entry("gold", "6"), Map.entry("gray", "7"),
        Map.entry("grey", "7"), Map.entry("dark_gray", "8"), Map.entry("dark_grey", "8"), Map.entry("blue", "9"),
        Map.entry("green", "a"), Map.entry("aqua", "b"), Map.entry("red", "c"), Map.entry("light_purple", "d"),
        Map.entry("yellow", "e"), Map.entry("white", "f"));
    private static final int[] COLOR_VALUES = {0x000000, 0x0000AA, 0x00AA00, 0x00AAAA, 0xAA0000, 0xAA00AA, 0xFFAA00, 0xAAAAAA,
        0x555555, 0x5555FF, 0x55FF55, 0x55FFFF, 0xFF5555, 0xFF55FF, 0xFFFF55, 0xFFFFFF};
    private static final Map<String, String> FORMAT_NAMES = Map.ofEntries(
        Map.entry("bold", "l"), Map.entry("b", "l"), Map.entry("italic", "o"), Map.entry("i", "o"), Map.entry("em", "o"),
        Map.entry("underlined", "n"), Map.entry("underline", "n"), Map.entry("u", "n"),
        Map.entry("strikethrough", "m"), Map.entry("st", "m"), Map.entry("obfuscated", "k"), Map.entry("obf", "k"));

    private static final List<Color> RAINBOW = List.of(new Color(255, 0, 0), new Color(255, 127, 0), new Color(255, 255, 0),
        new Color(0, 255, 0), new Color(0, 255, 255), new Color(0, 0, 255), new Color(127, 0, 255));

    /** Colors spread over the characters between the tags. */
    private static final class Gradient {
        final List<Color> colors;
        int length;

        Gradient(List<Color> colors) {
            this.colors = colors;
        }

        String colorAt(int index) {
            float position = length > 1 ? (float) index / (length - 1) * (colors.size() - 1) : 0;
            int first = Math.min((int) position, colors.size() - 1);
            Color from = colors.get(first);
            Color to = colors.get(Math.min(first + 1, colors.size() - 1));
            float ratio = position - first;
            return hex(new Color(mix(from.getRed(), to.getRed(), ratio), mix(from.getGreen(), to.getGreen(), ratio),
                mix(from.getBlue(), to.getBlue(), ratio)));
        }

        private static int mix(int from, int to, float ratio) {
            return Math.round(from + ratio * (to - from));
        }
    }

    /** How a piece of text looks. Without color and gradient it looks like whatever is in front of it. */
    private static final class Style {
        static final Style INHERIT = new Style(null, null, 0);
        final String color; // color code, #rrggbb, "r" or null
        final Gradient gradient;
        final int formats;

        Style(String color, Gradient gradient, int formats) {
            this.color = color;
            this.gradient = gradient;
            this.formats = formats;
        }

        Style withFormat(char code) {
            return new Style(color, gradient, formats | 1 << FORMAT_CODES.indexOf(code));
        }
    }

    private static final class Piece {
        final String text;
        final Style style;
        final int index;

        Piece(String text, Style style, int index) {
            this.text = text;
            this.style = style;
            this.index = index;
        }
    }

    private static final class Tag {
        final String name;
        final Style before;
        final Gradient gradient;

        Tag(String name, Style before, Gradient gradient) {
            this.name = name;
            this.before = before;
            this.gradient = gradient;
        }
    }

    public static String parse(String message) {
        if (message == null || message.isEmpty()) return message;
        return new Parser(message).run();
    }

    private static final class Parser {
        private final String message;
        private final Matcher tags;
        private final List<Piece> pieces = new ArrayList<>();
        private final Deque<Tag> open = new ArrayDeque<>();
        private final StringBuilder text = new StringBuilder();
        private Style style = Style.INHERIT;

        Parser(String message) {
            this.message = message;
            this.tags = TAG.matcher(message);
        }

        String run() {
            int i = 0;
            while (i < message.length()) {
                char c = message.charAt(i);
                int used = c == '&' || c == SECTION ? readCode(i) : c == '<' ? readTag(i) : 0;
                if (used == 0) text.append(c);
                i += Math.max(1, used);
            }
            flush();
            return write();
        }

        /** The text so far keeps the style it was read with. */
        private void change(Style next) {
            flush();
            style = next;
        }

        private void flush() {
            if (text.length() == 0) return;
            Matcher characters = CHARACTER.matcher(text);
            String joined = "";
            while (characters.find()) {
                joined += characters.group();
                // A Hindi letter that ends with a virama is drawn together with the next one
                if (joined.endsWith("\u094D") && characters.end() < text.length()) continue;
                pieces.add(new Piece(joined, style, style.gradient == null ? 0 : style.gradient.length));
                joined = "";
                for (Tag tag : open) {
                    if (tag.gradient != null) tag.gradient.length++;
                }
            }
            text.setLength(0);
        }

        /** Read a color code. Returns how many characters it has, or 0 when there is none. */
        private int readCode(int start) {
            if (start + 1 >= message.length()) return 0;
            char marker = message.charAt(start);
            char code = Character.toLowerCase(message.charAt(start + 1));
            if (code == '#' && start + 8 <= message.length() && HEX.matcher(message.substring(start + 1, start + 8)).matches()) {
                change(new Style(message.substring(start + 1, start + 8).toLowerCase(Locale.ROOT), null, 0));
                return 8;
            }
            if (code == 'x' && start + 14 <= message.length()) {
                StringBuilder hex = new StringBuilder("#");
                for (int i = start + 2; i < start + 14; i += 2) {
                    if (message.charAt(i) != marker) return 0;
                    hex.append(message.charAt(i + 1));
                }
                if (!HEX.matcher(hex).matches()) return 0;
                change(new Style(hex.toString().toLowerCase(Locale.ROOT), null, 0));
                return 14;
            }
            if (COLOR_CODES.indexOf(code) >= 0) {
                change(new Style(String.valueOf(code), null, 0));
            } else if (FORMAT_CODES.indexOf(code) >= 0) {
                change(style.withFormat(code));
            } else if (code == 'r') {
                change(plain());
            } else {
                return 0;
            }
            return 2;
        }

        /** The look after a reset: inside a gradient that is the gradient. */
        private Style plain() {
            for (Tag tag : open) {
                if (tag.gradient != null) return new Style(null, tag.gradient, 0);
            }
            return new Style(RESET, null, 0);
        }

        /** Read a tag. Returns how many characters it has, or 0 when it is not a known one. */
        private int readTag(int start) {
            tags.region(start, message.length());
            if (!tags.lookingAt()) return 0;
            boolean closing = !tags.group(1).isEmpty();
            String name = tags.group(2).toLowerCase(Locale.ROOT);
            String arguments = tags.group(3) == null ? "" : tags.group(3);
            int length = tags.end() - start;

            Gradient gradient = null;
            Style next;
            if (closing && arguments.isEmpty()) {
                return close(name) ? length : 0;
            } else if (closing) {
                return 0;
            } else if (name.equals("gradient")) {
                List<Color> colors = new ArrayList<>();
                for (String argument : arguments.split(":")) {
                    String color = color(argument);
                    if (color == null) return 0;
                    colors.add(value(color));
                }
                gradient = new Gradient(colors);
                next = new Style(null, gradient, style.formats);
            } else if (name.equals("rainbow")) {
                gradient = new Gradient(RAINBOW);
                next = new Style(null, gradient, style.formats);
            } else if (name.equals("color") || name.equals("colour") || name.equals("c")) {
                String color = color(arguments);
                if (color == null) return 0;
                next = new Style(color, null, style.formats);
                name = "color";
            } else if (!arguments.isEmpty()) {
                return 0;
            } else if (name.equals("reset") || name.equals("r")) {
                flush();
                open.clear();
                style = new Style(RESET, null, 0);
                return length;
            } else if (FORMAT_NAMES.containsKey(name)) {
                name = FORMAT_NAMES.get(name);
                next = style.withFormat(name.charAt(0));
            } else if (color(name) != null) {
                next = new Style(color(name), null, style.formats);
            } else {
                return 0;
            }
            flush();
            open.push(new Tag(name, style, gradient));
            style = next;
            return length;
        }

        private boolean close(String name) {
            boolean known = name.equals("gradient") || name.equals("rainbow") || FORMAT_NAMES.containsKey(name) || color(name) != null
                || name.equals("color") || name.equals("colour") || name.equals("c");
            if (!known) return false;
            String wanted = FORMAT_NAMES.getOrDefault(name, name.equals("colour") || name.equals("c") ? "color" : name);
            if (open.stream().noneMatch(tag -> tag.name.equals(wanted))) return true;
            flush();
            Tag tag;
            do {
                tag = open.pop();
            } while (!tag.name.equals(wanted));
            style = tag.before;
            return true;
        }

        private String write() {
            StringBuilder result = new StringBuilder(message.length() + 16);
            String color = null;
            int formats = 0;
            for (Piece piece : pieces) {
                Style wanted = piece.style;
                // The color of a space cannot be seen
                boolean invisible = wanted.gradient != null && wanted.formats == 0 && formats == 0 && piece.text.isBlank();
                if (!invisible) {
                    String next = wanted.gradient != null ? wanted.gradient.colorAt(piece.index) : wanted.color;
                    writeChange(result, color, formats, next, wanted.formats);
                    color = next;
                    formats = wanted.formats;
                }
                result.append(piece.text);
            }
            // A code at the end is for the text that is added behind this message
            if (style.gradient == null) writeChange(result, color, formats, style.color, style.formats);
            return result.toString();
        }

        private static void writeChange(StringBuilder result, String color, int formats, String nextColor, int nextFormats) {
            boolean sameColor = color == null ? nextColor == null : color.equals(nextColor);
            int added = nextFormats;
            if (sameColor && (formats & ~nextFormats) == 0) {
                added = nextFormats & ~formats;
            } else if (nextColor != null && nextColor.startsWith("#")) {
                result.append(SECTION).append('x');
                for (char digit : nextColor.substring(1).toCharArray()) result.append(SECTION).append(digit);
            } else {
                result.append(SECTION).append(nextColor == null ? RESET : nextColor);
            }
            for (int i = 0; i < FORMAT_CODES.length(); i++) {
                if ((added & 1 << i) != 0) result.append(SECTION).append(FORMAT_CODES.charAt(i));
            }
        }
    }

    /** The color code or #rrggbb for a color name or hex value, or null when it is neither. */
    private static String color(String name) {
        String lower = name.trim().toLowerCase(Locale.ROOT);
        return HEX.matcher(lower).matches() ? lower : COLOR_NAMES.get(lower);
    }

    private static Color value(String color) {
        return color.startsWith("#") ? Color.decode(color) : new Color(COLOR_VALUES[COLOR_CODES.indexOf(color)]);
    }

    private static String hex(Color color) {
        return String.format("#%06x", color.getRGB() & 0xFFFFFF);
    }

    /** Remove everything that {@link #parse} would turn into formatting. */
    public static String stripCodes(String text) {
        return text.replaceAll("[&§<>]", "");
    }
}
