package com.xreatlabs.xdiscordultimate.utils;

import org.bukkit.Bukkit;

import java.util.Locale;

/**
 * Server tick rate. Values are negative when the server software does not report them.
 */
public final class ServerPerformance {

    public static final double UNKNOWN = -1;

    private ServerPerformance() {
    }

    /** Ticks per second over the last minute, at most 20. */
    public static double tps() {
        Object server = Bukkit.getServer();
        double[] tps = null;
        try {
            tps = (double[]) server.getClass().getMethod("getTPS").invoke(server); // Paper
        } catch (ReflectiveOperationException | RuntimeException notPaper) {
            try {
                Object handle = server.getClass().getMethod("getServer").invoke(server);
                tps = (double[]) handle.getClass().getField("recentTps").get(handle); // Spigot
            } catch (ReflectiveOperationException | RuntimeException ignored) {
            }
        }
        return tps == null || tps.length == 0 ? UNKNOWN : Math.min(20.0, tps[0]);
    }

    /** Average milliseconds the server needs for a tick. Only Paper reports this. */
    public static double mspt() {
        try {
            Object server = Bukkit.getServer();
            return ((Number) server.getClass().getMethod("getAverageTickTime").invoke(server)).doubleValue();
        } catch (ReflectiveOperationException | RuntimeException e) {
            return UNKNOWN;
        }
    }

    public static String formatTps(double tps, int decimals) {
        return tps < 0 ? "?" : String.format(Locale.ROOT, "%." + decimals + "f", tps);
    }

    public static String formatMspt(double mspt) {
        return mspt < 0 ? "Not reported by this server" : String.format(Locale.ROOT, "%.2fms", mspt);
    }

    public static String icon(double tps) {
        return tps < 0 ? "⚪" : tps >= 19 ? "🟢" : tps >= 15 ? "🟡" : "🔴";
    }
}
