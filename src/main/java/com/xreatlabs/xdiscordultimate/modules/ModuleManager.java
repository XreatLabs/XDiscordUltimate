package com.xreatlabs.xdiscordultimate.modules;

import java.util.LinkedHashMap;
import com.xreatlabs.xdiscordultimate.XDiscordUltimate;
import com.xreatlabs.xdiscordultimate.modules.chatbridge.ChatBridgeModule;
import com.xreatlabs.xdiscordultimate.modules.logging.ServerLoggingModule;
import com.xreatlabs.xdiscordultimate.modules.verification.VerificationModule;
import com.xreatlabs.xdiscordultimate.modules.servercontrol.ServerControlModule;
import com.xreatlabs.xdiscordultimate.modules.adminalerts.AdminAlertsModule;
import com.xreatlabs.xdiscordultimate.modules.tickets.TicketModule;
import com.xreatlabs.xdiscordultimate.modules.moderation.ModerationModule;
import com.xreatlabs.xdiscordultimate.modules.botconsole.BotConsoleModule;
import com.xreatlabs.xdiscordultimate.modules.announcements.AnnouncementModule;
import com.xreatlabs.xdiscordultimate.modules.stats.PlayerStatsModule;
import com.xreatlabs.xdiscordultimate.modules.serverstatus.ServerStatusModule;
import com.xreatlabs.xdiscordultimate.modules.boosters.BoosterPerksModule;
import com.xreatlabs.xdiscordultimate.modules.welcomedm.WelcomeDMModule;
import com.xreatlabs.xdiscordultimate.modules.leaderboard.LeaderboardModule;
import com.xreatlabs.xdiscordultimate.modules.activityroles.ActivityRolesModule;
import com.xreatlabs.xdiscordultimate.modules.voicechannel.VoiceChannelModule;
import com.xreatlabs.xdiscordultimate.modules.economy.EconomyBridgeModule;
import com.xreatlabs.xdiscordultimate.modules.serverip.ServerIPModule;
import com.xreatlabs.xdiscordultimate.modules.whitelist.WhitelistModule;

import java.util.HashMap;
import java.util.Map;
import java.util.logging.Level;

public class ModuleManager {
    
    private final XDiscordUltimate plugin;
    private final Map<String, Module> modules;
    
    public ModuleManager(XDiscordUltimate plugin) {
        this.plugin = plugin;
        this.modules = new LinkedHashMap<>(); // modules start after the ones they depend on
    }
    
    /**
     * Load all modules
     */
    public void loadModules() {
        // Register core modules
        registerModule("chat-bridge", new ChatBridgeModule(plugin));
        registerModule("server-logging", new ServerLoggingModule(plugin));

        // Register other modules
        registerModule("verification", new VerificationModule(plugin));
        registerModule("server-control", new ServerControlModule(plugin));
        registerModule("admin-alerts", new AdminAlertsModule(plugin));
        registerModule("tickets", new TicketModule(plugin));
        registerModule("moderation", new ModerationModule(plugin));
        registerModule("bot-console", new BotConsoleModule(plugin));
        registerModule("announcements", new AnnouncementModule(plugin));
        registerModule("player-stats", new PlayerStatsModule(plugin));
        registerModule("server-status", new ServerStatusModule(plugin));
        registerModule("booster-perks", new BoosterPerksModule(plugin));
        registerModule("welcome-dm", new WelcomeDMModule(plugin));

        // New advanced modules
        registerModule("leaderboard", new LeaderboardModule(plugin));
        registerModule("activity-roles", new ActivityRolesModule(plugin));
        registerModule("voice-channels", new VoiceChannelModule(plugin));
        registerModule("economy-bridge", new EconomyBridgeModule(plugin));
        registerModule("server-ip", new ServerIPModule(plugin));
        registerModule("whitelist", new WhitelistModule(plugin));
        registerModule("role-menus", new com.xreatlabs.xdiscordultimate.modules.roles.RoleMenuModule(plugin));

        enableModules();
    }

    /**
     * Start every module that is turned on in the config.
     */
    public void enableModules() {
        for (Map.Entry<String, Module> entry : modules.entrySet()) {
            String moduleName = entry.getKey();
            Module module = entry.getValue();

            // Check if module is enabled in config
            if (!isModuleEnabled(moduleName)) {
                plugin.getLogger().info("Module disabled in config: " + module.getName());
                continue;
            }

            // Check module dependencies
            if (!checkDependencies(module)) {
                plugin.getLogger().warning("Skipping module '" + module.getName() + "' due to unmet dependencies.");
                continue;
            }

            // Enable the module
            try {
                module.enable();
                if (module.isEnabled()) {
                    plugin.getLogger().info("Enabled module: " + module.getName());
                } else {
                    plugin.getLogger().warning("Module did not enable: " + module.getName());
                }
            } catch (Exception e) {
                plugin.getLogger().log(Level.SEVERE, "Failed to enable module: " + module.getName(), e);
            }
        }
    }

