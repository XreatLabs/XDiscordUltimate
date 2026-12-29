package com.xreatlabs.xdiscordultimate;

import com.xreatlabs.xdiscordultimate.commands.*;
import com.xreatlabs.xdiscordultimate.commands.LanguageCommand;
import com.xreatlabs.xdiscordultimate.listeners.*;
import com.xreatlabs.xdiscordultimate.modules.Module;
import com.xreatlabs.xdiscordultimate.modules.ModuleManager;
import com.xreatlabs.xdiscordultimate.utils.*;
import com.xreatlabs.xdiscordultimate.database.DatabaseManager;
import com.xreatlabs.xdiscordultimate.discord.DiscordManager;
import org.bukkit.Bukkit;
import org.bukkit.plugin.RegisteredServiceProvider;
import org.bukkit.plugin.java.JavaPlugin;

import java.io.File;
import java.util.logging.Level;

public class XDiscordUltimate extends JavaPlugin {
    
    private static XDiscordUltimate instance;
    private ConfigManager configManager;
    private MessageManager messageManager;
    private AdminUtils adminUtils;
    private EmbedUtils embedUtils;
    private DatabaseManager databaseManager;
    private ModuleManager moduleManager;
    private DiscordManager discordManager;
    private HelpGUI helpGUI;
    private ConsoleAppender consoleAppender;
    private long startTime;
    private java.util.concurrent.CompletableFuture<Boolean> connecting;
    private boolean startAnnounced;

    private Object luckPerms;
    private boolean luckPermsEnabled;
    private com.xreatlabs.xdiscordultimate.integrations.LuckPermsRoleSync luckPermsRoleSync;
    private boolean placeholderAPIEnabled;
    private java.lang.reflect.Method cachedSetPlaceholdersMethod;
    private java.lang.reflect.Method cachedSetPlaceholdersOfflineMethod;
    
