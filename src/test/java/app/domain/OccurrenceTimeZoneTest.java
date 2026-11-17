package app.domain;

import static app.domain.TestTasks.d;
import static app.domain.TestTasks.task;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.List;
import org.junit.jupiter.api.Test;

/** US DST 2026: clocks spring forward 2026-03-08 02:00 and fall back 2026-11-01 02:00. */
class OccurrenceTimeZoneTest {

    private static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
    private static final ZoneOffset EST = ZoneOffset.ofHours(-5);
    private static final ZoneOffset EDT = ZoneOffset.ofHours(-4);

    private final RecurrenceEngine engine = new RecurrenceEngine();

    private List<ZonedDateTime> starts(Schedule schedule, String from, String to) {
        return engine.occurrences(task(schedule), d(from), d(to)).stream()
                .map(o -> o.start(NEW_YORK).orElseThrow())
                .toList();
    }

    @Test
    void dailySeriesKeepsWallClockTimeAcrossSpringForward() {
        Schedule schedule = Schedule.repeating(d("2026-03-06"), LocalTime.of(9, 0), Recurrence.daily());

        List<ZonedDateTime> starts = starts(schedule, "2026-03-06", "2026-03-10");

        assertThat(starts).hasSize(5).allSatisfy(s -> assertThat(s.toLocalTime()).isEqualTo(LocalTime.of(9, 0)));
        assertThat(starts).extracting(ZonedDateTime::getOffset).containsExactly(EST, EST, EDT, EDT, EDT);
        assertThat(Duration.between(starts.get(1), starts.get(2))).isEqualTo(Duration.ofHours(23));
    }

    @Test
    void dailySeriesKeepsWallClockTimeAcrossFallBack() {
        Schedule schedule = Schedule.repeating(d("2026-10-30"), LocalTime.of(9, 0), Recurrence.daily());

        List<ZonedDateTime> starts = starts(schedule, "2026-10-30", "2026-11-03");

        assertThat(starts).hasSize(5).allSatisfy(s -> assertThat(s.toLocalTime()).isEqualTo(LocalTime.of(9, 0)));
        assertThat(starts).extracting(ZonedDateTime::getOffset).containsExactly(EDT, EDT, EST, EST, EST);
        assertThat(Duration.between(starts.get(1), starts.get(2))).isEqualTo(Duration.ofHours(25));
    }

    @Test
    void weeklySeriesOnTransitionDaysProducesExactlyOneOccurrenceEach() {
        Schedule sundays = Schedule.repeating(d("2026-03-01"), LocalTime.of(1, 30), Recurrence.weekly(java.time.DayOfWeek.SUNDAY));

        assertThat(starts(sundays, "2026-03-01", "2026-11-08"))
                .filteredOn(s -> s.toLocalDate().equals(d("2026-03-08")) || s.toLocalDate().equals(d("2026-11-01")))
                .hasSize(2);
    }

    @Test
    void timeInSpringForwardGapShiftsForwardByGapLength() {
        Schedule schedule = Schedule.repeating(d("2026-03-07"), LocalTime.of(2, 30), Recurrence.daily());

        List<ZonedDateTime> starts = starts(schedule, "2026-03-07", "2026-03-09");

        assertThat(starts.get(1).toLocalTime()).isEqualTo(LocalTime.of(3, 30));
        assertThat(starts.get(1).getOffset()).isEqualTo(EDT);
        assertThat(starts.get(2).toLocalTime()).isEqualTo(LocalTime.of(2, 30));
    }

    @Test
    void timeInFallBackOverlapUsesEarlierOffset() {
        Schedule schedule = Schedule.once(d("2026-11-01"), LocalTime.of(1, 30));

        assertThat(starts(schedule, "2026-11-01", "2026-11-01")).singleElement()
                .satisfies(s -> assertThat(s.getOffset()).isEqualTo(EDT));
    }

    @Test
    void endIsStartPlusElapsedDuration() {
        Task task = task(1, Schedule.once(d("2026-11-01"), LocalTime.of(1, 0)), Duration.ofHours(2));

        Occurrence occurrence = engine.occurrences(task, d("2026-11-01"), d("2026-11-01")).getFirst();
        ZonedDateTime start = occurrence.start(NEW_YORK).orElseThrow();
        ZonedDateTime end = occurrence.end(NEW_YORK).orElseThrow();

        assertThat(Duration.between(start, end)).isEqualTo(Duration.ofHours(2));
        assertThat(end.toLocalTime()).isEqualTo(LocalTime.of(2, 0));
        assertThat(end.getOffset()).isEqualTo(EST);
    }

    @Test
    void allDayAndUnplannedOccurrencesHaveNoInstants() {
        Occurrence allDay = engine.occurrences(task(1, Schedule.once(d("2026-03-08")), Duration.ofHours(1)),
                d("2026-03-08"), d("2026-03-08")).getFirst();
        Occurrence unplanned = engine.occurrences(task(Schedule.once(d("2026-03-08"), LocalTime.NOON)),
                d("2026-03-08"), d("2026-03-08")).getFirst();

        assertThat(allDay.isAllDay()).isTrue();
        assertThat(allDay.start(NEW_YORK)).isEmpty();
        assertThat(allDay.end(NEW_YORK)).isEmpty();
        assertThat(unplanned.start(NEW_YORK)).isPresent();
        assertThat(unplanned.end(NEW_YORK)).isEmpty();
    }
}
