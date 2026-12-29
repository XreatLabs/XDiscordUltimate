package com.xreatlabs.xdiscordultimate.commands;

import com.xreatlabs.xdiscordultimate.XDiscordUltimate;
import com.xreatlabs.xdiscordultimate.modules.chatbridge.ChatBridgeModule;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

import java.util.Arrays;

/** /dreply [#number] message - answer a Discord message from Minecraft. */
public class DiscordReplyCommand implements CommandExecutor {

    private final XDiscordUltimate plugin;

    public DiscordReplyCommand(XDiscordUltimate plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player)) {
            plugin.getMessageManager().sendMessage(sender, "general.player-only");
            return true;
        }
        Player player = (Player) sender;
        ChatBridgeModule chat = plugin.getModuleManager().getModule(ChatBridgeModule.class);
        if (chat == null || !chat.isEnabled() || !chat.allowsReplies()) {
            plugin.getMessageManager().sendMessage(player, "errors.feature-disabled");
            return true;
        }
        boolean numbered = args.length > 0 && args[0].matches("#\\d{1,9}");
        int from = numbered ? 1 : 0;
        if (args.length <= from) {
            plugin.getMessageManager().sendMessage(player, "chat.reply-usage");
            return true;
        }
        String message = String.join(" ", Arrays.copyOfRange(args, from, args.length));
        if (message.startsWith("/")) {
            plugin.getMessageManager().sendMessage(player, "chat.reply-usage");
            return true;
        }
        if (!chat.replyFromGame(player, numbered ? Integer.parseInt(args[0].substring(1)) : -1, message)) {
            plugin.getMessageManager().sendMessage(player, "chat.reply-not-found");
        }
        return true;
    }
}