    /**
     * Check if a module's dependencies are satisfied.
     * @param module The module to check
     * @return true if all dependencies are enabled
     */
    private boolean checkDependencies(Module module) {
        DependsOn dependsOn = module.getClass().getAnnotation(DependsOn.class);
        if (dependsOn == null) {
            return true; // No dependencies
        }

        for (String dependency : dependsOn.value()) {
            if (!isModuleEnabled(dependency)) {
                plugin.getLogger().warning("Module '" + module.getName() + "' requires '" + dependency + "' which is disabled.");
                return false;
            }
            Module required = modules.get(dependency);
            if (required == null || !required.isEnabled()) {
                plugin.getLogger().warning("Module '" + module.getName() + "' requires '" + dependency + "' which did not start.");
                return false;
            }
        }

        return true;
    }
    
    /**
     * Register a module
     */
    private void registerModule(String key, Module module) {
        modules.put(key, module);
    }
    
    /**
     * Check if a module is enabled in config
     */
    private boolean isModuleEnabled(String moduleName) {
        // Module name already matches config path (e.g., "chat-bridge" -> "features.chat-bridge")
        return plugin.getConfigManager().isFeatureEnabled(moduleName);
    }
    
    /**
     * Get a module by key
     */
    public Module getModule(String key) {
        return modules.get(key);
    }
    
    /**
     * Find a module by config key or display name
     */
    public Module findModule(String name) {
        if (name == null) return null;
        Module module = modules.get(name.toLowerCase().replace(' ', '-'));
        if (module != null) return module;
        for (Module candidate : modules.values()) {
            if (candidate.getName().equalsIgnoreCase(name)) {
                return candidate;
            }
        }
        return null;
    }

    /**
     * Reload a single module by config key or display name
     */
    public Module reloadModule(String name) {
        Module module = findModule(name);
        if (module != null) {
            module.reload();
        }
        return module;
    }

    /**
     * Get a module by class
     */
    @SuppressWarnings("unchecked")
    public <T extends Module> T getModule(Class<T> moduleClass) {
        for (Module module : modules.values()) {
            if (moduleClass.isInstance(module)) {
                return (T) module;
            }
        }
        return null;
    }
    
    /**
     * Reload all modules (full restart)
     */
    public void reloadModules() {
        // Disable all modules
        disableModules();

        // Clear module list
        modules.clear();

        // Reload modules
        loadModules();
    }

    /**
     * Apply config changes to all modules: start newly enabled ones, stop newly disabled
     * ones, and refresh the rest.
     */
    public void reloadModuleConfigs() {
        boolean modulesChanged = false;
        for (Map.Entry<String, Module> entry : modules.entrySet()) {
            Module module = entry.getValue();
            try {
                boolean shouldRun = isModuleEnabled(entry.getKey()) && checkDependencies(module);
                if (module.isEnabled() && !shouldRun) {
                    module.disable();
                    modulesChanged = true;
                } else if (!module.isEnabled() && shouldRun) {
                    module.start();
                    modulesChanged = true;
                } else if (module.isEnabled()) {
                    module.reloadConfig();
                }
            } catch (Exception e) {
                plugin.getLogger().log(Level.SEVERE,
                    "Error reloading config for module: " + module.getName(), e);
            }
        }

        // Slash commands depend on which modules are running
        if (modulesChanged && plugin.getDiscordManager() != null && plugin.getDiscordManager().isReady()) {
            plugin.getDiscordManager().refreshSlashCommands();
        }
    }
    
    /**
     * Disable all modules
     */
    public void disableModules() {
        for (Module module : modules.values()) {
            if (module.isEnabled()) {
                try {
                    module.disable();
                    plugin.getLogger().info("Disabled module: " + module.getName());
                } catch (Exception e) {
                    plugin.getLogger().log(Level.SEVERE, "Failed to disable module: " + module.getName(), e);
                }
            }
        }
    }
    
    /**
     * Called when Discord is ready
     */
    public void onDiscordReady() {
        for (Module module : modules.values()) {
            if (module.isEnabled()) {
                try {
                    module.discordNotified();
                    module.onDiscordReady();
                } catch (Exception e) {
                    plugin.getLogger().log(Level.SEVERE, 
                        "Error in onDiscordReady for module: " + module.getName(), e);
                }
            }
        }
    }
    
    /**
     * Called when the connection to Discord is back after it was lost
     */
    public void onDiscordReconnected() {
        for (Module module : modules.values()) {
            try {
                module.onDiscordReconnected();
            } catch (Exception e) {
                plugin.getLogger().log(Level.SEVERE, "Error connecting module to Discord: " + module.getName(), e);
            }
        }
    }

    /**
     * Get all loaded modules
     */
    public Map<String, Module> getModules() {
        return new HashMap<>(modules);
    }
    
    /**
     * Check if a module is loaded and enabled
     */
    public boolean isModuleActive(String key) {
        Module module = modules.get(key);
        return module != null && module.isEnabled();
    }
}