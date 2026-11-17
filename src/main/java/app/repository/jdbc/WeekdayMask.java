package app.repository.jdbc;

import java.time.DayOfWeek;
import java.util.EnumSet;
import java.util.Set;

/** ISO weekday bitmask as stored in recurrence_rules.weekdays: Monday = 1 << 0 ... Sunday = 1 << 6. */
final class WeekdayMask {

    private WeekdayMask() {
    }

    static int toMask(Set<DayOfWeek> days) {
        int mask = 0;
        for (DayOfWeek day : days) {
            mask |= bit(day);
        }
        return mask;
    }

    static Set<DayOfWeek> fromMask(int mask) {
        EnumSet<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
        for (DayOfWeek day : DayOfWeek.values()) {
            if ((mask & bit(day)) != 0) {
                days.add(day);
            }
        }
        return days;
    }

    private static int bit(DayOfWeek day) {
        return 1 << (day.getValue() - 1);
    }
}
