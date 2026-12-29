package com.xreatlabs.xdiscordultimate.modules.stats;

import com.xreatlabs.xdiscordultimate.XDiscordUltimate;
import com.xreatlabs.xdiscordultimate.utils.ColorUtils;
import com.xreatlabs.xdiscordultimate.utils.ConfigManager;
import com.xreatlabs.xdiscordultimate.utils.EmbedUtils;
import com.xreatlabs.xdiscordultimate.utils.MessageManager;
import net.dv8tion.jda.api.entities.MessageEmbed;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Server;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.mockito.Mockito;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.UnaryOperator;
import java.util.logging.Logger;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PlayerStatsModuleTest {

    private final UUID uuid = UUID.randomUUID();
    private final YamlConfiguration config = YamlConfiguration.loadConfiguration(new File("src/main/resources/config.yml"));
    private final YamlConfiguration english = YamlConfiguration.loadConfiguration(new File("src/main/resources/lang/messages_en_US.yml"));
    private final Map<String, String> server = new HashMap<>(Map.of("%vault_eco_balance%", "&a1500", "%player_name%", "Steve"));
    private final PlayerStatsModule.PlayerStats stats = new PlayerStatsModule.PlayerStats("Steve", uuid, 1234, 2, 3, 3064,
        new HashMap<>(Map.of("kills", 1234L, "deaths", 2L, "distance-walked", 250_000L, "advancements", -1L)));
    private MockedStatic<Bukkit> bukkit;
    private XDiscordUltimate plugin;

    @BeforeEach
    void createServer() {
        bukkit = Mockito.mockStatic(Bukkit.class);
        bukkit.when(Bukkit::getServer).thenReturn(mock(Server.class));
        bukkit.when(Bukkit::isPrimaryThread).thenReturn(true);
        OfflinePlayer player = mock(OfflinePlayer.class);
        bukkit.when(() -> Bukkit.getOfflinePlayer(uuid)).thenReturn(player);

        plugin = mock(XDiscordUltimate.class);
        ConfigManager settings = mock(ConfigManager.class);
        MessageManager messages = mock(MessageManager.class);
        when(plugin.getLogger()).thenReturn(Logger.getLogger("test"));
        when(plugin.getConfig()).thenReturn(config);
        when(plugin.getConfigManager()).thenReturn(settings);
        when(settings.getFeatureConfig("player-stats")).thenReturn(config.getConfigurationSection("features.player-stats"));
        when(plugin.getEmbedUtils()).thenReturn(new EmbedUtils(plugin));
        when(plugin.getMessageManager()).thenReturn(messages);
        when(messages.colorize(anyString())).thenAnswer(call -> ColorUtils.parse(call.getArgument(0)));
        when(messages.getLocaleString(any(), anyString())).thenAnswer(call -> english.getString(call.getArgument(1)));
        when(messages.getMessage(any(UUID.class), anyString(), anyMap())).thenReturn("");
        when(messages.getMessage(org.mockito.ArgumentMatchers.<UUID>isNull(), anyString(), anyMap())).thenReturn("");
        when(messages.getMessage(any(), anyString(), anyMap(), any())).thenAnswer(call -> {
            String text = call.<UnaryOperator<String>>getArgument(3).apply(english.getString(call.getArgument(1)));
            return ColorUtils.parse(text.replace("%player%", "Steve"));
        });
        when(plugin.isPlaceholderAPIEnabled()).thenReturn(true);
        when(plugin.parsePlaceholders(anyString(), any(OfflinePlayer.class))).thenAnswer(call -> {
            String text = call.getArgument(0);
            for (Map.Entry<String, String> entry : server.entrySet()) text = text.replace(entry.getKey(), entry.getValue());
            return text;
        });
    }

    @AfterEach
    void stopServer() {
        bukkit.close();
    }

    private PlayerStatsModule module(String... settings) {
        for (int i = 0; i < settings.length; i += 2) config.set("features.player-stats." + settings[i], settings[i + 1]);
        PlayerStatsModule module = new PlayerStatsModule(plugin);
        module.loadSettings();
        return module;
    }

    private static String plain(String text) {
        return text.replaceAll("(?i)§[0-9a-fk-orx]", "");
    }

    private static String field(MessageEmbed embed, String name) {
        return embed.getFields().stream().filter(field -> name.equals(field.getName())).map(MessageEmbed.Field::getValue).findFirst().orElse(null);
    }

    @Test
    void showsTheSameAsBeforeWithoutNewSettings() {
        PlayerStatsModule module = module();
        MessageEmbed embed = module.buildStatsEmbed(stats).build();
        assertEquals("📊 Steve's Stats", embed.getTitle());
        assertEquals("https://minotar.net/helm/" + uuid + "/64.png", embed.getThumbnail().getUrl());
        assertEquals(14, embed.getFields().size());
        assertEquals("⚔️ Kills", embed.getFields().get(0).getName());
        assertEquals("1,234", embed.getFields().get(0).getValue());
        assertEquals("2d 3h 4m", field(embed, "⏱️ Playtime"));
        assertEquals("N/A", field(embed, "🏆 Advancements"));
        List<String> lines = module.buildStatsLines(stats, null).stream().map(PlayerStatsModuleTest::plain).collect(Collectors.toList());
        assertEquals("━━━ Steve's Stats ━━━", lines.get(0));
        assertEquals("▸ Kills: 1,234", lines.get(1));
        assertEquals("▸ Distance Walked: 2500.0 m", lines.get(10));
        assertEquals(15, lines.size());
    }

    @Test
    void linesCanComeFromPlaceholderApi() {
        PlayerStatsModule module = module("lines.balance.label", "💰 Balance", "lines.balance.placeholder", "%vault_eco_balance%",
            "lines.balance.format", "$%value%", "lines.kills.placeholder", "%vault_eco_balance%", "lines.Unknown_One.placeholder", "%nope_x%");
        MessageEmbed embed = module.buildStatsEmbed(stats).build();
        assertEquals("$1500", field(embed, "💰 Balance"));
        assertEquals("1500", field(embed, "⚔️ Kills"));
        assertEquals("N/A", field(embed, "Unknown_One"));
        List<String> lines = module.buildStatsLines(stats, null);
        // Minecraft keeps the colors of the other plugin
        assertTrue(lines.contains("§8▸ §7💰 Balance§8: §f$§a1500"), lines.toString());
        assertEquals("$&a1500", module.formatStatValue("balance", stats));
        assertTrue(module.buildCompareLines(stats, stats, null).stream().map(PlayerStatsModuleTest::plain)
            .anyMatch("▸ 💰 Balance: $1500 | $1500"::equals));
    }

    @Test
    void placeholderLinesWorkWithoutPlaceholderApi() {
        when(plugin.isPlaceholderAPIEnabled()).thenReturn(false);
        PlayerStatsModule module = module("lines.balance.placeholder", "%vault_eco_balance%");
        assertEquals("N/A", module.formatStatValue("balance", stats));
        config.set("features.player-stats.hide-empty", true);
        assertNull(field(module().buildStatsEmbed(stats).build(), "balance"));
    }

    @Test
    void aPlaceholderThatShowsItselfStops() {
        PlayerStatsModule module = module("lines.a.placeholder", "%xdiscord_stats_b%", "lines.b.placeholder", "%xdiscord_stats_a%");
        when(plugin.parsePlaceholders(anyString(), any(OfflinePlayer.class))).thenAnswer(call ->
            module.formatStatValue(call.getArgument(0, String.class).contains("_a%") ? "a" : "b", stats));
        assertEquals("N/A", module.formatStatValue("a", stats));
    }

    @Test
    void ordersLinesAndReportsBrokenOnes() throws Exception {
        YamlConfiguration lines = new YamlConfiguration();
        lines.loadFromString("balance: {placeholder: '%x_y%'}\nkills: false\nempty: {label: Empty}\nwrong: {statistic: NOPE}\n"
            + "ore: {statistic: MINE_BLOCK}\nself: {placeholder: '%xdiscord_stats_self%'}\nzombies: {statistic: KILL_ENTITY, entity: ZOMBIE}\n");
        List<String> problems = new ArrayList<>();
        Map<String, StatLine> read = PlayerStatsModule.readLines(lines, List.of("playtime", "Balance", "nope"), problems);
        assertEquals(List.of("playtime", "balance", "kills"), new ArrayList<>(read.keySet()).subList(0, 3));
        assertFalse(read.get("kills").enabled);
        assertTrue(read.get("zombies").isCounted() && read.get("zombies").hasStatistic());
        assertEquals(16, read.size());
        assertEquals(5, problems.size(), problems.toString());
    }

    @Test
    void ownLayoutAndDescription() {
        config.set("features.player-stats.minecraft.layout", List.of("&6%player_name% &7has %kills% kills (#%kills_rank%)", "%balance_label%: %balance%"));
        PlayerStatsModule module = module("lines.balance.label", "Money", "lines.balance.placeholder", "%vault_eco_balance%",
            "embed.description", "**%player%** played %playtime% and has %balance%", "playtime-format", "{h} hours {m} min", "distance-unit", "km");
        config.set("features.player-stats.embed.show-stats", false);
        module.loadSettings();
        assertEquals(List.of("Steve has 1,234 kills (#-)", "Money: 1500"),
            module.buildStatsLines(stats, null).stream().map(PlayerStatsModuleTest::plain).collect(Collectors.toList()));
        MessageEmbed embed = module.buildStatsEmbed(stats).build();
        assertEquals("**Steve** played 51 hours 4 min and has 1500", embed.getDescription());
        assertTrue(embed.getFields().isEmpty());
        assertEquals("2.50 km", module.formatStatValue("distance-walked", stats));
    }
}