    @Override
    public void onEnable() {
        instance = this;
        startTime = System.currentTimeMillis();

        getLogger().info("╔════════════════════════════════════════╗");
        getLogger().info("║      XDiscordUltimate v" + getDescription().getVersion() + "           ║");
        getLogger().info("║       Discord Integration Plugin       ║");
        getLogger().info("║     Supports: " + VersionUtils.getSupportedVersions() + "            ║");
        getLogger().info("╚════════════════════════════════════════╝");

        if (!VersionUtils.isSupported()) {
            getLogger().warning("⚠ Server version " + VersionUtils.getVersionString() + " may not be fully supported!");
            getLogger().warning("⚠ Recommended versions: " + VersionUtils.getSupportedVersions());
        } else {
            getLogger().info("✓ Server version: " + VersionUtils.getVersionString() + " (Supported)");
        }

        try {
            LibraryManager libraryManager = new LibraryManager(this);
            libraryManager.loadAllLibraries();
        } catch (Exception e) {
            getLogger().severe("Failed to load dependencies! Plugin will be disabled.");
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        boolean newInstall = !new File(getDataFolder(), "config.yml").exists();
        saveDefaultConfig();
        if (newInstall) {
            BundledAdminCleaner.markDone(this);
        }
        BundledAdminCleaner.clean(this);
        if (!newInstall) {
            ConfigUpdater.update(this);
        }
        configManager = new ConfigManager(this);
        messageManager = new MessageManager(this);

        adminUtils = new AdminUtils(this);
        embedUtils = new EmbedUtils(this);

        checkOptionalDependencies();

        try {
            databaseManager = new DatabaseManager(this);
            databaseManager.initialize();
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "Failed to initialize database!", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        // Another server may use the same database, so read the links again now and then
        SchedulerCompat.runTaskTimerAsync(this, () -> {
            try {
                databaseManager.refreshLinks();
            } catch (java.sql.SQLException e) {
                getLogger().warning("Could not refresh linked accounts: " + e.getMessage());
            }
        }, 6000L, 6000L);

        moduleManager = new ModuleManager(this);
        moduleManager.loadModules();

        connectDiscord();

        helpGUI = new HelpGUI(this);

        registerCommands();
        registerListeners();

        for (String problem : ConfigValidator.validate(this)) {
            getLogger().warning("Config: " + problem);
        }

        if (getConfig().getBoolean("advanced.metrics.enabled", true)) {
            int pluginId = getConfig().getInt("advanced.metrics.bstats-id", 34781);
            if (pluginId > 0 && pluginId != 12345) {
                new Metrics(this, pluginId);
            } else {
                getLogger().info("bStats metrics disabled (set advanced.metrics.bstats-id to enable)");
            }
        }

        if (moduleManager != null) {
            Module loggingModule = moduleManager.getModule("server-logging");
            if (loggingModule != null && loggingModule.isEnabled()) {
                ((com.xreatlabs.xdiscordultimate.modules.logging.ServerLoggingModule) loggingModule).logServerStartup();
            }
        }

        getLogger().info("XDiscordUltimate v" + getDescription().getVersion() + " has been enabled!");

        if (getConfig().getBoolean("general.check-updates", true)) {
            new UpdateChecker(this).checkForUpdates();
        }
    }

    private java.util.concurrent.CompletableFuture<Boolean> connectDiscord() {
        discordManager = new DiscordManager(this);
        connecting = discordManager.initialize().thenApply(success -> {
            if (!success) {
                getLogger().severe("The Discord bot is offline. Fix the problem above and run /xdiscord reconnect, or run /xdiscord setup.");
                return false;
            }
            SchedulerCompat.runTask(this, () -> {
                moduleManager.onDiscordReady();
                getLogger().info("All modules notified of Discord ready state");

                com.xreatlabs.xdiscordultimate.modules.chatbridge.ChatBridgeModule chatBridge =
                    moduleManager.getModule(com.xreatlabs.xdiscordultimate.modules.chatbridge.ChatBridgeModule.class);
                if (chatBridge != null && chatBridge.isEnabled() && !startAnnounced) {
                    SchedulerCompat.runTaskLater(this, chatBridge::sendServerStartMessage, 40L);
                }
                startAnnounced = true;
                restartRoleSync();
            });

            if (getConfig().getBoolean("discord-console.enabled", true)) {
                consoleAppender = new ConsoleAppender(this);
                consoleAppender.start();
                ((org.apache.logging.log4j.core.Logger) org.apache.logging.log4j.LogManager.getRootLogger())
                    .addAppender(consoleAppender);
            }
            return true;
        });
        return connecting;
    }

    /**
     * Connect again with the current config, for example after the bot token changed. Must run on
     * the server thread. The result is false when the bot could not connect.
     */
    public java.util.concurrent.CompletableFuture<Boolean> reconnectDiscord() {
        if (connecting != null && !connecting.isDone()) {
            // Changing the token while the old one is still connecting would leave two bots running
            return connecting.handle((result, failure) -> null)
                .thenCompose(done -> {
                    java.util.concurrent.CompletableFuture<Boolean> result = new java.util.concurrent.CompletableFuture<>();
                    SchedulerCompat.runTask(this, () -> reconnectDiscord().whenComplete((connected, failure) -> {
                        if (failure != null) result.completeExceptionally(failure);
                        else result.complete(connected);
                    }));
                    return result;
                });
        }
        Exception problem = findConfigError();
        if (problem != null) {
            // Bukkit reads a broken file as an empty one, which would turn everything off, the login check too
            getLogger().log(java.util.logging.Level.SEVERE, "config.yml contains a mistake. The running bot was not changed.", problem);
            return java.util.concurrent.CompletableFuture.failedFuture(
                new IllegalStateException("config.yml contains a mistake" + errorLine(problem)));
        }
        stopConsoleAppender();
        stopRoleSync();
        moduleManager.disableModules();
        discordManager.shutdown();
        reloadConfig();
        configManager.reload();
        adminUtils.reload();
        moduleManager.enableModules();
        return connectDiscord();
    }

    private void restartRoleSync() {
        stopRoleSync();
        if (getConfig().getBoolean("integrations.luckperms-role-sync.enabled", false)) {
            luckPermsRoleSync = com.xreatlabs.xdiscordultimate.integrations.LuckPermsRoleSync.start(this);
        }
    }

    private void stopRoleSync() {
        if (luckPermsRoleSync != null) luckPermsRoleSync.stop();
        luckPermsRoleSync = null;
    }

    private void stopConsoleAppender() {
        if (consoleAppender == null) return;
        consoleAppender.stop();
        ((org.apache.logging.log4j.core.Logger) org.apache.logging.log4j.LogManager.getRootLogger())
            .removeAppender(consoleAppender);
        consoleAppender = null;
    }

    @Override
    public void onDisable() {
        stopRoleSync();

        stopConsoleAppender();

        if (moduleManager != null) {
            com.xreatlabs.xdiscordultimate.modules.chatbridge.ChatBridgeModule chatBridge =
                moduleManager.getModule(com.xreatlabs.xdiscordultimate.modules.chatbridge.ChatBridgeModule.class);
            if (chatBridge != null && chatBridge.isEnabled()) {
                chatBridge.sendServerStopMessage();
                try { Thread.sleep(500); } catch (InterruptedException ignored) {}
            }

            com.xreatlabs.xdiscordultimate.modules.serverstatus.ServerStatusModule status =
                moduleManager.getModule(com.xreatlabs.xdiscordultimate.modules.serverstatus.ServerStatusModule.class);
            try {
                if (status != null && status.isEnabled()) status.showOffline();
            } catch (RuntimeException | LinkageError e) { // The rest still has to be shut down
                getLogger().warning("Could not mark the server as offline: " + e);
            }

            Module loggingModule = moduleManager.getModule("server-logging");
            if (loggingModule != null && loggingModule.isEnabled()) {
                ((com.xreatlabs.xdiscordultimate.modules.logging.ServerLoggingModule) loggingModule).logServerShutdown();
            }
        }

        if (helpGUI != null) {
            helpGUI.cleanup();
        }

        if (moduleManager != null) {
            moduleManager.disableModules();
        }

        if (discordManager != null) {
            discordManager.shutdown();
        }

        if (databaseManager != null) {
            databaseManager.close();
        }

        getLogger().info("XDiscordUltimate has been disabled!");
    }
    
    
    private void registerCommands() {
        registerCommand("xdiscord", new XDiscordCommand(this));
        registerCommand("verify", new VerifyCommand(this));
        registerCommand("unlink", new UnlinkCommand(this));
        registerCommand("support", new SupportCommand(this));
        registerCommand("announce", new AnnounceCommand(this));
        registerCommand("discordconsole", new DiscordConsoleCommand(this));
        registerCommand("report", new ReportCommand(this));
        registerCommand("discordhelp", new HelpCommand(this));
        registerCommand("stats", new StatsCommand(this));
        registerCommand("discord", new DiscordCommand(this));
        registerCommand("embed", new EmbedCommand(this));
        registerCommand("welcomedm", new WelcomeDMCommand(this));
        registerCommand("dreply", new DiscordReplyCommand(this));
        registerCommand("language", new LanguageCommand(this));
    }

    private void registerCommand(String name, org.bukkit.command.CommandExecutor executor) {
        org.bukkit.command.PluginCommand command = getCommand(name);
        if (command == null) {
            getLogger().warning("Command '" + name + "' is not defined in plugin.yml; skipping registration.");
            return;
        }
        command.setExecutor(executor);
        if (executor instanceof org.bukkit.command.TabCompleter) {
            command.setTabCompleter((org.bukkit.command.TabCompleter) executor);
        }
    }
    
    private void registerListeners() {
        getServer().getPluginManager().registerEvents(new PlayerListener(this), this);
        getServer().getPluginManager().registerEvents(new ChatListener(this), this);
        getServer().getPluginManager().registerEvents(new ServerListener(this), this);
    }
    
    
    /**
     * Save the config, unless the file on disk has a YAML mistake. Bukkit loads a broken file as an
     * empty config, so saving would replace all of the user's settings.
     */
    @Override
    public void saveConfig() {
        Exception problem = findConfigError();
        if (problem != null) {
            getLogger().severe("Not saving config.yml because it contains a mistake: " + problem);
            return;
        }
        super.saveConfig();
    }

    /** Whether config.yml cannot be read, so that changes cannot be saved either. */
    public boolean isConfigBroken() {
        return findConfigError() != null;
    }

    private Exception findConfigError() {
        File file = new File(getDataFolder(), "config.yml");
        if (!file.exists()) return null;
        try {
            new org.bukkit.configuration.file.YamlConfiguration().load(file);
            return null;
        } catch (Exception e) {
            return e;
        }
    }

    static String errorLine(Exception problem) {
        java.util.regex.Matcher line = java.util.regex.Pattern.compile("line (\\d+)").matcher(String.valueOf(problem.getMessage()));
        String last = null;
        while (line.find()) last = line.group(1);
        return last == null ? "" : " near line " + last;
    }

    public void reload() {
        Exception problem = findConfigError();
        if (problem != null) {
            // The full error quotes lines from the file, so it only goes to the console
            throw new IllegalStateException("config.yml contains a mistake" + errorLine(problem), problem);
        }
        reloadConfig();
        BundledAdminCleaner.clean(this);
        configManager.reload();
        messageManager.reload();
        adminUtils.reload();
        moduleManager.reloadModuleConfigs();

        if (discordManager != null && discordManager.isReady()) {
            discordManager.updateActivity();
            restartRoleSync();
            getLogger().info("Discord bot activity updated.");
        }

        getLogger().info("Configuration reloaded!");
    }
    
    private void checkOptionalDependencies() {
        // Check for LuckPerms (optional)
        try {
            if (getServer().getPluginManager().getPlugin("LuckPerms") != null) {
                Class<?> luckPermsClass = Class.forName("net.luckperms.api.LuckPerms");
                RegisteredServiceProvider<?> provider = Bukkit.getServicesManager().getRegistration(luckPermsClass);
                if (provider != null) {
                    luckPerms = provider.getProvider();
                    luckPermsEnabled = true;
                    getLogger().info("LuckPerms found and hooked!");
                }
            }
        } catch (ClassNotFoundException e) {
        }

        if (!luckPermsEnabled) {
            getLogger().warning("LuckPerms not found. Some features will be disabled.");
        }

        if (getServer().getPluginManager().getPlugin("PlaceholderAPI") != null) {
            placeholderAPIEnabled = true;
            try {
                Class<?> placeholderAPIClass = Class.forName("me.clip.placeholderapi.PlaceholderAPI");
                cachedSetPlaceholdersMethod = placeholderAPIClass.getMethod("setPlaceholders", org.bukkit.entity.Player.class, String.class);
                cachedSetPlaceholdersOfflineMethod = placeholderAPIClass.getMethod("setPlaceholders", org.bukkit.OfflinePlayer.class, String.class);
            } catch (Exception e) {
                getLogger().warning("Failed to cache PlaceholderAPI method: " + e.getMessage());
            }
            try {
                new com.xreatlabs.xdiscordultimate.hooks.PlaceholderAPIExpansion(this).register();
                getLogger().info("PlaceholderAPI found and expansion registered!");
            } catch (Exception e) {
                getLogger().warning("Failed to register PlaceholderAPI expansion: " + e.getMessage());
            }
        } else {
            getLogger().warning("PlaceholderAPI not found. Some features will be disabled.");
        }
    }

    public static XDiscordUltimate getInstance() {
        return instance;
    }
    
    public ConfigManager getConfigManager() {
        return configManager;
    }
    
    public MessageManager getMessageManager() {
        return messageManager;
    }
    
    public AdminUtils getAdminUtils() {
        return adminUtils;
    }
    
    public EmbedUtils getEmbedUtils() {
        return embedUtils;
    }
    
    public DatabaseManager getDatabaseManager() {
        return databaseManager;
    }
    
    public ModuleManager getModuleManager() {
        return moduleManager;
    }
    
    public DiscordManager getDiscordManager() {
        return discordManager;
    }
    
    public Object getLuckPerms() {
        return luckPerms;
    }
    
    public boolean isLuckPermsEnabled() {
        return luckPermsEnabled;
    }
    
    public boolean isPlaceholderAPIEnabled() {
        return placeholderAPIEnabled;
    }
    
    public String parsePlaceholders(String text, org.bukkit.entity.Player player) {
        if (placeholderAPIEnabled && player != null && cachedSetPlaceholdersMethod != null) {
            try {
                return (String) cachedSetPlaceholdersMethod.invoke(null, player, text);
            } catch (Exception e) {
                // PlaceholderAPI not available or error occurred
            }
        }
        return text;
    }

    public String parsePlaceholders(String text, org.bukkit.OfflinePlayer player) {
        if (!placeholderAPIEnabled || text == null) {
            return text;
        }
        try {
            if (player instanceof org.bukkit.entity.Player && cachedSetPlaceholdersMethod != null) {
                return (String) cachedSetPlaceholdersMethod.invoke(null, player, text);
            }
            if (cachedSetPlaceholdersOfflineMethod != null) {
                return (String) cachedSetPlaceholdersOfflineMethod.invoke(null, player, text);
            }
        } catch (Exception e) {
            // PlaceholderAPI not available or error occurred
        }
        return text;
    }
    
    public long getStartTime() {
        return startTime;
    }
    
    public HelpGUI getHelpGUI() {
        return helpGUI;
    }
}