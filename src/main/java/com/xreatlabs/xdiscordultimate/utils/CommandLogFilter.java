package com.xreatlabs.xdiscordultimate.utils;

import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Decides which player commands carry passwords or private messages and must never be sent to Discord.
 */
public final class CommandLogFilter {

    private static final Set<String> PRIVATE_COMMANDS = Set.of(
        // Login plugins
        "login", "log", "l", "register", "reg", "unregister", "unreg", "changepassword", "changepass",
        "changepw", "cp", "authme", "email", "premium", "cracked", "2fa", "totp", "nlogin", "openlogin", "pin",
        // Private messages
        "msg", "m", "tell", "t", "w", "whisper", "pm", "dm", "message", "emsg", "etell", "ewhisper",
        "r", "reply", "er", "ereply", "mail", "teammsg", "tm",
        // This plugin: the code links an account
        "verify"
    );

    private static final Pattern CONSOLE_LINE = Pattern.compile(
        "(issued server command: )/?(\\S+)(.*)", Pattern.DOTALL);

    private static final Pattern IP_ADDRESS = Pattern.compile(
        "(?<![\\w.])\\d{1,3}(?:\\.\\d{1,3}){3}(?![\\w.]*\\w)"
            + "|(?<![\\w:])(?:[0-9a-f]{1,4}:){7}[0-9a-f]{1,4}(?![\\w:])"
            + "|(?<![\\w:])(?:[0-9a-f]{1,4}(?::[0-9a-f]{1,4})*)?::(?:[0-9a-f]{1,4}(?::[0-9a-f]{1,4})*)?(?![\\w:])",
        Pattern.CASE_INSENSITIVE);

    private CommandLogFilter() {
    }

    /**
     * Get the lower-case command name, without the slash or a "plugin:" namespace.
     */
    public static String baseCommand(String command) {
        if (command == null) return "";
        String name = command.trim();
        if (name.startsWith("/")) name = name.substring(1);
        name = name.trim().split("\\s", 2)[0];
        int namespace = name.lastIndexOf(':');
        if (namespace >= 0) name = name.substring(namespace + 1);
        return name.toLowerCase(Locale.ROOT);
    }

    public static boolean isPrivate(String command) {
        return PRIVATE_COMMANDS.contains(baseCommand(command));
    }

    /**
     * Whether a player command may be written to the Discord log channel.
     */
    public static boolean shouldLog(String command, Collection<String> ignoredCommands) {
        String base = baseCommand(command);
        if (base.isEmpty() || PRIVATE_COMMANDS.contains(base)) return false;
        return (ignoredCommands == null ? List.<String>of() : ignoredCommands).stream()
            .noneMatch(ignored -> baseCommand(ignored).equals(base));
    }

    /**
     * Hide the arguments of a private command. Other commands are returned unchanged.
     */
    public static String redact(String command) {
        return isPrivate(command) ? baseCommand(command) + " [hidden]" : command;
    }

    /** Replace IP addresses, for commands such as /ban-ip. */
    public static String withoutAddresses(String text) {
        return IP_ADDRESS.matcher(text).replaceAll("[IP address]");
    }

    /**
     * Hide the arguments of private commands in a server console line.
     */
    public static String redactConsoleLine(String line) {
        if (line == null) return null;
        Matcher matcher = CONSOLE_LINE.matcher(line);
        if (!matcher.find() || !isPrivate(matcher.group(2)) || matcher.group(3).trim().isEmpty()) {
            return line;
        }
        return line.substring(0, matcher.start(3)) + " [hidden]";
    }
}
