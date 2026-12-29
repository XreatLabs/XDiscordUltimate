package com.xreatlabs.xdiscordultimate.utils;

import com.xreatlabs.xdiscordultimate.XDiscordUltimate;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/** Fills in the placeholders of PlaceholderAPI from any thread. */
public final class ServerPlaceholders {

    private static final Pattern PLACEHOLDER = Pattern.compile("%[^%\\s]+_[^%\\n]*%");
    private static final long TIMEOUT_SECONDS = 3;

    private ServerPlaceholders() {
    }

    /** Whether the text can hold a placeholder of PlaceholderAPI. Those have a _ after the name of the plugin. */
    public static boolean isIn(String text) {
        return text != null && PLACEHOLDER.matcher(text).find();
    }

    /**
     * Fill in the placeholders of all texts, in the same order.
     *
     * @param player whose values are used, or null for the values of the server
     */
    public static List<String> fill(XDiscordUltimate plugin, OfflinePlayer player, List<String> texts) {
        if (!plugin.isPlaceholderAPIEnabled() || texts.stream().noneMatch(ServerPlaceholders::isIn)) return texts;
        return onMainThread(plugin, () -> {
            List<String> filled = new java.util.ArrayList<>(texts);
            filled.replaceAll(text -> isIn(text) ? plugin.parsePlaceholders(text, player) : text);
            return filled;
        }, texts);
    }

    public static String fill(XDiscordUltimate plugin, OfflinePlayer player, String text) {
        return isIn(text) ? fill(plugin, player, List.of(text)).get(0) : text;
    }

    /** The text as plain text for Discord. */
    public static String withoutColors(String text) {
        return ColorUtils.parse(text).replaceAll("(?i)§[0-9a-fk-orx]", "");
    }

    /** Other plugins expect to be asked on the main thread. Returns the fallback when the server is too busy. */
    private static <T> T onMainThread(XDiscordUltimate plugin, Supplier<T> task, T fallback) {
        if (Bukkit.isPrimaryThread() || SchedulerCompat.isFolia()) return task.get();
        CompletableFuture<T> result = new CompletableFuture<>();
        try {
            SchedulerCompat.runTask(plugin, () -> {
                try {
                    if (!result.isDone()) result.complete(task.get());
                } catch (Throwable e) {
                    result.completeExceptionally(e);
                }
            });
            return result.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (Exception e) {
            result.cancel(false);
            plugin.getLogger().warning("PlaceholderAPI placeholders could not be filled in: " + e);
            return fallback;
        }
    }
}
