package com.xreatlabs.xdiscordultimate.commands;

import com.xreatlabs.xdiscordultimate.XDiscordUltimate;
import com.xreatlabs.xdiscordultimate.discord.DiscordRest;
import com.xreatlabs.xdiscordultimate.utils.ColorUtils;
import com.xreatlabs.xdiscordultimate.utils.SchedulerCompat;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.conversations.*;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.server.ServerCommandEvent;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Asks for the bot token, checks it with Discord, lets the user pick a server and a chat channel
 * from lists, and connects the bot without a restart.
 */
public class XDiscordSetupCommand implements CommandExecutor {

    private static final String LINE = "<gradient:#55FFFF:#5555FF>━━━━━━━━━━━━━━━━━━━━━━━━━━━━</gradient>";
    private static final int LISTED = 25;

    private final XDiscordUltimate plugin;

    public XDiscordSetupCommand(XDiscordUltimate plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("xdiscord.admin")) {
            plugin.getMessageManager().sendMessage(sender, "errors.no-permission");
            return true;
        }
        // Players and the console both support conversations; command blocks and RCON do not
        if (!(sender instanceof Conversable)) {
            say(sender, "&cRun this command in-game or from the server console.");
            return true;
        }
        if (((Conversable) sender).isConversing()) return true;

