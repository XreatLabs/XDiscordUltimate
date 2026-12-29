package com.xreatlabs.xdiscordultimate.utils;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

/**
 * Runs console commands and collects what they print. The server console writes through Log4j,
 * so replacing System.out does not see most of the output.
 */
public final class ConsoleCommandRunner {

    // Servers with asynchronous loggers deliver lines slightly after the command returned
    private static final long COLLECT_TICKS = 3L;

    private ConsoleCommandRunner() {
    }

    /**
     * Run a command on the main thread. The callback receives the result, also on the main thread.
     */
    public static void run(Plugin plugin, String command, Consumer<Result> callback) {
        SchedulerCompat.runTask(plugin, () -> {
            Capture capture = new Capture(Thread.currentThread().getName());
            capture.attach();

            Exception failure = null;
            boolean known = false;
            try {
                known = Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
            } catch (Exception e) {
                failure = e;
            } finally {
                capture.end();
            }

            boolean finalKnown = known;
            Exception finalFailure = failure;
            Runnable finish = () -> {
                capture.detach();
                callback.accept(new Result(finalKnown, capture.text(), finalFailure));
            };

            // Do not wait for later ticks when the server is about to stop
            String base = CommandLogFilter.baseCommand(command);
            boolean stopping = base.equals("stop") || base.equals("restart") || !plugin.isEnabled();
            if (stopping) {
                finish.run();
            } else {
                SchedulerCompat.runTaskLater(plugin, finish, COLLECT_TICKS);
            }
        });
    }

    /**
     * Format output for a Discord message, within the 2000 character limit.
     */
    public static String formatForDiscord(String header, String output) {
        String clean = output.replace("```", "'''");
        int limit = 2000 - header.length() - 20;
        if (clean.length() > limit) {
            clean = clean.substring(0, limit) + "\n...";
        }
        return header + "\n```\n" + clean + "\n```";
    }

    public static final class Result {
        public final boolean knownCommand;
        public final String output;
        public final Exception error;

        Result(boolean knownCommand, String output, Exception error) {
            this.knownCommand = knownCommand;
            this.output = output;
            this.error = error;
        }

        public boolean succeeded() {
            return error == null && knownCommand;
        }

        /**
         * Discord reply for this result.
         */
        public String toDiscordMessage() {
            if (error != null) {
                Throwable cause = error.getCause() != null ? error.getCause() : error;
                return formatForDiscord("❌ Error executing command:", String.valueOf(cause.getMessage()));
            }
            if (!knownCommand) {
                return output.isEmpty() ? "❌ Unknown command" : formatForDiscord("❌ Unknown command", output);
            }
            return output.isEmpty() ? "✅ Done (no output)" : formatForDiscord("✅ Done", output);
        }
    }

    static final class Capture extends AbstractAppender {
        private static final int MAX_LINES = 200;

        private final String threadName;
        private final long startTime = System.currentTimeMillis();
        private volatile long endTime = Long.MAX_VALUE;
        private final List<String> lines = Collections.synchronizedList(new ArrayList<>());

        Capture(String threadName) {
            super("XDiscordCommandCapture-" + System.nanoTime(), null, null, true, Property.EMPTY_ARRAY);
            this.threadName = threadName;
        }

        void attach() {
            start();
            ((Logger) LogManager.getRootLogger()).addAppender(this);
        }

        void end() {
            endTime = System.currentTimeMillis();
        }

        void detach() {
            ((Logger) LogManager.getRootLogger()).removeAppender(this);
            stop();
        }

        String text() {
            synchronized (lines) {
                return String.join("\n", lines).trim();
            }
        }

        @Override
        public void append(LogEvent event) {
            if (!threadName.equals(event.getThreadName())) return;
            if (event.getTimeMillis() < startTime || event.getTimeMillis() > endTime) return;
            if (lines.size() >= MAX_LINES) return;
            lines.add(event.getMessage().getFormattedMessage()
                .replaceFirst("^System chat: ", "")
                .replaceAll("\u001B\\[[;\\d]*m", "")
                .replaceAll("§[0-9a-fk-orxA-FK-ORX]", ""));
        }
    }
}
