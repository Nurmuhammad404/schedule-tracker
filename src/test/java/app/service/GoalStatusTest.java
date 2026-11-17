package app.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import org.assertj.core.data.Offset;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class GoalStatusTest {

    private static final ZoneId ZONE = ZoneId.of("America/New_York");

    private static Instant at(String local) {
        return LocalDateTime.parse(local).atZone(ZONE).toInstant();
    }

    private static Instant monday(LocalDate date) {
        return date.atStartOfDay(ZONE).toInstant();
    }

    /** Target 5h in a regular 168-hour week: Thursday noon is exactly half way, Saturday noon ~79%. */
    @ParameterizedTest(name = "{0} after {1} tracked min -> {2}")
    @CsvSource({
            "2026-03-19T12:00, 300, ACHIEVED",
            "2026-03-19T12:00, 150, ON_TRACK",
            "2026-03-19T12:00, 60, BEHIND",
            "2026-03-19T12:00, 0, BEHIND",
            "2026-03-21T12:00, 60, AT_RISK",
            "2026-03-21T12:00, 240, ON_TRACK",
            "2026-03-16T00:00, 0, ON_TRACK",
            "2026-03-23T00:00, 299, MISSED",
            "2026-03-24T09:00, 300, ACHIEVED"})
    void evaluatesAgainstAnEvenPace(String localNow, long trackedMinutes, GoalStatus expected) {
        LocalDate week = LocalDate.of(2026, 3, 16);

        assertThat(GoalStatus.evaluate(Duration.ofHours(5), Duration.ofMinutes(trackedMinutes),
                monday(week), monday(week.plusWeeks(1)), at(localNow))).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource({"2026-03-01T23:00, 0.0", "2026-03-05T12:00, 0.503", "2026-03-09T01:00, 1.0"})
    void elapsedFractionUsesTheWeeksRealLength(String localNow, double expected) {
        // This week contains the US spring-forward, so it lasts 167 hours and Thursday noon is past half way.
        LocalDate week = LocalDate.of(2026, 3, 2);
        Instant start = monday(week);
        Instant end = monday(week.plusWeeks(1));

        assertThat(Duration.between(start, end)).isEqualTo(Duration.ofHours(167));
        assertThat(GoalStatus.elapsedFraction(start, end, at(localNow))).isCloseTo(expected, Offset.offset(0.001));
    }
}
