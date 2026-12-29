package com.xreatlabs.xdiscordultimate.database;

import com.xreatlabs.xdiscordultimate.XDiscordUltimate;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.bukkit.configuration.ConfigurationSection;

import java.io.File;
import java.sql.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

public class DatabaseManager {

    private final XDiscordUltimate plugin;
    private HikariDataSource dataSource;
    private final LinkCache links = new LinkCache();
    private final Dialect dialect;
    private static final int CURRENT_SCHEMA_VERSION = 3;

    private static final Set<String> COUNTER_COLUMNS = Set.of("joins", "messages_sent", "deaths", "playtime_minutes");

    private enum Dialect {
        SQLITE("SQLite", "INTEGER PRIMARY KEY AUTOINCREMENT"),
        MYSQL("MySQL", "INTEGER PRIMARY KEY AUTO_INCREMENT"),
        POSTGRESQL("PostgreSQL", "SERIAL PRIMARY KEY");

        final String displayName;
        final String idColumn;

        Dialect(String displayName, String idColumn) {
            this.displayName = displayName;
            this.idColumn = idColumn;
        }

        static Dialect fromConfig(String type) {
            switch (type == null ? "" : type.trim().toLowerCase(Locale.ROOT)) {
                case "mysql":
                case "mariadb":
                    return MYSQL;
                case "postgresql":
                case "postgres":
                    return POSTGRESQL;
                default:
                    return SQLITE;
            }
        }
    }
    private static final String SCHEMA_VERSION_KEY = "schema_version";

    public DatabaseManager(XDiscordUltimate plugin) {
        this.plugin = plugin;
        String type = plugin.getConfig().getString("database.type", "sqlite");
        this.dialect = Dialect.fromConfig(type);
        if (dialect == Dialect.SQLITE && !"sqlite".equalsIgnoreCase(type)) {
            plugin.getLogger().warning("Unknown database.type '" + type + "', using SQLite.");
        }
    }
    
    public void initialize() throws SQLException {
        HikariConfig config = new HikariConfig();
        
        switch (dialect) {
            case MYSQL:
                setupMySQL(config);
                break;
            case POSTGRESQL:
                setupPostgreSQL(config);
                break;
            default:
                setupSQLite(config);
                break;
        }
        
        // Common pool settings
        config.setMaximumPoolSize(10);
        config.setMinimumIdle(2);
        config.setIdleTimeout(600000);
        config.setConnectionTimeout(30000);
        config.setLeakDetectionThreshold(60000);

        // Connection validation
        config.setConnectionTestQuery("SELECT 1");
        config.setValidationTimeout(3000);

        dataSource = new HikariDataSource(config);

        try (Connection conn = getConnection()) {
            createSchemaVersionTable(conn);
            createTables(conn);
            runMigrations(conn);
        }
        refreshLinks();

        plugin.getLogger().info("Database initialized successfully using " + dialect.displayName);
    }
    
    private void setupSQLite(HikariConfig config) {
        File dataFolder = plugin.getDataFolder();
        if (!dataFolder.exists()) {
            dataFolder.mkdirs();
        }
        
        String fileName = plugin.getConfig().getString("database.sqlite.file", "data.db");
        File dbFile = new File(dataFolder, fileName);
        
        config.setJdbcUrl("jdbc:sqlite:" + dbFile.getAbsolutePath());
        config.setDriverClassName("org.sqlite.JDBC");
    }
    
    private ConfigurationSection connectionSettings(String path) {
        ConfigurationSection section = plugin.getConfig().getConfigurationSection(path);
        return section != null ? section : new org.bukkit.configuration.MemoryConfiguration();
    }

    private void setupMySQL(HikariConfig config) {
        ConfigurationSection mysql = connectionSettings("database.mysql");
        
        String host = mysql.getString("host", "localhost");
        int port = mysql.getInt("port", 3306);
        String database = mysql.getString("database", "xdiscord");
        String username = mysql.getString("username", "root");
        String password = mysql.getString("password", "");
        boolean ssl = mysql.getBoolean("ssl", false);
        // MySQL 8 accounts need this to log in without SSL. Someone between the two servers could use it
        // to read the password, so on other machines it has to be allowed on purpose.
        boolean allowKeyRetrieval = !ssl && mysql.getBoolean("allow-public-key-retrieval", isLocalHost(host));
        
        config.setJdbcUrl("jdbc:mysql://" + host + ":" + port + "/" + database + 
                         "?useSSL=" + ssl + "&autoReconnect=true" +
                         "&allowPublicKeyRetrieval=" + allowKeyRetrieval);
        config.setUsername(username);
        config.setPassword(password);
        config.setDriverClassName("com.mysql.cj.jdbc.Driver");
        
        // MySQL specific settings
        config.addDataSourceProperty("cachePrepStmts", "true");
        config.addDataSourceProperty("prepStmtCacheSize", "250");
        config.addDataSourceProperty("prepStmtCacheSqlLimit", "2048");
        config.addDataSourceProperty("useServerPrepStmts", "true");
    }
    
    static boolean isLocalHost(String host) {
        return host.equalsIgnoreCase("localhost") || host.startsWith("127.") || host.equals("::1") || host.equals("[::1]");
    }

    private void setupPostgreSQL(HikariConfig config) {
        // Configs from before 1.3.1 have no postgresql section
        ConfigurationSection postgres = connectionSettings("database.postgresql");

        String host = postgres.getString("host", "localhost");
        int port = postgres.getInt("port", 5432);
        String database = postgres.getString("database", "xdiscord");
        String username = postgres.getString("username", "postgres");
        String password = postgres.getString("password", "");

        config.setJdbcUrl("jdbc:postgresql://" + host + ":" + port + "/" + database);
        config.setUsername(username);
        config.setPassword(password);
        config.setDriverClassName("org.postgresql.Driver");
    }

