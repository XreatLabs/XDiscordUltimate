package com.xreatlabs.xdiscordultimate.database;

import com.xreatlabs.xdiscordultimate.XDiscordUltimate;
import org.bukkit.configuration.file.YamlConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.File;
import java.net.URI;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Logger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Runs the real SQL. SQLite always runs; MySQL and PostgreSQL run when XDU_TEST_MYSQL or
 * XDU_TEST_POSTGRESQL is set to user:password@host:port/database. Those databases are emptied.
 */
class DatabaseManagerTest {

    private static final String[] TABLES = {"ticket_messages", "tickets", "verified_users", "verification_codes",
        "moderation_logs", "player_stats", "activity_rewards", "schema_versions"};

    @TempDir
    Path dataFolder;

    private final List<DatabaseManager> opened = new ArrayList<>();

    static List<String> databases() {
        List<String> types = new ArrayList<>(List.of("sqlite"));
        if (System.getenv("XDU_TEST_MYSQL") != null) types.add("mysql");
        if (System.getenv("XDU_TEST_POSTGRESQL") != null) types.add("postgresql");
        return types;
    }

    @AfterEach
    void close() {
        opened.forEach(DatabaseManager::close);
    }

    private DatabaseManager open(String type) throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        config.set("database.type", type);
        if (!type.equalsIgnoreCase("sqlite")) {
            URI uri = URI.create("db://" + System.getenv("XDU_TEST_" + type.toUpperCase()));
            String[] user = uri.getUserInfo().split(":", 2);
            config.set("database." + type + ".host", uri.getHost());
            config.set("database." + type + ".port", uri.getPort());
            config.set("database." + type + ".database", uri.getPath().substring(1));
            config.set("database." + type + ".username", user[0]);
            config.set("database." + type + ".password", user[1]);
        }

        XDiscordUltimate plugin = mock(XDiscordUltimate.class);
        when(plugin.getConfig()).thenReturn(config);
        when(plugin.getDataFolder()).thenReturn(dataFolder.toFile());
        when(plugin.getLogger()).thenReturn(Logger.getLogger("test"));

