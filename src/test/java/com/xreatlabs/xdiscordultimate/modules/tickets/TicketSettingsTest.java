package com.xreatlabs.xdiscordultimate.modules.tickets;

import com.xreatlabs.xdiscordultimate.utils.EmbedTemplate;
import net.dv8tion.jda.api.entities.MessageEmbed;
import net.dv8tion.jda.api.interactions.components.buttons.Button;
import net.dv8tion.jda.api.interactions.components.text.TextInput;
import net.dv8tion.jda.api.interactions.components.text.TextInputStyle;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.Test;

import java.awt.Color;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TicketSettingsTest {

    private static YamlConfiguration yaml(String text) throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(text);
        return yaml;
    }

    @Test
    void fillsPlaceholdersOnce() {
        Map<String, String> values = TicketTexts.values("%subject%", "%id% costs $1", "%id%", "7", "%reason%", null);
        assertEquals("7: %id% costs $1 %other%", EmbedTemplate.fill("%id%: %subject% %other%%reason%", values));
    }

    @Test
    void leavesOutLinesWithoutValues() {
        Map<String, String> values = TicketTexts.values("%by%", "Ann", "%reason%", null, "%deleted%", "");
        assertEquals("Closed by Ann.\n\n100% done", TicketTexts.fillLines("Closed by %by%.\n**Reason:** %reason%\n\nDeleted %deleted%.\n100% done", values));
        assertEquals("Ann: ", TicketTexts.fillLines("%by%: %reason%", values));
    }

    @Test
    void everyMessageInTheCodeIsInTheConfig() throws Exception {
        YamlConfiguration config = YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml"));
        TreeSet<String> used = new TreeSet<>();
        for (File file : new File("src/main/java/com/xreatlabs/xdiscordultimate/modules/tickets").listFiles()) {
            String code = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            Matcher call = Pattern.compile("texts\\s*\\.(?:success|error|warning|info|embed|read|text)\\((.*)|new Refusal\\((.*)|notifyTicketFailure\\(userId, minecraftName, (.*)").matcher(code);
            while (call.find()) {
                String arguments = call.group(1) != null ? call.group(1) : call.group(2) != null ? call.group(2) : call.group(3);
                Matcher key = Pattern.compile("\"([a-z-]+)\"").matcher(arguments);
                while (key.find()) used.add(key.group(1));
            }
        }
        used.removeAll(List.of("title", "description"));
        assertTrue(used.size() > 40, used.toString());
        TreeSet<String> listed = new TreeSet<>(config.getConfigurationSection("features.tickets.messages").getKeys(false));
        assertEquals(listed, used);
        for (String key : listed) {
            assertNotNull(config.getString("features.tickets.messages." + key + ".title"), key);
            assertNotNull(config.getString("features.tickets.messages." + key + ".description"), key);
        }
    }

    @Test
    void embedsTakeWhatIsMissingFromTheOther() throws Exception {
        EmbedTemplate general = EmbedTemplate.read(yaml("title: General\nauthor: Team\ntimestamp: false\nfields:\n  - {name: a, value: b, inline: true}\n"), "", null);
        MessageEmbed embed = EmbedTemplate.read(yaml("welcome:\n  title: Report\n  image: broken\n  author-icon: 'https://example.com/a.png'\n"), "welcome.", general)
            .build(Color.RED).build();
        assertEquals("Report", embed.getTitle());
        assertEquals("Team", embed.getAuthor().getName());
        assertEquals("https://example.com/a.png", embed.getAuthor().getIconUrl());
        assertNull(embed.getTimestamp());
        assertNull(embed.getImage());
        assertEquals(1, embed.getFields().size());
        assertTrue(EmbedTemplate.read(yaml("fields: []"), "", general).build(Color.RED).getFields().isEmpty());
    }

    @Test
    void shortensWhatDiscordRefuses() throws Exception {
        EmbedTemplate template = EmbedTemplate.read(yaml("title: T\ndescription: D\nfields:\n  - {name: a, value: X}\n  - {name: b, value: X}\n  - {name: c, value: X}\n"), "", null)
            .map(text -> text.equals("T") || text.equals("D") || text.equals("X") ? "x".repeat(5000) : text);
        net.dv8tion.jda.api.EmbedBuilder embed = template.build(Color.RED);
        EmbedTemplate.fit(embed);
        assertEquals(6000, embed.build().getLength());
        assertEquals(256, embed.build().getTitle().length());
    }

    @Test
    void readsOneOrMoreRoles() throws Exception {
        YamlConfiguration config = yaml("a: Support\nb: 'Support, 123'\nc: [Support, 1398241785792167986]\nd: 1398241785792167986\ne: ''\n");
        assertEquals(List.of("Support"), TicketModule.roles(config, "a", List.of("x")));
        assertEquals(List.of("Support", "123"), TicketModule.roles(config, "b", List.of("x")));
        assertEquals(List.of("Support", "1398241785792167986"), TicketModule.roles(config, "c", List.of("x")));
        assertEquals(List.of("1398241785792167986"), TicketModule.roles(config, "d", List.of("x")));
        assertEquals(List.of(), TicketModule.roles(config, "e", List.of("x")));
        assertEquals(List.of("x"), TicketModule.roles(config, "f", List.of("x")));
    }

    @Test
    void readsShortAndLongQuestions() throws Exception {
        List<TicketQuestion> questions = TicketQuestion.read(yaml("questions:\n  - What is wrong with it, and since when did it happen?\n"
            + "  - {question: 'Which version?', label: Version, placeholder: '1.21', required: true, style: short, min-length: 3, max-length: 20}\n  - ''\n"));
        assertEquals(2, questions.size());
        TextInput simple = questions.get(0).input(0);
        assertTrue(simple.getLabel().startsWith("1. What is wrong"));
        assertFalse(simple.isRequired());
        assertEquals(TextInputStyle.PARAGRAPH, simple.getStyle());
        assertEquals(500, simple.getMaxLength());
        TextInput version = questions.get(1).input(1);
        assertEquals("Version", version.getLabel());
        assertEquals("1.21", version.getPlaceHolder());
        assertEquals(TextInputStyle.SHORT, version.getStyle());
        assertEquals(3, version.getMinLength());
        assertTrue(version.isRequired());
        assertTrue(questions.get(1).tooShort("1"));
        assertFalse(questions.get(0).tooShort("1"));
    }

    @Test
    void channelNamesMatchHowDiscordWritesThem() {
        assertEquals("create-ticket", TicketModule.channelName("Create Ticket"));
        assertEquals("create-ticket", TicketModule.channelName("#create-ticket"));
        assertEquals("🎫-tickets", TicketModule.channelName("🎫 Tickets"));
    }

    @Test
    void putsButtonsInRows() {
        List<Button> buttons = new ArrayList<>();
        for (int i = 0; i < 7; i++) buttons.add(Button.primary("b" + i, "B" + i));
        assertEquals(2, TicketModule.rows(buttons, 5).size());
        assertEquals(4, TicketModule.rows(buttons, 2).size());
        assertEquals("<:ticket:1234567890>", TicketModule.emoji("<:ticket:1234567890>").getFormatted());
        assertEquals("🎫", TicketModule.emoji("🎫").getFormatted());
        assertNull(TicketModule.emoji(" "));
    }
}