    private void createSchemaVersionTable(Connection conn) throws SQLException {
        try (Statement stmt = conn.createStatement()) {
            stmt.execute("CREATE TABLE IF NOT EXISTS schema_versions (" +
                "version_key VARCHAR(64) PRIMARY KEY," +
                "version_value INT NOT NULL DEFAULT 0," +
                "applied_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP" +
                ")");
        }
    }

    /**
     * Get the stored schema version, or -1 when none is stored yet.
     */
    private int getSchemaVersion(Connection conn) throws SQLException {
        try (Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery("SELECT version_value FROM schema_versions WHERE version_key = '" + SCHEMA_VERSION_KEY + "'")) {
            return rs.next() ? rs.getInt("version_value") : -1;
        }
    }

    private void setSchemaVersion(Connection conn, int version) throws SQLException {
        try (Statement stmt = conn.createStatement()) {
            int updated = stmt.executeUpdate("UPDATE schema_versions SET version_value = " + version +
                ", applied_at = CURRENT_TIMESTAMP WHERE version_key = '" + SCHEMA_VERSION_KEY + "'");
            if (updated == 0) {
                stmt.executeUpdate("INSERT INTO schema_versions (version_key, version_value) " +
                    "VALUES ('" + SCHEMA_VERSION_KEY + "', " + version + ")");
            }
        }
    }

    private void runMigrations(Connection conn) throws SQLException {
        int currentVersion = getSchemaVersion(conn);
        if (currentVersion >= CURRENT_SCHEMA_VERSION) {
            plugin.getLogger().info("Database schema is up to date (version " + currentVersion + ")");
            return;
        }

        if (currentVersion < 2) {
            migrateToVersion2(conn);
        }
        if (currentVersion < 3) {
            // 1.4.0: ticket staff stats
            addColumnIfMissing(conn, "tickets", "handled_by", "VARCHAR(20)");
            addColumnIfMissing(conn, "tickets", "first_response_seconds", "INTEGER");
            addColumnIfMissing(conn, "tickets", "rating", "INTEGER");
        }
        setSchemaVersion(conn, CURRENT_SCHEMA_VERSION);
        plugin.getLogger().info("Database schema updated to version " + CURRENT_SCHEMA_VERSION);
    }

    /**
     * 1.3.1: columns the plugin always wrote to but never created, so moderation logs, reports
     * and ticket messages could not be saved.
     */
    private void migrateToVersion2(Connection conn) throws SQLException {
        addColumnIfMissing(conn, "moderation_logs", "target_uuid", "VARCHAR(36)");
        addColumnIfMissing(conn, "ticket_messages", "message", "TEXT");

        // SQLite neither limits text length nor enforces foreign keys here
        if (dialect != Dialect.SQLITE) {
            widenColumn(conn, "verified_users", "minecraft_name", "VARCHAR(64)", "");
            widenColumn(conn, "verified_users", "discord_name", "VARCHAR(64)", "");
            widenColumn(conn, "verification_codes", "code", "VARCHAR(64)", " NOT NULL");
            widenColumn(conn, "verification_codes", "username", "VARCHAR(64)", "");
            dropTicketPlayerKey(conn);
        }

        if (dialect == Dialect.SQLITE) {
            // Older versions summed up Unix times in this column, so those values mean nothing
            try (Statement stmt = conn.createStatement()) {
                stmt.executeUpdate("UPDATE player_stats SET last_seen = NULL WHERE typeof(last_seen) = 'integer'");
            }
        }
    }

    private void widenColumn(Connection conn, String table, String column, String type, String constraint) throws SQLException {
        try (Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("ALTER TABLE " + table + (dialect == Dialect.MYSQL
                ? " MODIFY " + column + " " + type + constraint
                : " ALTER COLUMN " + column + " TYPE " + type));
        }
    }

    /**
     * 1.3.0 tied tickets to linked accounts, so players with tickets could not unlink or link again.
     */
    private void dropTicketPlayerKey(Connection conn) throws SQLException {
        Set<String> keys = new HashSet<>();
        try (ResultSet rs = conn.getMetaData().getImportedKeys(conn.getCatalog(), conn.getSchema(), "tickets")) {
            while (rs.next()) {
                if ("verified_users".equalsIgnoreCase(rs.getString("PKTABLE_NAME"))) keys.add(rs.getString("FK_NAME"));
            }
        }
        try (Statement stmt = conn.createStatement()) {
            for (String key : keys) {
                stmt.executeUpdate("ALTER TABLE tickets DROP " + (dialect == Dialect.MYSQL ? "FOREIGN KEY " : "CONSTRAINT ") + key);
            }
        }
    }

    private void addColumnIfMissing(Connection conn, String table, String column, String definition) throws SQLException {
        try (Statement stmt = conn.createStatement()) {
            try (ResultSet rs = stmt.executeQuery("SELECT * FROM " + table + " WHERE 1 = 0")) {
                ResultSetMetaData columns = rs.getMetaData();
                for (int i = 1; i <= columns.getColumnCount(); i++) {
                    if (columns.getColumnName(i).equalsIgnoreCase(column)) return;
                }
            }
            stmt.executeUpdate("ALTER TABLE " + table + " ADD COLUMN " + column + " " + definition);
            plugin.getLogger().info("Added missing database column " + table + "." + column);
        }
    }