        say(sender, "<gradient:#55FFFF:#5555FF>━━━ XDiscordUltimate Setup ━━━</gradient>");
        say(sender, "&7You need a Discord bot. Create one at &bhttps://discord.com/developers/applications");
        say(sender, "&7Type &ecancel &7at any time to stop.");
        say(sender, LINE);
        askToken(sender);
        return true;
    }

    // ---- 1. Token ----

    private void askToken(CommandSender sender) {
        ask(sender, "&ePaste the bot token &7(Bot tab, \"Reset Token\"):", input -> {
            String token = input.trim();
            say(sender, "&7Checking the token with Discord...");
            checkBot(sender, token);
        });
    }

    private void checkBot(CommandSender sender, String token) {
        request(sender, () -> new DiscordRest(token).bot(), bot -> {
            say(sender, "&aFound the bot &f" + bot.name + "&a.");
            askIntents(sender, token, bot);
        }, error -> {
            say(sender, "&c" + error + ".");
            askToken(sender);
        });
    }

    // ---- 2. Settings in the Developer Portal ----

    private void askIntents(CommandSender sender, String token, DiscordRest.Bot bot) {
        List<String> missing = new ArrayList<>();
        for (String option : new String[]{"members", "message-content", "presences"}) {
            if (plugin.getConfig().getBoolean("discord.intents." + option) && !bot.allows(option)) missing.add(option);
        }
        if (missing.isEmpty()) {
            checkGuilds(sender, token, bot);
            return;
        }
        say(sender, "&eTurn these on at &b" + bot.portalUrl() + "&e and save:");
        for (String option : missing) say(sender, "  &7- &f" + intentName(option));
        ask(sender, "&eType &fcheck &ewhen you are done, or &fskip &eto go on without them "
            + "&7(role sync and reading Discord chat will not work):", input -> {
            if (input.equalsIgnoreCase("skip")) {
                for (String option : missing) plugin.getConfig().set("discord.intents." + option, false);
                checkGuilds(sender, token, bot);
            } else {
                checkBot(sender, token);
            }
        });
    }

    private static String intentName(String option) {
        switch (option) {
            case "members": return "Server Members Intent";
            case "message-content": return "Message Content Intent";
            default: return "Presence Intent";
        }
    }

    // ---- 3. Server ----

    private void checkGuilds(CommandSender sender, String token, DiscordRest.Bot bot) {
        request(sender, () -> new DiscordRest(token).guilds(), guilds -> {
            if (guilds.isEmpty()) {
                say(sender, "&eThe bot is not in a Discord server yet. Invite it with this link:");
                say(sender, "&b" + bot.inviteUrl());
                ask(sender, "&eType &fcheck &ewhen it has joined:", input -> checkGuilds(sender, token, bot));
            } else if (guilds.size() == 1) {
                Map.Entry<String, String> only = guilds.entrySet().iterator().next();
                say(sender, "&aUsing the Discord server &f" + only.getValue() + "&a.");
                checkChannels(sender, token, only.getKey());
            } else {
                choose(sender, "Discord server", guilds, id -> checkChannels(sender, token, id));
            }
        }, error -> {
            say(sender, "&cCould not read the bot's servers: " + error);
            ask(sender, "&eType &fcheck &eto try again:", input -> checkGuilds(sender, token, bot));
        });
    }

    // ---- 4. Chat channel ----

    private void checkChannels(CommandSender sender, String token, String guildId) {
        request(sender, () -> new DiscordRest(token).textChannels(guildId), channels -> {
            if (channels.isEmpty()) {
                ask(sender, "&eThis server has no text channels. Create one and type &fcheck&e:",
                    input -> checkChannels(sender, token, guildId));
                return;
            }
            choose(sender, "channel for Minecraft chat", channels, id -> finish(sender, token, guildId, id));
        }, error -> {
            say(sender, "&cCould not read the channels: " + error);
            ask(sender, "&eType &fcheck &eto try again:", input -> checkChannels(sender, token, guildId));
        });
    }

    private void finish(CommandSender sender, String token, String guildId, String channelId) {
        if (plugin.isConfigBroken()) {
            say(sender, "&cNothing was saved, because config.yml contains a mistake. Fix it and start the setup again.");
            return;
        }
        plugin.getConfig().set("discord.bot-token", token);
        plugin.getConfig().set("discord.guild-id", guildId);
        plugin.getConfig().set("discord.channels.chat", channelId);
        plugin.getConfig().set("features.chat-bridge.chat-channel-id", channelId);
        plugin.saveConfig();
        say(sender, "&aSaved. Connecting the bot...");

        plugin.reconnectDiscord().whenComplete((connected, failure) -> SchedulerCompat.runTask(plugin, () -> {
            if (failure != null || !connected) {
                say(sender, "&cThe bot could not connect. The console shows the reason.");
                return;
            }
            say(sender, "<gradient:#55FF55:#00AA00>━━━ The bot is online! ━━━</gradient>");
            say(sender, "&7Type &b/setup &7in Discord to turn on modules and pick their channels and roles.");
            say(sender, "&7For console access from Discord, run &b/xdiscord admin add <your Discord user ID>&7.");
        }));
    }

    // ---- Helpers ----

    /** Let the user pick from a list by number, name or ID. */
    private void choose(CommandSender sender, String what, Map<String, String> options, Consumer<String> then) {
        List<String> ids = new ArrayList<>(options.keySet());
        for (int i = 0; i < Math.min(LISTED, ids.size()); i++) {
            say(sender, "  &e" + (i + 1) + ". &f" + options.get(ids.get(i)));
        }
        if (ids.size() > LISTED) say(sender, "  &7... and " + (ids.size() - LISTED) + " more. Type the name or ID.");
        ask(sender, "&eType the number of the " + what + ":", input -> {
            String id = pick(options, input);
            if (id == null) {
                say(sender, "&cThat is not on the list.");
                choose(sender, what, options, then);
            } else {
                say(sender, "&aSelected &f" + options.get(id) + "&a.");
                then.accept(id);
            }
        });
    }

    static String pick(Map<String, String> options, String input) {
        String value = input.trim();
        if (value.startsWith("#")) value = value.substring(1);
        List<String> ids = new ArrayList<>(options.keySet());
        if (options.containsKey(value)) return value;
        for (String id : ids) {
            if (options.get(id).equalsIgnoreCase(value)) return id;
        }
        if (value.matches("\\d{1,4}")) {
            int number = Integer.parseInt(value);
            if (number >= 1 && number <= ids.size()) return ids.get(number - 1);
        }
        return null;
    }

    private interface Request<T> {
        T run() throws Exception;
    }

    /** Run a Discord request in the background and continue on the server thread. */
    private <T> void request(CommandSender sender, Request<T> request, Consumer<T> done, Consumer<String> failed) {
        SchedulerCompat.runTaskAsync(plugin, () -> {
            try {
                T result = request.run();
                SchedulerCompat.runTask(plugin, () -> done.accept(result));
            } catch (Exception e) {
                // Only these messages are written for users. Others could repeat the token.
                String message = e instanceof java.io.IOException && e.getMessage() != null
                    ? e.getMessage() : "Discord could not be reached";
                SchedulerCompat.runTask(plugin, () -> failed.accept(message));
            }
        });
    }

    private void ask(CommandSender sender, String question, Consumer<String> answer) {
        if (sender instanceof Player && !((Player) sender).isOnline()) return;
        Listener consoleInput = sender instanceof Player ? null : new ConsoleAnswers((Conversable) sender);
        if (consoleInput != null) {
            plugin.getServer().getPluginManager().registerEvents(consoleInput, plugin);
        }
        String[] given = new String[1];
        new ConversationFactory(plugin)
            .withModality(sender instanceof Player)
            .withPrefix(context -> ColorUtils.parse("&e[Setup] "))
            .withFirstPrompt(new StringPrompt() {
                @Override
                public String getPromptText(ConversationContext context) {
                    return ColorUtils.parse(question);
                }

                @Override
                public Prompt acceptInput(ConversationContext context, String input) {
                    if (input == null || input.trim().isEmpty()) return this;
                    given[0] = input.trim();
                    return END_OF_CONVERSATION;
                }
            })
            .withEscapeSequence("cancel")
            .withLocalEcho(false)
            .withTimeout(600)
            .addConversationAbandonedListener(event -> {
                if (consoleInput != null) HandlerList.unregisterAll(consoleInput);
                if (given[0] == null) {
                    say(sender, "&cSetup cancelled or timed out. Nothing was changed.");
                    plugin.reloadConfig();
                } else {
                    // The next question can only start after this conversation has ended
                    SchedulerCompat.runTask(plugin, () -> answer.accept(given[0]));
                }
            })
            .buildConversation((Conversable) sender)
            .begin();
    }

    private void say(CommandSender sender, String message) {
        sender.sendMessage(ColorUtils.parse(message));
    }

    /**
     * Paper runs every console line as a command, even during a conversation, so the answers have
     * to be picked up here. Cancelling also keeps the bot token away from command logging.
     */
    private static final class ConsoleAnswers implements Listener {
        private final Conversable console;

        ConsoleAnswers(Conversable console) {
            this.console = console;
        }

        @EventHandler(priority = EventPriority.LOWEST)
        public void onConsoleLine(ServerCommandEvent event) {
            if (event.getSender() != console || !console.isConversing()) return;
            String line = event.getCommand().trim();
            // Hosting panels stop the server by typing this into the console
            if (line.equalsIgnoreCase("stop") || line.equalsIgnoreCase("restart")) return;
            event.setCancelled(true);
            console.acceptConversationInput(line);
        }
    }
}