        DatabaseManager database = new DatabaseManager(plugin);
        database.initialize();
        opened.add(database);
        return database;
    }

    private DatabaseManager openEmpty(String type) throws Exception {
        DatabaseManager database = open(type);
        if (!type.equals("sqlite")) {
            try (Connection conn = database.getConnection(); Statement stmt = conn.createStatement()) {
                for (String table : TABLES) stmt.execute("DROP TABLE IF EXISTS " + table);
            }
            database.close();
            database = open(type);
        }
        return database;
    }

    private static Object query(DatabaseManager database, String sql) throws Exception {
        try (Connection conn = database.getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            return rs.next() ? rs.getObject(1) : null;
        }
    }

    private static int count(DatabaseManager database, String sql) throws Exception {
        return ((Number) query(database, sql)).intValue();
    }

    @ParameterizedTest
    @MethodSource("databases")
    void startsTwiceOnTheSameDatabase(String type) throws Exception {
        openEmpty(type);
        DatabaseManager second = open(type);
        assertEquals(3, count(second, "SELECT version_value FROM schema_versions"));
    }

    @ParameterizedTest
    @MethodSource("databases")
    void savesModerationLogsAndReports(String type) throws Exception {
        DatabaseManager database = openEmpty(type);
        UUID reporter = UUID.randomUUID();
        UUID target = UUID.randomUUID();

        database.logModerationAction("CHAT_FILTER", target, null, "reason", null).get();
        assertFalse(database.hasRecentReport(reporter, 5).get());
        assertTrue(database.createReport(reporter, target, "griefing").get() > 0);
        assertTrue(database.hasRecentReport(reporter, 5).get());
        assertEquals(2, count(database, "SELECT COUNT(*) FROM moderation_logs WHERE target_uuid = '" + target + "'"));
    }

    @ParameterizedTest
    @MethodSource("databases")
    void savesTicketsForUnlinkedPlayersWithMessages(String type) throws Exception {
        DatabaseManager database = openEmpty(type);
        UUID player = UUID.randomUUID();

        int ticket = database.createTicket(player, "Help").get();
        assertTrue(ticket > 0);
        assertTrue(database.addTicketMessage(ticket, null, "DISCORD", "Steve: hello").get());
        assertEquals("Steve: hello", query(database, "SELECT message FROM ticket_messages"));

        assertTrue(database.updateTicketChannel(ticket, "123").get());
        assertEquals(ticket, database.getOpenTicketByChannel("123").get().id);
        assertEquals(1, database.getOpenTicketsCount(player).get());
        assertTrue(database.closeTicket(ticket).get());
        assertEquals(0, database.getOpenTicketsCount(player).get());
    }

    @ParameterizedTest
    @MethodSource("databases")
    void countsTicketsPerStaffMember(String type) throws Exception {
        DatabaseManager database = openEmpty(type);
        UUID player = UUID.randomUUID();
        int first = database.createTicket(player, "a").get();
        int second = database.createTicket(player, "b").get();
        int third = database.createTicket(player, "c").get();
        assertTrue(database.closeTicket(first, "9", 60).get());
        assertTrue(database.closeTicket(second, "9", -1).get());
        assertTrue(database.closeTicket(third, "8", -1).get());
        assertTrue(database.rateTicket(first, 4).get());

        for (int days : new int[]{0, 7}) {
            java.util.List<DatabaseManager.TicketStaffStats> stats = database.getTicketStaffStats(days).get();
            assertEquals(2, stats.size());
            assertEquals("9", stats.get(0).discordId);
            assertEquals(2, stats.get(0).tickets);
            assertEquals(4, stats.get(0).rating);
            assertEquals(60, stats.get(0).firstResponseSeconds);
            assertEquals(-1, stats.get(1).firstResponseSeconds);
        }

        assertTrue(database.reopenTicket(first).get());
        assertEquals(1, database.getOpenTicketsCount(player).get());
        assertEquals(1, database.getTicketStaffStats(0).get().get(0).tickets);

        database.saveTicketMessages(second, java.util.List.of("one", "two")).get();
        database.saveTicketMessages(second, java.util.List.of("three")).get();
        assertEquals(1, count(database, "SELECT COUNT(*) FROM ticket_messages"));
    }

    @ParameterizedTest
    @MethodSource("databases")
    void updatingOneStatKeepsTheOthers(String type) throws Exception {
        DatabaseManager database = openEmpty(type);
        UUID player = UUID.randomUUID();

        database.updatePlayerStats(player, "joins", 1).get();
        database.updatePlayerStats(player, "messages_sent", 5).get();
        database.updatePlayerStats(player, "messages_sent", 2).get();
        database.updateLastSeen(player).get();

        assertEquals(1, count(database, "SELECT joins FROM player_stats"));
        assertEquals(7, count(database, "SELECT messages_sent FROM player_stats"));
        assertNotNull(query(database, "SELECT last_seen FROM player_stats"));
        assertEquals(1, count(database, "SELECT COUNT(*) FROM player_stats"));
        assertThrows(IllegalArgumentException.class, () -> database.updatePlayerStats(player, "last_seen", 1));
    }

    @ParameterizedTest
    @MethodSource("databases")
    void relinkingReplacesOldLinksOnBothSides(String type) throws Exception {
        DatabaseManager database = openEmpty(type);
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();

        assertTrue(database.linkAccount(first, "111", "First", "first").get());
        assertTrue(database.linkAccount(second, "222", "Second", "second").get());
        // The second player takes over the first player's Discord account
        java.util.Map<UUID, String> ended = new java.util.HashMap<>();
        assertTrue(database.linkAccount(second, "111", "Second", "first", ended::put).get());
        assertEquals(java.util.Map.of(first, "111", second, "222"), ended);
        ended.clear();
        // Linking the same accounts again ends nothing
        assertTrue(database.linkAccount(second, "111", "Second", "first", ended::put).get());
        assertTrue(ended.isEmpty());

        assertEquals(second, database.getMinecraftUuid("111").get());
        assertNull(database.getDiscordId(first).get());
        assertNull(database.getMinecraftUuid("222").get());

        database.createTicket(second, "open ticket").get();
        assertTrue(database.unlinkAccount(second).get());
    }

    @ParameterizedTest
    @MethodSource("databases")
    void readsLinkedAccountInfo(String type) throws Exception {
        DatabaseManager database = openEmpty(type);
        database.linkAccount(UUID.randomUUID(), "111", "Steve", "steve").get();

        DatabaseManager.LinkedAccountInfo info = database.getLinkedAccountInfoSync("111");
        assertNotNull(info);
        assertEquals("Steve", info.getMinecraftName());
        long age = Math.abs(System.currentTimeMillis() - info.getLinkedAt().getTime());
        assertTrue(age < 60_000, "linked " + age + "ms ago");
    }

    @ParameterizedTest
    @MethodSource("databases")
    void storesOneVerificationCodePerUser(String type) throws Exception {
        DatabaseManager database = openEmpty(type);
        String longName = "a_discord_name_with_thirty_chars";

        database.storeVerificationCode("111", "ABC123", longName, 5);
        database.storeVerificationCode("111", "XYZ789", longName, 5);

        assertNull(database.getVerificationCode("ABC123"));
        assertEquals("111", database.getVerificationCode("XYZ789").getDiscordId());
    }

    @Test
    void upgradesADatabaseFromVersion130() throws Exception {
        UUID player = UUID.randomUUID();
        File file = dataFolder.resolve("data.db").toFile();
        try (Connection conn = DriverManager.getConnection("jdbc:sqlite:" + file);
             Statement stmt = conn.createStatement()) {
            stmt.execute("CREATE TABLE schema_versions (version_key VARCHAR(64) PRIMARY KEY, version_value INT NOT NULL DEFAULT 0, applied_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
            stmt.execute("INSERT INTO schema_versions (version_key, version_value) VALUES ('schema_version', 1)");
            stmt.execute("CREATE TABLE verified_users (minecraft_uuid VARCHAR(36) PRIMARY KEY, discord_id VARCHAR(20) NOT NULL UNIQUE, verified_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, minecraft_name VARCHAR(16), discord_name VARCHAR(32))");
            stmt.execute("CREATE TABLE tickets (id INTEGER PRIMARY KEY AUTOINCREMENT, minecraft_uuid VARCHAR(36) NOT NULL, discord_channel_id VARCHAR(20), status VARCHAR(20) DEFAULT 'OPEN', created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, closed_at TIMESTAMP NULL, subject TEXT, FOREIGN KEY (minecraft_uuid) REFERENCES verified_users(minecraft_uuid))");
            stmt.execute("CREATE TABLE ticket_messages (id INTEGER PRIMARY KEY AUTOINCREMENT, ticket_id INTEGER NOT NULL, sender_uuid VARCHAR(36), sender_type VARCHAR(10), sent_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP, FOREIGN KEY (ticket_id) REFERENCES tickets(id))");
            stmt.execute("CREATE TABLE moderation_logs (id INTEGER PRIMARY KEY AUTOINCREMENT, action_type VARCHAR(20) NOT NULL, moderator_uuid VARCHAR(36), reason TEXT, timestamp TIMESTAMP DEFAULT CURRENT_TIMESTAMP, expires_at TIMESTAMP NULL, active BOOLEAN DEFAULT TRUE)");
            stmt.execute("CREATE TABLE player_stats (minecraft_uuid VARCHAR(36) PRIMARY KEY, joins INTEGER DEFAULT 0, messages_sent INTEGER DEFAULT 0, deaths INTEGER DEFAULT 0, playtime_minutes INTEGER DEFAULT 0, last_seen TIMESTAMP DEFAULT CURRENT_TIMESTAMP, first_join TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");
            stmt.execute("INSERT INTO verified_users (minecraft_uuid, discord_id, minecraft_name) VALUES ('" + player + "', '111', 'Steve')");
            stmt.execute("INSERT INTO player_stats (minecraft_uuid, playtime_minutes, last_seen) VALUES ('" + player + "', 90, 3500000000)");
        }

        DatabaseManager database = open("sqlite");

        assertEquals("111", database.getDiscordId(player).get());
        assertEquals(90, count(database, "SELECT playtime_minutes FROM player_stats"));
        assertNull(query(database, "SELECT last_seen FROM player_stats"));
        assertTrue(database.createReport(player, player, "test").get() > 0);
        assertTrue(database.addTicketMessage(database.createTicket(player, "x").get(), null, "DISCORD", "hi").get());
        assertEquals(3, count(database, "SELECT version_value FROM schema_versions"));
    }

    @Test
    void acceptsAnySpellingOfTheDatabaseType() throws Exception {
        assertNotNull(open("SQLite"));
    }

    @Test
    void onlyLocalDatabasesSendTheKeyByDefault() {
        assertTrue(DatabaseManager.isLocalHost("localhost") && DatabaseManager.isLocalHost("127.0.0.1"));
        assertFalse(DatabaseManager.isLocalHost("db.example.com"));
    }

    @Test
    void upgradesAMySqlDatabaseFromVersion130() throws Exception {
        org.junit.jupiter.api.Assumptions.assumeTrue(System.getenv("XDU_TEST_MYSQL") != null);
        UUID player = UUID.randomUUID();
        DatabaseManager old = openEmpty("mysql");
        try (Connection conn = old.getConnection(); Statement stmt = conn.createStatement()) {
            stmt.execute("ALTER TABLE verified_users MODIFY minecraft_name VARCHAR(16), MODIFY discord_name VARCHAR(32)");
            stmt.execute("ALTER TABLE verification_codes MODIFY code VARCHAR(10) NOT NULL, MODIFY username VARCHAR(16)");
            stmt.execute("ALTER TABLE tickets ADD FOREIGN KEY (minecraft_uuid) REFERENCES verified_users(minecraft_uuid)");
            stmt.execute("UPDATE schema_versions SET version_value = 1");
        }
        assertTrue(old.linkAccount(player, "111", "Steve", "steve").get());
        assertTrue(old.createTicket(player, "Help").get() > 0);
        assertThrows(Exception.class, () -> old.linkAccount(player, "222", "Steve", "steve").get());
        old.close();

        DatabaseManager database = open("mysql");
        String longName = "a_discord_name_with_more_than_thirty_two_chars";
        assertTrue(database.linkAccount(player, "222", "Steve", longName).get());
        database.storeVerificationCode("222", "ABCDEF123456", longName, 5);
        assertEquals("222", database.getVerificationCode("ABCDEF123456").getDiscordId());
        assertEquals(1, database.getOpenTicketsCount(player).get());
    }
}