    private void createIndex(Connection conn, String name, String table, String column) throws SQLException {
        String ifNotExists = "IF NOT EXISTS ";
        if (dialect == Dialect.MYSQL) {
            // MySQL has no IF NOT EXISTS for indexes
            try (ResultSet rs = conn.getMetaData().getIndexInfo(conn.getCatalog(), null, table, false, false)) {
                while (rs.next()) {
                    if (name.equalsIgnoreCase(rs.getString("INDEX_NAME"))) return;
                }
            }
            ifNotExists = "";
        }
        try (Statement stmt = conn.createStatement()) {
            stmt.execute("CREATE INDEX " + ifNotExists + name + " ON " + table + "(" + column + ")");
        }
    }

    private void createTables(Connection conn) throws SQLException {
        // Verified users table
        String verifiedUsers = "CREATE TABLE IF NOT EXISTS verified_users (" +
            "minecraft_uuid VARCHAR(36) PRIMARY KEY," +
            "discord_id VARCHAR(20) NOT NULL UNIQUE," +
            "verified_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
            "minecraft_name VARCHAR(64)," +
            "discord_name VARCHAR(64)" +
            ")";
        
        // Verification codes table
        String verificationCodes = "CREATE TABLE IF NOT EXISTS verification_codes (" +
            "discord_id VARCHAR(20) PRIMARY KEY," +
            "code VARCHAR(64) NOT NULL UNIQUE," +
            "username VARCHAR(64)," +
            "created_at BIGINT NOT NULL," +
            "expires_at BIGINT NOT NULL" +
            ")";
        
        // Support tickets table
        String tickets = "CREATE TABLE IF NOT EXISTS tickets (" +
            "id " + dialect.idColumn + "," +
            "minecraft_uuid VARCHAR(36) NOT NULL," +
            "discord_channel_id VARCHAR(20)," +
            "status VARCHAR(20) DEFAULT 'OPEN'," +
            "created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
            "closed_at TIMESTAMP NULL," +
            "subject TEXT" +
            ")";
        
        String ticketMessages = "CREATE TABLE IF NOT EXISTS ticket_messages (" +
            "id " + dialect.idColumn + "," +
            "ticket_id INTEGER NOT NULL," +
            "sender_uuid VARCHAR(36)," +
            "sender_type VARCHAR(10)," +
            "message TEXT," +
            "sent_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
            "FOREIGN KEY (ticket_id) REFERENCES tickets(id)" +
            ")";
        
        String moderationLogs = "CREATE TABLE IF NOT EXISTS moderation_logs (" +
            "id " + dialect.idColumn + "," +
            "action_type VARCHAR(20) NOT NULL," +
            "target_uuid VARCHAR(36)," +
            "moderator_uuid VARCHAR(36)," +
            "reason TEXT," +
            "timestamp TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
            "expires_at TIMESTAMP NULL," +
            "active BOOLEAN DEFAULT TRUE" +
            ")";
        
        // Player statistics table
        String playerStats = "CREATE TABLE IF NOT EXISTS player_stats (" +
            "minecraft_uuid VARCHAR(36) PRIMARY KEY," +
            "joins INTEGER DEFAULT 0," +
            "messages_sent INTEGER DEFAULT 0," +
            "deaths INTEGER DEFAULT 0," +
            "playtime_minutes INTEGER DEFAULT 0," +
            "last_seen TIMESTAMP NULL DEFAULT CURRENT_TIMESTAMP," +
            "first_join TIMESTAMP DEFAULT CURRENT_TIMESTAMP" +
            ")";
        
        // Discord activity rewards table
        String activityRewards = "CREATE TABLE IF NOT EXISTS activity_rewards (" +
            "id " + dialect.idColumn + "," +
            "discord_id VARCHAR(20) NOT NULL," +
            "reward_type VARCHAR(50)," +
            "reward_data TEXT," +
            "claimed BOOLEAN DEFAULT FALSE," +
            "created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP," +
            "claimed_at TIMESTAMP NULL" +
            ")";
        
        try (Statement stmt = conn.createStatement()) {
            stmt.execute(verifiedUsers);
            stmt.execute(verificationCodes);
            stmt.execute(tickets);
            stmt.execute(ticketMessages);
            stmt.execute(moderationLogs);
            stmt.execute(playerStats);
            stmt.execute(activityRewards);
        }

        createIndex(conn, "idx_discord_id", "verified_users", "discord_id");
        createIndex(conn, "idx_verification_code", "verification_codes", "code");
        createIndex(conn, "idx_verification_expires", "verification_codes", "expires_at");
        createIndex(conn, "idx_ticket_status", "tickets", "status");
        createIndex(conn, "idx_mod_moderator", "moderation_logs", "moderator_uuid");
        createIndex(conn, "idx_mod_active", "moderation_logs", "active");
    }

    public Connection getConnection() throws SQLException {
        if (dataSource == null) {
            throw new SQLException("Database not initialized!");
        }
        return dataSource.getConnection();
    }
    
    public <T> CompletableFuture<T> executeAsync(DatabaseOperation<T> operation) {
        return CompletableFuture.supplyAsync(() -> {
            try {
                return operation.execute();
            } catch (SQLException e) {
                plugin.getLogger().log(Level.SEVERE, "Database operation failed", e);
                throw new RuntimeException(e);
            }
        });
    }
    
    /** Linked accounts held in memory. Use this on the server thread. */
    public LinkCache links() {
        return links;
    }

    /**
     * Load all links again. Another server may use the same database, so this also runs regularly.
     */
    public void refreshLinks() throws SQLException {
        long version = links.version();
        Map<UUID, String> loaded = new HashMap<>();
        try (Connection conn = getConnection();
             PreparedStatement stmt = conn.prepareStatement("SELECT minecraft_uuid, discord_id FROM verified_users");
             ResultSet rs = stmt.executeQuery()) {
            while (rs.next()) {
                loaded.put(UUID.fromString(rs.getString("minecraft_uuid")), rs.getString("discord_id"));
            }
        }
        links.replace(loaded, version);
    }

