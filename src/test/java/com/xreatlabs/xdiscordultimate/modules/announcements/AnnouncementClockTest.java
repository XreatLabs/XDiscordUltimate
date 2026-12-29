package com.xreatlabs.xdiscordultimate.modules.announcements;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class AnnouncementClockTest {

    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    /** All minutes the clock reports while the time runs, looking every 20 seconds. */
    private static List<LocalDateTime> run(String from, String to) {
        Instant now = Instant.parse(from);
        AnnouncementClock clock = new AnnouncementClock(BERLIN, now);
        List<LocalDateTime> minutes = new ArrayList<>();
        for (; !now.isAfter(Instant.parse(to)); now = now.plusSeconds(20)) minutes.addAll(clock.advance(now));
        return minutes;
    }

    private static long count(List<LocalDateTime> minutes, String time) {
        return minutes.stream().filter(minute -> minute.toLocalTime().equals(LocalTime.parse(time))).count();
    }

    @Test
    void theHourThatHappensTwiceCountsOnce() {
        List<LocalDateTime> minutes = run("2026-10-24T22:00:00Z", "2026-10-25T04:00:00Z");
        for (String time : new String[]{"01:30", "02:00", "02:30", "02:59", "03:00", "04:30"}) assertEquals(1, count(minutes, time), time);
        assertEquals(5 * 60, minutes.size());
    }

    @Test
    void theMissingHourIsNotSkipped() {
        List<LocalDateTime> minutes = run("2026-03-28T23:30:00Z", "2026-03-29T03:00:00Z");
        for (String time : new String[]{"01:59", "02:00", "02:30", "02:59", "03:00", "04:30"}) assertEquals(1, count(minutes, time), time);
    }

    @Test
    void shortLagIsCaughtUpButLongPausesAreNot() {
        Instant start = Instant.parse("2026-06-01T10:00:00Z");
        AnnouncementClock clock = new AnnouncementClock(BERLIN, start);
        assertEquals(List.of(), clock.advance(start.plusSeconds(30)));
        assertEquals(3, clock.advance(start.plusSeconds(180)).size());
        assertEquals(1, clock.advance(start.plusSeconds(7200)).size());
    }

    @Test
    void aCorrectedServerClockStartsAgain() {
        Instant start = Instant.parse("2026-06-01T10:00:00Z");
        AnnouncementClock clock = new AnnouncementClock(BERLIN, start);
        assertEquals(List.of(), clock.advance(start.minusSeconds(86400)));
        assertEquals(1, clock.advance(start.minusSeconds(86340)).size());
    }
}
