package com.xreatlabs.xdiscordultimate.modules.announcements;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * Tells which minutes of the local time have passed. When the clocks change, the hour that happens
 * twice counts once, and the minutes that are left out count at the moment of the change.
 */
final class AnnouncementClock {

    /** Lag can skip a minute, but after a long pause old announcements are not sent. */
    private static final Duration PAUSE = Duration.ofMinutes(5);
    /** Clocks go back an hour at most. More means that somebody corrected the clock of the server. */
    private static final Duration CORRECTED = Duration.ofHours(2);

    private final ZoneId zone;
    private Instant last;
    private LocalDateTime latest;

    AnnouncementClock(ZoneId zone, Instant now) {
        this.zone = zone;
        this.last = now.truncatedTo(ChronoUnit.MINUTES);
        this.latest = local(last);
    }

    List<LocalDateTime> advance(Instant time) {
        List<LocalDateTime> passed = new ArrayList<>();
        Instant now = time.truncatedTo(ChronoUnit.MINUTES);
        if (!now.isAfter(last)) {
            if (now.isBefore(last.minus(PAUSE))) {
                last = now;
                latest = local(now);
            }
            return passed;
        }
        Instant minute = last.isBefore(now.minus(PAUSE)) ? now : last.plus(1, ChronoUnit.MINUTES);
        last = now;
        for (; !minute.isAfter(now); minute = minute.plus(1, ChronoUnit.MINUTES)) {
            LocalDateTime local = local(minute);
            if (local.isBefore(latest.minus(CORRECTED))) latest = local.minusMinutes(1);
            // Usually one minute, and the whole missing hour when the clocks go forward
            for (LocalDateTime next = local(minute.minus(1, ChronoUnit.MINUTES)).plusMinutes(1);
                 !next.isAfter(local); next = next.plusMinutes(1)) {
                if (!next.isAfter(latest)) continue;
                passed.add(next);
                latest = next;
            }
        }
        return passed;
    }

    private LocalDateTime local(Instant instant) {
        return LocalDateTime.ofInstant(instant, zone);
    }
}
