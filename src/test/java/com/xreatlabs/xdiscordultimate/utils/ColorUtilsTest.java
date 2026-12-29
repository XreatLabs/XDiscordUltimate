package com.xreatlabs.xdiscordultimate.utils;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ColorUtilsTest {

    private static String strip(String message) {
        return message.replaceAll("(?i)§[0-9a-fk-orx]", "");
    }

    @Test
    void readsCodesAndHexColors() {
        assertEquals("§cHi §lyou", ColorUtils.parse("&cHi &lyou"));
        assertEquals("§x§1§2§a§b§f§fHi", ColorUtils.parse("&#12ABffHi"));
        assertEquals("§x§1§2§a§b§f§fHi", ColorUtils.parse("<#12ABff>Hi"));
        assertEquals("§x§1§2§a§b§f§fHi", ColorUtils.parse("&x&1&2&a&b&f&fHi"));
        assertEquals("A & B &z 100%", ColorUtils.parse("A & B &z 100%"));
    }

    @Test
    void keepsCodesAtTheEnd() {
        assertEquals("§c", ColorUtils.parse("&c"));
        assertEquals("§8[§bXD§8]§r ", ColorUtils.parse("&8[&bXD&8]&r "));
        assertEquals("§8» §r", ColorUtils.parse("&8» &r"));
    }

    @Test
    void closingTagsBringBackTheLookBefore() {
        assertEquals("§cHi §lyou§c there", ColorUtils.parse("&cHi <bold>you</bold> there"));
        assertEquals("§7Use §e/link§7 now", ColorUtils.parse("&7Use <yellow>/link</yellow> now"));
        assertEquals("§cred §9blue§c red§r none", ColorUtils.parse("<red>red <blue>blue</blue> red</red> none"));
        assertEquals("§lbold §c§lred", ColorUtils.parse("<b>bold <color:red>red"));
    }

    @Test
    void formatsWorkInsideGradientsAndRainbows() {
        for (String tag : new String[]{"gradient:#FF0000:#0000FF", "rainbow"}) {
            String end = "</" + tag.split(":")[0] + ">";
            String codes = ColorUtils.parse("<" + tag + ">&lab" + end);
            assertTrue(codes.matches("(§x(§[0-9a-f]){6}§l[ab]){2}§r"), codes);
            assertEquals(codes, ColorUtils.parse("<" + tag + "><bold>ab</bold>" + end));
            assertEquals(codes, ColorUtils.parse("<bold><" + tag + ">ab" + end + "</bold>"));
        }
    }

    @Test
    void gradientsGoThroughAllColors() {
        assertEquals("§x§f§f§0§0§0§0a§x§0§0§f§f§0§0b§x§0§0§0§0§f§fc§r",
            ColorUtils.parse("<gradient:#FF0000:#00FF00:#0000FF>abc</gradient>"));
        // A color inside wins, and the gradient continues behind it
        assertEquals("§x§f§f§0§0§0§0a§eb§x§0§0§0§0§f§fc§r",
            ColorUtils.parse("<gradient:#FF0000:#0000FF>a<yellow>b</yellow>c</gradient>"));
        assertEquals("a\nb", strip(ColorUtils.parse("<gradient:#FF0000:#0000FF>a\nb</gradient>")));
    }

    @Test
    void doesNotSplitEmojisAndJoinedLetters() {
        for (String character : new String[]{"\uD83D\uDE00", "❤️", "ก็", "नि", "क्ष"}) {
            String parsed = ColorUtils.parse("<rainbow>" + character + "x</rainbow>");
            assertTrue(parsed.contains(character), parsed);
            assertEquals(character + "x", strip(parsed));
        }
    }

    @Test
    void leavesUnknownTagsAlone() {
        assertEquals("§eUsage: /report <player> <reason>", ColorUtils.parse("&eUsage: /report <player> <reason>"));
        assertEquals("<gradient:nope>a", ColorUtils.parse("<gradient:nope>a</gradient>"));
        assertEquals("1 < 2 <", ColorUtils.parse("1 < 2 <"));
    }

    @Test
    void doesNotChangeColoredTextAgain() {
        for (String text : new String[]{"&c&lHi <gradient:#FF0000:#0000FF>there</gradient> &7you", "<rainbow>a b</rainbow>&r"}) {
            String once = ColorUtils.parse(text);
            assertEquals(once, ColorUtils.parse(once));
        }
    }
}
