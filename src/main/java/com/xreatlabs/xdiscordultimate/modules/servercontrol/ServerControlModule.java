package com.xreatlabs.xdiscordultimate.modules.servercontrol;

import com.xreatlabs.xdiscordultimate.utils.Vanish;
import com.xreatlabs.xdiscordultimate.utils.ServerPerformance;
import com.xreatlabs.xdiscordultimate.XDiscordUltimate;
import com.xreatlabs.xdiscordultimate.modules.Module;
import net.dv8tion.jda.api.events.message.MessageReceivedEvent;
import net.dv8tion.jda.api.hooks.ListenerAdapter;
import org.bukkit.Bukkit;

import java.util.Arrays;
import java.util.List;
import com.xreatlabs.xdiscordultimate.utils.SchedulerCompat;

public class ServerControlModule extends Module {
    
    private ServerControlListener listener;
    
    private List<String> allowedCommands;
    private String controlChannelName;
    
    public ServerControlModule(XDiscordUltimate plugin) {
        super(plugin);
    }
    
    @Override
    public String getName() {
        return "Server Control";
    }
    
    @Override
    public String getDescription() {
        return "Control server from Discord with admin protection";
    }
    
    @Override
    protected void onEnable() {
        loadConfiguration();
        info("Server control module enabled - waiting for Discord...");
    }
    
    @Override
    public void onDiscordReady() {
        if (plugin.getDiscordManager() != null && plugin.getDiscordManager().isReady()) {
            listener = new ServerControlListener();
            plugin.getDiscordManager().getJDA().addEventListener(listener);
            info("Server control connected to Discord");
        }
    }

    @Override
    protected void onDisable() {
        if (listener != null && plugin.getDiscordManager() != null && plugin.getDiscordManager().getJDA() != null) {
            plugin.getDiscordManager().getJDA().removeEventListener(listener);
        }

        info("Server control module disabled");
    }

    private void loadConfiguration() {
        controlChannelName = plugin.getConfigManager().getChannelName("server-control");
        if (controlChannelName == null || controlChannelName.isEmpty()) {
            controlChannelName = "bot-console";
        }

        allowedCommands = Arrays.asList("restart", "stop", "kick", "tps", "list");
    }
    
    private class ServerControlListener extends ListenerAdapter {
        @Override
        public void onMessageReceived(MessageReceivedEvent event) {
            if (event.getAuthor().isBot()) return;

            if (!isControlChannel(event.getChannel())) return;

            String userId = event.getAuthor().getId();
            if (!plugin.getAdminUtils().canExecuteServerControl(userId)) return;

            // Bot Console already answers trusted admins in its own channel
            if (plugin.getAdminUtils().isTrustedAdmin(userId) && isBotConsoleChannel(event.getChannel())) return;

            String message = event.getMessage().getContentRaw();

            String commandStr = getCommandFromMessage(message);
            if (commandStr == null) {
                return;
            }

            String command = commandStr.toLowerCase();
            String[] parts = command.split(" ");
            String baseCommand = parts[0];

            // Commands like !status are answered by the bot itself
            if (!allowedCommands.contains(baseCommand)
                && message.startsWith(plugin.getConfig().getString("discord.text-command-prefix", "!"))) return;

            if (!isCommandAllowed(baseCommand)) {
                event.getChannel().sendMessage("❌ Command not allowed: " + baseCommand).queue();
                return;
            }

            executeCommand(event, baseCommand, parts);
        }
    }

    private boolean isControlChannel(net.dv8tion.jda.api.entities.channel.Channel channel) {
        return com.xreatlabs.xdiscordultimate.discord.DiscordManager.isChannel(channel, controlChannelName);
    }

    private boolean isBotConsoleChannel(net.dv8tion.jda.api.entities.channel.Channel channel) {
        com.xreatlabs.xdiscordultimate.modules.botconsole.BotConsoleModule console = plugin.getModuleManager()
            .getModule(com.xreatlabs.xdiscordultimate.modules.botconsole.BotConsoleModule.class);
        return console != null && console.isConsoleChannel(channel);
    }

    /** Whether this module answers this command of this user in this channel. */
    public boolean answers(net.dv8tion.jda.api.entities.channel.Channel channel, String userId, String command) {
        return isEnabled() && allowedCommands.contains(command) && isControlChannel(channel) && plugin.getAdminUtils().canExecuteServerControl(userId);
    }

    private boolean isCommandAllowed(String command) {
        return allowedCommands.contains(command) &&
               plugin.getConfig().getBoolean("features.server-control.allowed-commands." + command, false);
    }

    private void executeCommand(MessageReceivedEvent event, String command, String[] args) {
        switch (command) {
            case "restart":
                handleRestart(event);
                break;
            case "stop":
                handleStop(event);
                break;
            case "kick":
                handleKick(event, args);
                break;
            case "tps":
                handleTPS(event);
                break;
            case "list":
                handleList(event);
                break;
        }
    }
    
    private void handleRestart(MessageReceivedEvent event) {
        event.getChannel().sendMessage("🔄 Server restart initiated by " + event.getAuthor().getAsMention()).queue();

        java.util.Map<String, String> placeholders = new java.util.HashMap<>();
        placeholders.put("%time%", "30");
        plugin.getMessageManager().broadcast("server-control.restart-scheduled", placeholders);

        SchedulerCompat.runTaskLater(plugin, () -> {
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "restart");
        }, 600L);
    }

    private void handleStop(MessageReceivedEvent event) {
        event.getChannel().sendMessage("🛑 Server shutdown initiated by " + event.getAuthor().getAsMention()).queue();

        plugin.getMessageManager().broadcast("server-control.stopping");

        SchedulerCompat.runTaskLater(plugin, () -> {
            Bukkit.shutdown();
        }, 100L);
    }
    
    private void handleKick(MessageReceivedEvent event, String[] args) {
        if (args.length < 2) {
            event.getChannel().sendMessage("❌ Usage: !kick <player> [reason] or /kick <player> [reason]").queue();
            return;
        }
        
        String playerName = args[1];
        String reason = args.length > 2 ? String.join(" ", Arrays.copyOfRange(args, 2, args.length)) : "Kicked by Discord admin";
        
        SchedulerCompat.runTask(plugin, () -> {
            org.bukkit.entity.Player player = Bukkit.getPlayer(playerName);
            if (player != null) {
                player.kickPlayer(reason);
                event.getChannel().sendMessage("✅ Kicked player: " + playerName).queue();
            } else {
                event.getChannel().sendMessage("❌ Player not found: " + playerName).queue();
            }
        });
    }
    
    private void handleTPS(MessageReceivedEvent event) {
        double tps = ServerPerformance.tps();
        String status = ServerPerformance.icon(tps);
        event.getChannel().sendMessage(status + " Current TPS: " + ServerPerformance.formatTps(tps, 2)).queue();
    }
    
    private void handleList(MessageReceivedEvent event) {
        java.util.List<org.bukkit.entity.Player> players = Vanish.visiblePlayers();
        if (players.isEmpty()) {
            event.getChannel().sendMessage("📊 No players online").queue();
            return;
        }
        
        StringBuilder list = new StringBuilder("📊 Online players (" + players.size() + "):\n```\n");
        for (org.bukkit.entity.Player player : players) {
            list.append("• ").append(player.getName()).append("\n");
        }
        list.append("```");
        
        event.getChannel().sendMessage(list.toString()).queue();
    }
    
    protected String getCommandFromMessage(String message) {
        if (message.startsWith("!")) {
            return message.substring(1);
        } else if (message.startsWith("/")) {
            return message.substring(1);
        }
        return null;
    }
}