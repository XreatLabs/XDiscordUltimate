package com.xreatlabs.xdiscordultimate.modules.announcements;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;

/** A time an announcement is sent at, such as "18:00", "sat 12:00" or "every mon, wed at 9:30". */
final class AnnouncementTime {

    private final Set<DayOfWeek> days;
    private final LocalTime time;

    private AnnouncementTime(Set<DayOfWeek> days, LocalTime time) {
        this.days = days;
        this.time = time;
    }

    /** @return null when the text is not a valid time */
    static AnnouncementTime parse(String text) {
        String[] words = text.toLowerCase(Locale.ROOT).trim().split("[\\s,]+");
        Set<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
        for (int i = 0; i < words.length - 1; i++) {
            String word = words[i];
            if (word.equals("every") || word.equals("at") || word.equals("and")) continue;
            if (word.equals("day") || word.equals("daily")) {
                days.addAll(EnumSet.allOf(DayOfWeek.class));
            } else if (word.startsWith("weekday")) {
                days.addAll(EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.FRIDAY));
            } else if (word.startsWith("weekend")) {
                days.addAll(EnumSet.range(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY));
            } else {
                DayOfWeek match = null;
                for (DayOfWeek day : DayOfWeek.values()) {
                    String name = day.name().toLowerCase(Locale.ROOT);
                    if (word.length() >= 3 && (name.startsWith(word) || word.equals(name + "s"))) match = day;
                }
                if (match == null) return null;
                days.add(match);
            }
        }
        if (days.isEmpty()) days = EnumSet.allOf(DayOfWeek.class);

        String[] parts = words[words.length - 1].split(":");
        try {
            if (parts.length != 2) return null;
            return new AnnouncementTime(days, LocalTime.of(Integer.parseInt(parts[0]), Integer.parseInt(parts[1])));
        } catch (NumberFormatException | DateTimeException e) {
            return null;
        }
    }

    /** Whether this is the minute to send it. */
    boolean matches(LocalDateTime now) {
        return days.contains(now.getDayOfWeek()) && now.getHour() == time.getHour() && now.getMinute() == time.getMinute();
    }
}
