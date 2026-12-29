package com.xreatlabs.xdiscordultimate.modules.serverstatus;

import com.xreatlabs.xdiscordultimate.utils.Charts;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/** Player counts of the last 24 hours, one every five minutes. */
class PlayerHistory {

    static final long STEP = 5 * 60_000L;
    private static final long KEEP = 24 * 3600_000L + STEP;

    private final File file;
    private final Deque<Charts.Sample> samples = new ArrayDeque<>();

    PlayerHistory(File file) {
        this.file = file;
        if (!file.exists()) return;
        try {
            for (String line : Files.readAllLines(file.toPath(), StandardCharsets.UTF_8)) {
                String[] parts = line.split(",");
                if (parts.length == 2) samples.add(new Charts.Sample(Long.parseLong(parts[0]), Integer.parseInt(parts[1])));
            }
        } catch (IOException | NumberFormatException e) {
            samples.clear(); // Start over, it is only a day of data
        }
    }

    /** Remember the highest count of every five minutes. */
    synchronized void add(long now, int players) throws IOException {
        Charts.Sample last = samples.peekLast();
        if (last != null && now - last.time < STEP) {
            if (players > last.value) {
                samples.removeLast();
                samples.add(new Charts.Sample(last.time, players));
            }
            return;
        }
        samples.add(new Charts.Sample(now, players));
        while (now - samples.peekFirst().time > KEEP) samples.removeFirst();

        StringBuilder text = new StringBuilder();
        for (Charts.Sample sample : samples) text.append(sample.time).append(',').append(sample.value).append('\n');
        Files.write(file.toPath(), text.toString().getBytes(StandardCharsets.UTF_8));
    }

    synchronized List<Charts.Sample> samples() {
        return new ArrayList<>(samples);
    }
}
