package com.xreatlabs.xdiscordultimate.modules.adminalerts;

import java.util.HashMap;
import java.util.Map;

/** Keeps the same alert from being sent again and again. */
class AlertCooldown {

    private final long millis;
    private final Map<String, long[]> sent = new HashMap<>(); // time of the last alert, alerts skipped since

    AlertCooldown(long millis) {
        this.millis = millis;
    }

    /** @return how many alerts were skipped since the last one, or -1 when this one has to wait too */
    synchronized int trySend(String alert, long now) {
        long[] last = sent.get(alert);
        if (last != null && now - last[0] < millis) {
            last[1]++;
            return -1;
        }
        if (sent.size() > 1000) sent.values().removeIf(entry -> now - entry[0] >= millis);
        sent.put(alert, new long[]{now, 0});
        return last == null ? 0 : (int) last[1];
    }
}