    /** Read one player's link from the database and remember it. Not for the server thread. */
    public String refreshLink(UUID minecraftUuid) throws SQLException {
        long version = links.version();
        String discordId = null;
        try (Connection conn = getConnection();
             PreparedStatement stmt = conn.prepareStatement(
                 "SELECT discord_id FROM verified_users WHERE minecraft_uuid = ?")) {
            stmt.setString(1, minecraftUuid.toString());
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) discordId = rs.getString("discord_id");
            }
        }
        links.refresh(minecraftUuid, discordId, version);
        return links.discordId(minecraftUuid);
    }

    public CompletableFuture<Boolean> linkAccount(UUID minecraftUuid, String discordId,
                                                  String minecraftName, String discordName) {
        return linkAccount(minecraftUuid, discordId, minecraftName, discordName, (player, discord) -> { });
    }

    /**
     * @param displaced called for every other link that ended, because one of its accounts is now linked to another one
     */
    public CompletableFuture<Boolean> linkAccount(UUID minecraftUuid, String discordId, String minecraftName,
                                                  String discordName, java.util.function.BiConsumer<UUID, String> displaced) {
        return executeAsync(() -> {
            Map<UUID, String> old = new java.util.LinkedHashMap<>();
            // Either account may already be linked to someone else, so remove both old links first
            try (Connection conn = getConnection()) {
                conn.setAutoCommit(false);
                try (PreparedStatement select = conn.prepareStatement(
                         "SELECT minecraft_uuid, discord_id FROM verified_users WHERE minecraft_uuid = ? OR discord_id = ?");
                     PreparedStatement delete = conn.prepareStatement(
                         "DELETE FROM verified_users WHERE minecraft_uuid = ? OR discord_id = ?");
                     PreparedStatement insert = conn.prepareStatement(
                         "INSERT INTO verified_users (minecraft_uuid, discord_id, minecraft_name, discord_name) " +
                         "VALUES (?, ?, ?, ?)")) {

                    select.setString(1, minecraftUuid.toString());
                    select.setString(2, discordId);
                    try (ResultSet rs = select.executeQuery()) {
                        while (rs.next()) {
                            UUID player = UUID.fromString(rs.getString(1));
                            if (!player.equals(minecraftUuid) || !discordId.equals(rs.getString(2))) old.put(player, rs.getString(2));
                        }
                    }

                    delete.setString(1, minecraftUuid.toString());
                    delete.setString(2, discordId);
                    delete.executeUpdate();

                    insert.setString(1, minecraftUuid.toString());
                    insert.setString(2, discordId);
                    insert.setString(3, minecraftName);
                    insert.setString(4, discordName);
                    boolean linked = insert.executeUpdate() > 0;

                    conn.commit();
                    links.link(minecraftUuid, discordId);
                    old.forEach(displaced);
                    return linked;
                } catch (SQLException e) {
                    conn.rollback();
                    throw e;
                } finally {
                    conn.setAutoCommit(true);
                }
            }
        });
    }
    
    public CompletableFuture<String> getDiscordId(UUID minecraftUuid) {
        return executeAsync(() -> {
            String sql = "SELECT discord_id FROM verified_users WHERE minecraft_uuid = ?";
            
            try (Connection conn = getConnection();
                 PreparedStatement stmt = conn.prepareStatement(sql)) {
                
                stmt.setString(1, minecraftUuid.toString());
                
                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        return rs.getString("discord_id");
                    }
                }
            }
            return null;
        });
    }
    
    public CompletableFuture<UUID> getMinecraftUuid(String discordId) {
        return executeAsync(() -> {
            String sql = "SELECT minecraft_uuid FROM verified_users WHERE discord_id = ?";
            
            try (Connection conn = getConnection();
                 PreparedStatement stmt = conn.prepareStatement(sql)) {
                
                stmt.setString(1, discordId);
                
                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        return UUID.fromString(rs.getString("minecraft_uuid"));
                    }
                }
            }
            return null;
        });
    }
    
    /**
     * Get Minecraft UUID from Discord ID (synchronous version for use in async contexts)
     */
    public UUID getMinecraftUuidSync(String discordId) {
        String sql = "SELECT minecraft_uuid FROM verified_users WHERE discord_id = ?";

        try (Connection conn = getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, discordId);

            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return UUID.fromString(rs.getString("minecraft_uuid"));
                }
            }
        } catch (SQLException e) {
            plugin.getLogger().warning("Database error in getMinecraftUuidSync: " + e.getMessage());
        }
        return null;
    }

    /**
     * Get Discord ID from Minecraft UUID (synchronous version for use in async contexts)
     */
    public String getDiscordIdSync(UUID minecraftUuid) {
        String sql = "SELECT discord_id FROM verified_users WHERE minecraft_uuid = ?";

        try (Connection conn = getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, minecraftUuid.toString());

            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getString("discord_id");
                }
            }
        } catch (SQLException e) {
            plugin.getLogger().warning("Database error in getDiscordIdSync: " + e.getMessage());
        }
        return null;
    }

    /**
     * Check if a Discord user is linked to a Minecraft account (synchronous version)
     */
    public boolean isDiscordLinkedSync(String discordId) {
        return getMinecraftUuidSync(discordId) != null;
    }
    
    /**
     * Get Minecraft UUID from Discord ID (for economy module)
     */
    public CompletableFuture<UUID> getMinecraftUUID(String discordId) {
        return getMinecraftUuid(discordId);
    }
    
    /**
     * Check if a Discord user is linked to a Minecraft account
     */
    public CompletableFuture<Boolean> isDiscordLinked(String discordId) {
        return executeAsync(() -> {
            String sql = "SELECT 1 FROM verified_users WHERE discord_id = ?";

            try (Connection conn = getConnection();
                 PreparedStatement stmt = conn.prepareStatement(sql)) {

                stmt.setString(1, discordId);

                try (ResultSet rs = stmt.executeQuery()) {
                    return rs.next();
                }
            }
        });
    }

    /**
     * Fetch the linked account info (minecraft name, discord name, verified_at) for a Discord user.
     * Returns null if the Discord user is not linked.
     */
    public LinkedAccountInfo getLinkedAccountInfoSync(String discordId) {
        String sql = "SELECT minecraft_uuid, minecraft_name, discord_name, verified_at FROM verified_users WHERE discord_id = ?";

        try (Connection conn = getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {

            stmt.setString(1, discordId);

            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) {
                    String uuidStr = rs.getString("minecraft_uuid");
                    UUID minecraftUuid = null;
                    try {
                        if (uuidStr != null) minecraftUuid = UUID.fromString(uuidStr);
                    } catch (IllegalArgumentException ignored) {
                    }
                    return new LinkedAccountInfo(
                        discordId,
                        rs.getString("discord_name"),
                        rs.getString("minecraft_name"),
                        minecraftUuid,
                        rs.getTimestamp("verified_at")
                    );
                }
            }
        } catch (SQLException e) {
            plugin.getLogger().warning("Database error in getLinkedAccountInfoSync: " + e.getMessage());
        }
        return null;
    }

    /**
     * Immutable snapshot of a linked Discord/Minecraft account, used for verification embeds.
     */
    public static class LinkedAccountInfo {
        private final String discordId;
        private final String discordName;
        private final String minecraftName;
        private final UUID minecraftUuid;
        private final Timestamp linkedAt;

        public LinkedAccountInfo(String discordId, String discordName, String minecraftName,
                                 UUID minecraftUuid, Timestamp linkedAt) {
            this.discordId = discordId;
            this.discordName = discordName;
            this.minecraftName = minecraftName;
            this.minecraftUuid = minecraftUuid;
            this.linkedAt = linkedAt;
        }

        public String getDiscordId() { return discordId; }
        public String getDiscordName() { return discordName; }
        public String getMinecraftName() { return minecraftName; }
        public UUID getMinecraftUuid() { return minecraftUuid; }
        public Timestamp getLinkedAt() { return linkedAt; }
    }
    
    /**
     * Create a support ticket
     */
    public CompletableFuture<Integer> createTicket(UUID playerUuid, String subject) {
        return executeAsync(() -> {
            String sql = "INSERT INTO tickets (minecraft_uuid, subject) VALUES (?, ?)";
            
            try (Connection conn = getConnection();
                 PreparedStatement stmt = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                
                stmt.setString(1, playerUuid.toString());
                stmt.setString(2, subject);
                
                stmt.executeUpdate();
                
                try (ResultSet rs = stmt.getGeneratedKeys()) {
                    if (rs.next()) {
                        return rs.getInt(1);
                    }
                }
            }
            return -1;
        });
    }
    
    /**
     * Log a moderation action
     */
    public CompletableFuture<Void> logModerationAction(String actionType, UUID targetUuid, 
                                                       UUID moderatorUuid, String reason, 
                                                       Timestamp expiresAt) {
        return executeAsync(() -> {
            String sql = "INSERT INTO moderation_logs (action_type, target_uuid, moderator_uuid, reason, expires_at) " +
                        "VALUES (?, ?, ?, ?, ?)";
            
            try (Connection conn = getConnection();
                 PreparedStatement stmt = conn.prepareStatement(sql)) {
                
                stmt.setString(1, actionType);
                stmt.setString(2, targetUuid.toString());
                stmt.setString(3, moderatorUuid != null ? moderatorUuid.toString() : null);
                stmt.setString(4, reason);
                stmt.setTimestamp(5, expiresAt);
                
                stmt.executeUpdate();
            }
            return null;
        });
    }
    
    /**
     * Add to one of the player's counters (joins, messages_sent, deaths, playtime_minutes)
     */
    public CompletableFuture<Void> updatePlayerStats(UUID playerUuid, String statType, int increment) {
        if (!COUNTER_COLUMNS.contains(statType)) {
            throw new IllegalArgumentException("Unknown player counter: " + statType);
        }
        return executeAsync(() -> {
            String sql = "INSERT INTO player_stats (minecraft_uuid, " + statType + ") VALUES (?, ?) " +
                (dialect == Dialect.MYSQL
                    ? "ON DUPLICATE KEY UPDATE " + statType + " = " + statType + " + VALUES(" + statType + ")"
                    : "ON CONFLICT(minecraft_uuid) DO UPDATE SET " + statType + " = player_stats." + statType + " + excluded." + statType);

            try (Connection conn = getConnection();
                 PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(1, playerUuid.toString());
                stmt.setInt(2, increment);
                stmt.executeUpdate();
            }
            return null;
        });
    }

    /**
     * Set the time a player was last online to now
     */
    public CompletableFuture<Void> updateLastSeen(UUID playerUuid) {
        return executeAsync(() -> {
            String sql = "INSERT INTO player_stats (minecraft_uuid, last_seen) VALUES (?, CURRENT_TIMESTAMP) " +
                (dialect == Dialect.MYSQL ? "ON DUPLICATE KEY UPDATE" : "ON CONFLICT(minecraft_uuid) DO UPDATE SET") +
                " last_seen = CURRENT_TIMESTAMP";

            try (Connection conn = getConnection();
                 PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(1, playerUuid.toString());
                stmt.executeUpdate();
            }
            return null;
        });
    }
    
    /**
     * Get Minecraft name from Discord ID
     */
    public CompletableFuture<String> getMinecraftName(String discordId) {
        return executeAsync(() -> {
            String sql = "SELECT minecraft_name FROM verified_users WHERE discord_id = ?";

            try (Connection conn = getConnection();
                 PreparedStatement stmt = conn.prepareStatement(sql)) {

                stmt.setString(1, discordId);

                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        return rs.getString("minecraft_name");
                    }
                }
            }
            return null;
        });
    }

    /**
     * Update the stored Discord display name for a linked Discord account
     */
    public CompletableFuture<Boolean> updateDiscordName(String discordId, String newDiscordName) {
        return executeAsync(() -> {
            String sql = "UPDATE verified_users SET discord_name = ? WHERE discord_id = ?";

            try (Connection conn = getConnection();
                 PreparedStatement stmt = conn.prepareStatement(sql)) {

                stmt.setString(1, newDiscordName);
                stmt.setString(2, discordId);

                return stmt.executeUpdate() > 0;
            }
        });
    }
    
    /**
     * Create a player report
     */
    public CompletableFuture<Integer> createReport(UUID reporterUuid, UUID targetUuid, String reason) {
        return executeAsync(() -> {
            String sql = "INSERT INTO moderation_logs (action_type, target_uuid, moderator_uuid, reason) VALUES (?, ?, ?, ?)";
            
            try (Connection conn = getConnection();
                 PreparedStatement stmt = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
                
                stmt.setString(1, "REPORT");
                stmt.setString(2, targetUuid.toString());
                stmt.setString(3, reporterUuid.toString());
                stmt.setString(4, reason);
                
                stmt.executeUpdate();
                
                try (ResultSet rs = stmt.getGeneratedKeys()) {
                    if (rs.next()) {
                        return rs.getInt(1);
                    }
                }
            }
            return -1;
        });
    }
    
    /**
     * Update ticket with Discord channel ID
     */
    public CompletableFuture<Boolean> updateTicketChannel(int ticketId, String channelId) {
        return executeAsync(() -> {
            String sql = "UPDATE tickets SET discord_channel_id = ? WHERE id = ?";
            
            try (Connection conn = getConnection();
                 PreparedStatement stmt = conn.prepareStatement(sql)) {
                
                stmt.setString(1, channelId);
                stmt.setInt(2, ticketId);
                
                return stmt.executeUpdate() > 0;
            }
        });
    }
    
    /**
     * Snapshot of an open ticket row, enough to rebuild it in memory.
     */
    public static class TicketRecovery {
        public final int id;
        public final String discordId;
        public final String minecraftName;
        public final String subject;
        public final String channelId;

        public TicketRecovery(int id, String discordId, String minecraftName, String subject, String channelId) {
            this.id = id;
            this.discordId = discordId;
            this.minecraftName = minecraftName;
            this.subject = subject;
            this.channelId = channelId;
        }
    }

    /**
     * Find the open ticket that owns a Discord channel.
     */
    public CompletableFuture<TicketRecovery> getOpenTicketByChannel(String channelId) {
        return executeAsync(() -> {
            String sql = "SELECT t.id, t.subject, t.discord_channel_id, v.discord_id, v.minecraft_name " +
                "FROM tickets t LEFT JOIN verified_users v ON v.minecraft_uuid = t.minecraft_uuid " +
                "WHERE t.discord_channel_id = ? AND t.status = 'OPEN' LIMIT 1";

            try (Connection conn = getConnection();
                 PreparedStatement stmt = conn.prepareStatement(sql)) {

                stmt.setString(1, channelId);

                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        return new TicketRecovery(rs.getInt("id"), rs.getString("discord_id"),
                            rs.getString("minecraft_name"), rs.getString("subject"),
                            rs.getString("discord_channel_id"));
                    }
                }
            }
            return null;
        });
    }

    /**
     * List every open ticket that has a Discord channel attached.
     */
    public CompletableFuture<List<TicketRecovery>> getOpenTicketChannels() {
        return executeAsync(() -> {
            String sql = "SELECT t.id, t.subject, t.discord_channel_id, v.discord_id, v.minecraft_name " +
                "FROM tickets t LEFT JOIN verified_users v ON v.minecraft_uuid = t.minecraft_uuid " +
                "WHERE t.status = 'OPEN' AND t.discord_channel_id IS NOT NULL";

            List<TicketRecovery> rows = new ArrayList<>();
            try (Connection conn = getConnection();
                 PreparedStatement stmt = conn.prepareStatement(sql);
                 ResultSet rs = stmt.executeQuery()) {

                while (rs.next()) {
                    rows.add(new TicketRecovery(rs.getInt("id"), rs.getString("discord_id"),
                        rs.getString("minecraft_name"), rs.getString("subject"),
                        rs.getString("discord_channel_id")));
                }
            }
            return rows;
        });
    }

    /**
     * Close open tickets that never received a Discord channel, so they stop
     * counting against user limits.
     */
    public CompletableFuture<Integer> closeTicketsWithoutChannel() {
        return executeAsync(() -> {
            String sql = "UPDATE tickets SET status = 'CLOSED', closed_at = CURRENT_TIMESTAMP " +
                "WHERE status = 'OPEN' AND (discord_channel_id IS NULL OR discord_channel_id = '')";

            try (Connection conn = getConnection();
                 PreparedStatement stmt = conn.prepareStatement(sql)) {
                return stmt.executeUpdate();
            }
        });
    }

    /**
     * Close a ticket
     */
    public CompletableFuture<Boolean> closeTicket(int ticketId) {
        return closeTicket(ticketId, null, -1);
    }

    /**
     * Close a ticket and remember who handled it.
     *
     * @param handledBy Discord ID of the staff member, or null
     * @param firstResponseSeconds time until the first answer, or -1 when nobody answered
     */
    public CompletableFuture<Boolean> closeTicket(int ticketId, String handledBy, int firstResponseSeconds) {
        return executeAsync(() -> {
            String sql = "UPDATE tickets SET status = 'CLOSED', closed_at = CURRENT_TIMESTAMP, " +
                "handled_by = ?, first_response_seconds = ? WHERE id = ?";
            
            try (Connection conn = getConnection();
                 PreparedStatement stmt = conn.prepareStatement(sql)) {
                
                stmt.setString(1, handledBy);
                if (firstResponseSeconds < 0) stmt.setNull(2, Types.INTEGER);
                else stmt.setInt(2, firstResponseSeconds);
                stmt.setInt(3, ticketId);

                return stmt.executeUpdate() > 0;
            }
        });
    }

    public CompletableFuture<Boolean> reopenTicket(int ticketId) {
        return executeAsync(() -> {
            try (Connection conn = getConnection();
                 PreparedStatement stmt = conn.prepareStatement(
                     "UPDATE tickets SET status = 'OPEN', closed_at = NULL WHERE id = ?")) {
                stmt.setInt(1, ticketId);
                return stmt.executeUpdate() > 0;
            }
        });
    }

    public CompletableFuture<Boolean> rateTicket(int ticketId, int stars) {
        return executeAsync(() -> {
            try (Connection conn = getConnection();
                 PreparedStatement stmt = conn.prepareStatement("UPDATE tickets SET rating = ? WHERE id = ?")) {
                stmt.setInt(1, stars);
                stmt.setInt(2, ticketId);
                return stmt.executeUpdate() > 0;
            }
        });
    }

    public static final class TicketStaffStats {
        public final String discordId;
        public final int tickets;
        /** Average rating, 0 when nobody rated. */
        public final double rating;
        /** Average seconds until the first answer, -1 when unknown. */
        public final double firstResponseSeconds;

        TicketStaffStats(String discordId, int tickets, double rating, double firstResponseSeconds) {
            this.discordId = discordId;
            this.tickets = tickets;
            this.rating = rating;
            this.firstResponseSeconds = firstResponseSeconds;
        }
    }

    /**
     * Closed tickets per staff member, most first.
     *
     * @param days only count tickets closed in this many days, 0 for all
     */
    public CompletableFuture<List<TicketStaffStats>> getTicketStaffStats(int days) {
        return executeAsync(() -> {
            String sql = "SELECT handled_by, COUNT(*) AS amount, AVG(rating) AS stars, " +
                "AVG(first_response_seconds) AS response FROM tickets WHERE status = 'CLOSED' AND handled_by IS NOT NULL" +
                (days > 0 ? " AND closed_at > " + minutesAgo(days * 1440) : "") +
                " GROUP BY handled_by ORDER BY amount DESC LIMIT 15";
            List<TicketStaffStats> rows = new ArrayList<>();
            try (Connection conn = getConnection();
                 PreparedStatement stmt = conn.prepareStatement(sql);
                 ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    double stars = rs.getDouble("stars");
                    double response = rs.getDouble("response");
                    if (rs.wasNull()) response = -1;
                    rows.add(new TicketStaffStats(rs.getString("handled_by"), rs.getInt("amount"), stars, response));
                }
            }
            return rows;
        });
    }

    /**
     * Replace the stored messages of a ticket, which can close more than once.
     */
    public CompletableFuture<Void> saveTicketMessages(int ticketId, List<String> messages) {
        return executeAsync(() -> {
            try (Connection conn = getConnection()) {
                conn.setAutoCommit(false);
                try (PreparedStatement delete = conn.prepareStatement("DELETE FROM ticket_messages WHERE ticket_id = ?");
                     PreparedStatement insert = conn.prepareStatement(
                         "INSERT INTO ticket_messages (ticket_id, sender_type, message) VALUES (?, 'DISCORD', ?)")) {
                    delete.setInt(1, ticketId);
                    delete.executeUpdate();
                    for (String message : messages) {
                        insert.setInt(1, ticketId);
                        insert.setString(2, message);
                        insert.addBatch();
                    }
                    insert.executeBatch();
                    conn.commit();
                } catch (SQLException e) {
                    conn.rollback();
                    throw e;
                } finally {
                    conn.setAutoCommit(true);
                }
            }
            return null;
        });
    }

    /** SQL for a point in time in the past. */
    private String minutesAgo(int minutes) {
        switch (dialect) {
            case MYSQL: return "NOW() - INTERVAL " + minutes + " MINUTE";
            case POSTGRESQL: return "NOW() - INTERVAL '" + minutes + " minutes'";
            default: return "datetime('now', '-" + minutes + " minutes')";
        }
    }

    /**
     * Add message to ticket
     */
    public CompletableFuture<Boolean> addTicketMessage(int ticketId, UUID senderUuid, String senderType, String message) {
        return executeAsync(() -> {
            String sql = "INSERT INTO ticket_messages (ticket_id, sender_uuid, sender_type, message) VALUES (?, ?, ?, ?)";
            
            try (Connection conn = getConnection();
                 PreparedStatement stmt = conn.prepareStatement(sql)) {
                
                stmt.setInt(1, ticketId);
                stmt.setString(2, senderUuid != null ? senderUuid.toString() : null);
                stmt.setString(3, senderType);
                stmt.setString(4, message);
                
                return stmt.executeUpdate() > 0;
            }
        });
    }
    
    /**
     * Get open tickets count for a player
     */
    public CompletableFuture<Integer> getOpenTicketsCount(UUID playerUuid) {
        return executeAsync(() -> {
            String sql = "SELECT COUNT(*) FROM tickets WHERE minecraft_uuid = ? AND status = 'OPEN'";
            
            try (Connection conn = getConnection();
                 PreparedStatement stmt = conn.prepareStatement(sql)) {
                
                stmt.setString(1, playerUuid.toString());
                
                try (ResultSet rs = stmt.executeQuery()) {
                    if (rs.next()) {
                        return rs.getInt(1);
                    }
                }
            }
            return 0;
        });
    }
    
    /**
     * Check if player has recent reports (cooldown)
     */
    public CompletableFuture<Boolean> hasRecentReport(UUID reporterUuid, int cooldownMinutes) {
        return executeAsync(() -> {
            String sql = "SELECT 1 FROM moderation_logs WHERE moderator_uuid = ? AND action_type = 'REPORT' " +
                "AND timestamp > " + minutesAgo(cooldownMinutes);
            
            try (Connection conn = getConnection();
                 PreparedStatement stmt = conn.prepareStatement(sql)) {
                
                stmt.setString(1, reporterUuid.toString());
                
                try (ResultSet rs = stmt.executeQuery()) {
                    return rs.next();
                }
            }
        });
    }
    
    /**
     * Unlink (delete) a verified account by Minecraft UUID.
     * Returns true if a row was deleted.
     */
    public CompletableFuture<Boolean> unlinkAccount(UUID minecraftUuid) {
        return executeAsync(() -> {
            String sql = "DELETE FROM verified_users WHERE minecraft_uuid = ?";
            try (Connection conn = getConnection();
                 PreparedStatement stmt = conn.prepareStatement(sql)) {
                stmt.setString(1, minecraftUuid.toString());
                boolean removed = stmt.executeUpdate() > 0;
                links.unlink(minecraftUuid);
                return removed;
            }
        });
    }

    /**
     * Store verification code for Discord user
     */
    public void storeVerificationCode(String discordId, String code, String username, int expiryMinutes) {
        String sql = "INSERT INTO verification_codes (discord_id, code, username, created_at, expires_at) VALUES (?, ?, ?, ?, ?) " +
            (dialect == Dialect.MYSQL
                ? "ON DUPLICATE KEY UPDATE code = VALUES(code), username = VALUES(username), " +
                  "created_at = VALUES(created_at), expires_at = VALUES(expires_at)"
                : "ON CONFLICT(discord_id) DO UPDATE SET code = excluded.code, username = excluded.username, " +
                  "created_at = excluded.created_at, expires_at = excluded.expires_at");
        
        try (Connection conn = getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            
            long now = System.currentTimeMillis();
            long expires = now + (expiryMinutes * 60L * 1000L);
            
            stmt.setString(1, discordId);
            stmt.setString(2, code);
            stmt.setString(3, username);
            stmt.setLong(4, now);
            stmt.setLong(5, expires);
            
            stmt.executeUpdate();
            
        } catch (SQLException e) {
            plugin.getLogger().severe("Failed to store verification code: " + e.getMessage());
        }
    }
    
    /**
     * Get verification code info
     */
    public VerificationCode getVerificationCode(String code) {
        String sql = "SELECT * FROM verification_codes WHERE code = ? AND expires_at > ?";
        
        try (Connection conn = getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            
            stmt.setString(1, code);
            stmt.setLong(2, System.currentTimeMillis());
            
            ResultSet rs = stmt.executeQuery();
            if (rs.next()) {
                return new VerificationCode(
                    rs.getString("discord_id"),
                    rs.getString("code"),
                    rs.getString("username"),
                    rs.getLong("created_at"),
                    rs.getLong("expires_at")
                );
            }
            
        } catch (SQLException e) {
            plugin.getLogger().severe("Failed to get verification code: " + e.getMessage());
        }
        
        return null;
    }
    
    /**
     * Remove used verification code
     */
    public void removeVerificationCode(String code) {
        String sql = "DELETE FROM verification_codes WHERE code = ?";
        
        try (Connection conn = getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            
            stmt.setString(1, code);
            stmt.executeUpdate();
            
        } catch (SQLException e) {
            plugin.getLogger().severe("Failed to remove verification code: " + e.getMessage());
        }
    }
    
    /**
     * Clean expired verification codes
     */
    public void cleanExpiredVerificationCodes() {
        String sql = "DELETE FROM verification_codes WHERE expires_at < ?";
        
        try (Connection conn = getConnection();
             PreparedStatement stmt = conn.prepareStatement(sql)) {
            
            stmt.setLong(1, System.currentTimeMillis());
            int deleted = stmt.executeUpdate();
            
            if (deleted > 0) {
                plugin.getLogger().info("Cleaned " + deleted + " expired verification codes");
            }
            
        } catch (SQLException e) {
            plugin.getLogger().severe("Failed to clean expired verification codes: " + e.getMessage());
        }
    }
    
    /**
     * Inner class for verification code data
     */
    public static class VerificationCode {
        private final String discordId;
        private final String code;
        private final String username;
        private final long createdAt;
        private final long expiresAt;
        
        public VerificationCode(String discordId, String code, String username, long createdAt, long expiresAt) {
            this.discordId = discordId;
            this.code = code;
            this.username = username;
            this.createdAt = createdAt;
            this.expiresAt = expiresAt;
        }
        
        public String getDiscordId() { return discordId; }
        public String getCode() { return code; }
        public String getUsername() { return username; }
        public long getCreatedAt() { return createdAt; }
        public long getExpiresAt() { return expiresAt; }
        
        public boolean isExpired() {
            return System.currentTimeMillis() > expiresAt;
        }
    }

    /**
     * Close the database connection
     */
    public void close() {
        if (dataSource != null && !dataSource.isClosed()) {
            dataSource.close();
            plugin.getLogger().info("Database connection closed.");
        }
    }
    
    /**
     * Functional interface for database operations
     */
    @FunctionalInterface
    public interface DatabaseOperation<T> {
        T execute() throws SQLException;
    }
}