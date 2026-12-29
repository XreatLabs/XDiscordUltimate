package com.xreatlabs.xdiscordultimate.commands;

import com.xreatlabs.xdiscordultimate.XDiscordUltimate;
import com.xreatlabs.xdiscordultimate.utils.ColorUtils;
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

public class XDiscordSetupCommand implements CommandExecutor {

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
        startSetup(sender);
        return true;
    }

    private void startSetup(CommandSender sender) {
        sender.sendMessage(color("<gradient:#55FFFF:#5555FF>━━━ XDiscordUltimate Setup ━━━</gradient>"));
        sender.sendMessage(color("&7This will guide you through the initial setup."));
        sender.sendMessage(color("&7Please have the following information ready:"));
        sender.sendMessage(color("  &e- Bot Token (from Discord Developer Portal)"));
        sender.sendMessage(color("  &e- Guild ID (your server ID)"));
        sender.sendMessage(color("  &e- Chat Channel ID (main chat channel)"));
        sender.sendMessage("");
        sender.sendMessage(color("&eTo cancel at any time, type 'cancel'"));
        sender.sendMessage(color("<gradient:#55FFFF:#5555FF>━━━━━━━━━━━━━━━━━━━━━━━━━━━━</gradient>"));
        sender.sendMessage("");

        // Players and the console both support conversations; command blocks and RCON do not
        if (!(sender instanceof Conversable)) {
            sender.sendMessage(color("&cRun this command in-game or from the server console."));
        } else {
            Listener consoleInput = sender instanceof Player ? null : new ConsoleAnswers((Conversable) sender);
            if (consoleInput != null) {
                plugin.getServer().getPluginManager().registerEvents(consoleInput, plugin);
            }
            ConversationFactory factory = new ConversationFactory(plugin)
                .withModality(sender instanceof Player)
                .withPrefix(new SetupPrefix())
                .withFirstPrompt(new BotTokenPrompt())
                .withEscapeSequence("cancel")
                .withLocalEcho(false)
                .withTimeout(300)
                .addConversationAbandonedListener(event -> {
                    if (consoleInput != null) {
                        HandlerList.unregisterAll(consoleInput);
                    }
                    if (!event.gracefulExit()) {
                        sender.sendMessage(color("&cSetup cancelled or timed out."));
                    }
                });
            factory.buildConversation((Conversable) sender).begin();
        }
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

    private String color(String message) {
        return ColorUtils.parse(message);
    }

    private static final String SNOWFLAKE_PATTERN = "\\d{17,20}";

    private static class SetupPrefix implements ConversationPrefix {
        @Override
        public String getPrefix(ConversationContext context) {
            return ColorUtils.parse("&e[Setup] ");
        }
    }

    private class BotTokenPrompt extends ValidatingPrompt {

        @Override
        public String getPromptText(ConversationContext context) {
            return ColorUtils.parse("\n&eEnter your Discord Bot Token:") +
                   ColorUtils.parse("\n&7Get it from: https://discord.com/developers/applications");
        }

        @Override
        protected boolean isInputValid(ConversationContext context, String input) {
            return input != null && !input.trim().isEmpty();
        }

        @Override
        protected String getFailedValidationText(ConversationContext context, String invalidInput) {
            return ColorUtils.parse("&cBot token cannot be empty! Please try again.");
        }

        @Override
        protected Prompt acceptValidatedInput(ConversationContext context, String input) {
            context.setSessionData("botToken", input.trim());
            return new GuildIdPrompt();
        }
    }

    private class GuildIdPrompt extends ValidatingPrompt {
        @Override
        public String getPromptText(ConversationContext context) {
            return ColorUtils.parse("\n&eEnter your Guild ID (Server ID):") +
                   ColorUtils.parse("\n&7Right-click your server in Discord -> Copy ID");
        }

        @Override
        protected boolean isInputValid(ConversationContext context, String input) {
            return input != null && !input.trim().isEmpty() && input.matches(SNOWFLAKE_PATTERN);
        }

        @Override
        protected String getFailedValidationText(ConversationContext context, String invalidInput) {
            return ColorUtils.parse("&cInvalid Guild ID! Must be a numeric ID (17-20 digits)." +
                   "\n&7Tip: Enable Developer Mode in Discord Settings, then right-click and Copy ID.");
        }

        @Override
        protected Prompt acceptValidatedInput(ConversationContext context, String input) {
            context.setSessionData("guildId", input);
            return new ChatChannelIdPrompt();
        }
    }

    private class ChatChannelIdPrompt extends ValidatingPrompt {
        @Override
        public String getPromptText(ConversationContext context) {
            return ColorUtils.parse("\n&eEnter your Chat Channel ID:") +
                   ColorUtils.parse("\n&7Right-click the channel in Discord -> Copy ID");
        }

        @Override
        protected boolean isInputValid(ConversationContext context, String input) {
            return input != null && !input.trim().isEmpty() && input.matches(SNOWFLAKE_PATTERN);
        }

        @Override
        protected String getFailedValidationText(ConversationContext context, String invalidInput) {
            return ColorUtils.parse("&cInvalid Channel ID! Must be a numeric ID (17-20 digits)." +
                   "\n&7Tip: Enable Developer Mode in Discord Settings, then right-click and Copy ID.");
        }

        @Override
        protected Prompt acceptValidatedInput(ConversationContext context, String input) {
            context.setSessionData("chatChannelId", input);
            return new CompletionPrompt();
        }
    }

    private class CompletionPrompt implements Prompt {

        @Override
        public String getPromptText(ConversationContext context) {
            return "";
        }

        @Override
        public boolean blocksForInput(ConversationContext context) {
            return false;
        }

        @Override
        public Prompt acceptInput(ConversationContext context, String input) {
            try {
                String botToken = (String) context.getSessionData("botToken");
                String guildId = (String) context.getSessionData("guildId");
                String chatChannelId = (String) context.getSessionData("chatChannelId");

                plugin.getConfig().set("discord.bot-token", botToken);
                plugin.getConfig().set("discord.guild-id", guildId);
                plugin.getConfig().set("discord.channels.chat", chatChannelId);
                plugin.getConfig().set("features.chat-bridge.chat-channel-id", chatChannelId);
                plugin.saveConfig();

                context.getForWhom().sendRawMessage(color("<gradient:#55FF55:#00AA00>━━━ Setup Complete! ━━━</gradient>"));
                context.getForWhom().sendRawMessage(color("&aConfiguration saved successfully!"));
                context.getForWhom().sendRawMessage(color("&7Bot Token: &f***" +
                    (botToken.length() > 10 ? botToken.substring(botToken.length() - 6) : "***")));
                context.getForWhom().sendRawMessage(color("&7Guild ID: &f" + guildId));
                context.getForWhom().sendRawMessage(color("&7Chat Channel ID: &f" + chatChannelId));
                context.getForWhom().sendRawMessage(color(""));
                context.getForWhom().sendRawMessage(color("&eNext steps:"));
                context.getForWhom().sendRawMessage(color("  1. Restart the server to connect the bot"));
                context.getForWhom().sendRawMessage(color("  2. Verify the bot connects successfully"));
                context.getForWhom().sendRawMessage(color("  3. Use /xdiscord status to check connection"));
                context.getForWhom().sendRawMessage(color("<gradient:#55FF55:#00AA00>━━━━━━━━━━━━━━━━━━━━━━━━━</gradient>"));

            } catch (Exception e) {
                context.getForWhom().sendRawMessage(color("&cFailed to save configuration: " + e.getMessage()));
                plugin.getLogger().severe("Failed to save setup configuration: " + e.getMessage());
            }
            return Prompt.END_OF_CONVERSATION;
        }
    }
}
