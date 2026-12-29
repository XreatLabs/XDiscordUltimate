package com.xreatlabs.xdiscordultimate.utils;

import com.xreatlabs.xdiscordultimate.XDiscordUltimate;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Adds options that are new in this version to an existing config.yml. It works on the text, so the
 * comments and the layout of the file stay as they are.
 */
public final class ConfigUpdater {

    static final String VERSION_KEY = "config-version";

    /** Sections whose keys are chosen by the user, so missing default keys were removed on purpose. */
    private static final Set<String> USER_KEYS = Set.of(
        "features.role-menus.panels",
        "features.activity-roles.tiers",
        "features.announcements.scheduled",
        "features.tickets.types",
        "features.tickets.panels",
        "integrations.luckperms-role-sync.mappings");

    private static final Pattern KEY = Pattern.compile("^( *)(\"[^\"]+\"|'[^']+'|[^\\s#:'\"\\-][^:#]*):(?: +(.*))?$");
    private static final Pattern BLOCK_TEXT = Pattern.compile("[|>][+\\-0-9]*(?: +#.*)?");

    private ConfigUpdater() {
    }

    public static void update(XDiscordUltimate plugin) {
        File file = new File(plugin.getDataFolder(), "config.yml");
        try (InputStream in = plugin.getResource("config.yml")) {
            if (in == null || !file.exists()) return;
            String defaults = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            String current = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);

            List<String> added = new ArrayList<>();
            String updated = addMissing(current, defaults, added);
            if (added.isEmpty()) return;

            File backup = new File(plugin.getDataFolder(),
                "config-before-" + plugin.getDescription().getVersion() + ".yml");
            if (!backup.exists()) Files.copy(file.toPath(), backup.toPath());
            Files.write(file.toPath(), updated.getBytes(StandardCharsets.UTF_8));
            plugin.reloadConfig();
            plugin.getLogger().info("Added " + added.size() + " new options to config.yml. Your old file is saved as "
                + backup.getName() + ".");
        } catch (Exception e) {
            plugin.getLogger().log(Level.WARNING,
                "Could not add new options to config.yml. The defaults are used for them: " + e.getMessage());
        }
    }

    /**
     * Returns the current text plus every option it lacks, and lists the paths that were added.
     *
     * @throws IllegalStateException if the result would change one of the user's settings
     */
    static String addMissing(String current, String defaults, List<String> added) throws Exception {
        YamlConfiguration before = parse(current);
        String lineEnd = current.contains("\r\n") ? "\r\n" : "\n";
        List<String> lines = lines(current);
        List<String> defaultLines = lines(defaults);
        Node user = tree(lines);
        Node shipped = tree(defaultLines);

        if (!user.children.containsKey(VERSION_KEY)) keepOldDefaults(shipped, defaultLines);

        // Line number in the user's file -> lines to insert there
        Map<Integer, List<String>> inserts = new java.util.TreeMap<>(java.util.Collections.reverseOrder());
        collect(user, shipped, defaultLines, "", inserts, added);
        if (added.isEmpty()) return current;

        for (Map.Entry<Integer, List<String>> insert : inserts.entrySet()) {
            lines.addAll(insert.getKey(), insert.getValue());
        }
        String updated = String.join(lineEnd, lines) + lineEnd;

        YamlConfiguration after = parse(updated);
        for (Map.Entry<String, Object> entry : before.getValues(true).entrySet()) {
            if (entry.getValue() instanceof ConfigurationSection) continue;
            if (!entry.getValue().equals(after.get(entry.getKey()))) {
                throw new IllegalStateException("adding them would change " + entry.getKey());
            }
        }
        for (String path : added) {
            if (!after.contains(path)) throw new IllegalStateException(path + " could not be added");
        }
        return updated;
    }

    /**
     * Options missing from a config of a version before 1.4 must keep doing what they did there: a
     * module without "enabled" was off, and player activity was read from Discord.
     */
    private static void keepOldDefaults(Node shipped, List<String> defaultLines) {
        Node features = shipped.children.get("features");
        if (features != null) {
            for (Node feature : features.children.values()) setValue(feature.children.get("enabled"), "false", defaultLines);
        }
        Node discord = shipped.children.get("discord");
        Node intents = discord == null ? null : discord.children.get("intents");
        if (intents != null) setValue(intents.children.get("presences"), "true", defaultLines);
    }

    private static void setValue(Node node, String value, List<String> defaultLines) {
        if (node != null) defaultLines.set(node.start, defaultLines.get(node.start).replaceFirst(":.*$", ": " + value));
    }

    private static void collect(Node user, Node shipped, List<String> defaultLines, String path,
                                Map<Integer, List<String>> inserts, List<String> added) {
        int position = user.start + 1;
        for (Node option : shipped.children.values()) {
            String optionPath = path.isEmpty() ? option.key : path + "." + option.key;
            Node existing = user.children.get(option.key);
            if (existing != null) {
                position = existing.end;
                boolean canExtend = !existing.children.isEmpty() && !option.children.isEmpty();
                if (canExtend && !USER_KEYS.contains(optionPath)) {
                    collect(existing, option, defaultLines, optionPath, inserts, added);
                }
                continue;
            }
            int indent = user.children.isEmpty() ? user.indent + 2 : user.children.values().iterator().next().indent;
            List<String> block = inserts.computeIfAbsent(position, k -> new ArrayList<>());
            if (path.isEmpty()) block.add("");
            for (String line : defaultLines.subList(option.commentStart, option.end)) {
                block.add(line.trim().isEmpty() ? "" : " ".repeat(indent) + line.substring(Math.min(option.indent, line.length())));
            }
            added.add(optionPath);
        }
    }

    private static YamlConfiguration parse(String text) throws Exception {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(text);
        return yaml;
    }

    private static List<String> lines(String text) {
        List<String> lines = new ArrayList<>(Arrays.asList(text.split("\\r?\\n", -1)));
        while (!lines.isEmpty() && lines.get(lines.size() - 1).trim().isEmpty()) lines.remove(lines.size() - 1);
        return lines;
    }

    private static Node tree(List<String> lines) {
        Node root = new Node("", -2, -1, 0);
        Deque<Node> open = new ArrayDeque<>();
        open.push(root);
        int commentStart = -1;
        int textIndent = -1;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i);
            String trimmed = line.trim();
            int indent = line.length() - line.replaceFirst("^ +", "").length();
            if (textIndent >= 0 && (trimmed.isEmpty() || indent > textIndent)) {
                if (!trimmed.isEmpty()) markEnd(open, i + 1);
                continue;
            }
            textIndent = -1;
            if (trimmed.isEmpty()) {
                commentStart = -1;
                continue;
            }
            if (trimmed.startsWith("#")) {
                if (commentStart < 0) commentStart = i;
                continue;
            }
            Matcher key = KEY.matcher(line);
            boolean inList = trimmed.startsWith("-") || (open.peek().list && indent > open.peek().indent);
            if (key.matches() && !inList) {
                while (open.peek().indent >= indent) open.pop();
                String name = key.group(2).trim().replaceAll("^[\"']|[\"']$", "");
                Node node = new Node(name, indent, i, commentStart < 0 ? i : commentStart);
                open.peek().children.put(name, node);
                open.push(node);
                if (key.group(3) != null && BLOCK_TEXT.matcher(key.group(3).trim()).matches()) textIndent = indent;
            } else if (trimmed.startsWith("-")) {
                while (open.peek().indent > indent) open.pop();
                open.peek().list = true;
            }
            markEnd(open, i + 1);
            commentStart = -1;
        }
        return root;
    }

    private static void markEnd(Deque<Node> open, int end) {
        for (Node node : open) node.end = end;
    }

    private static final class Node {
        final String key;
        final int indent;
        final int start;
        final int commentStart;
        final Map<String, Node> children = new LinkedHashMap<>();
        int end;
        boolean list;

        Node(String key, int indent, int start, int commentStart) {
            this.key = key;
            this.indent = indent;
            this.start = start;
            this.commentStart = commentStart;
            this.end = start + 1;
        }
    }
}
