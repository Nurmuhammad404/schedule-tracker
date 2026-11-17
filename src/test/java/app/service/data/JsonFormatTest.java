package app.service.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.domain.Category;
import app.domain.CategoryId;
import app.domain.Completion;
import app.domain.OccurrenceOverride;
import app.domain.Recurrence;
import app.domain.RecurrenceEnd;
import app.domain.Schedule;
import app.domain.Task;
import app.domain.TaskId;
import app.domain.TimeEntry;
import app.domain.TimeEntryId;
import app.domain.WeeklyGoal;
import java.io.StringReader;
import java.io.StringWriter;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JsonFormatTest {

    private static final Instant T = Instant.parse("2026-03-02T09:00:00.123Z");
    private static final LocalDate MON = LocalDate.of(2026, 3, 2);

    static DataSnapshot sample() {
        Category health = new Category(CategoryId.of(1), "Health", "#34C759", 0, false, T, T);
        Category old = new Category(CategoryId.of(2), "Old", "#8E8E93", 1, true, T, T.plusSeconds(60));
        Task gym = new Task(TaskId.of(10), health.id(), "Gym", "legs, then \"core\"",
                Schedule.repeating(MON, LocalTime.of(7, 0), Recurrence.everyNWeeks(2, java.util.Set.of(DayOfWeek.MONDAY,
                                DayOfWeek.THURSDAY)).withEnd(RecurrenceEnd.until(LocalDate.of(2026, 12, 31))))
                        .withOverride(OccurrenceOverride.skip(MON))
                        .withOverride(OccurrenceOverride.move(MON.plusDays(3), MON.plusDays(4), LocalTime.of(18, 30))),
                Duration.ofMinutes(90), 3, false, T, T);
        Task rent = new Task(TaskId.of(11), null, "Rent", "",
                Schedule.repeating(MON, Recurrence.monthlyOnDay(31).withEnd(RecurrenceEnd.count(12))), null, 0, false, T, T);
        Task once = new Task(TaskId.of(12), old.id(), "Dentist", "", Schedule.once(MON.plusDays(1)), Duration.ofMinutes(45),
                1, true, T, T);
        Task daily = new Task(TaskId.of(13), null, "Journal", "", Schedule.repeating(MON, Recurrence.everyNDays(3)), null,
                2, false, T, T);
        return new DataSnapshot(List.of(health, old), List.of(new WeeklyGoal(health.id(), Duration.ofHours(30))),
                List.of(gym, rent, once, daily),
                List.of(new Completion(gym.id(), MON.plusDays(3), T), new Completion(rent.id(), LocalDate.of(2026, 3, 31), T)),
                List.of(new TimeEntry(TimeEntryId.of(100), gym.id(), T, T.plusSeconds(3600), "set 1", T, T),
                        new TimeEntry(TimeEntryId.of(101), once.id(), T.plusSeconds(3600), null, "", T, T)),
                Map.of("appearance.theme", "DARK", "planning.dailyLimitMinutes", "420"));
    }

    static String json(DataSnapshot data) throws Exception {
        StringWriter out = new StringWriter();
        JsonFormat.write(data, "1.2.3", T, out);
        return out.toString();
    }

    @Test
    void roundTripsEverythingExactly() throws Exception {
        DataSnapshot original = sample();

        String text = json(original);
        DataSnapshot read = JsonFormat.read(new StringReader(text));

        assertThat(read).isEqualTo(original);
        assertThat(text).contains("\"format\" : \"schedule-tracker-export\"").contains("\"version\" : 1")
                .contains("\"appVersion\" : \"1.2.3\"").contains("\"startTime\" : \"07:00\"")
                .contains("\"weeklyGoalMinutes\" : 1800");
    }

    @Test
    void rejectsFilesThatAreNotExportsOrFromTheFuture() {
        assertThatThrownBy(() -> JsonFormat.read(new StringReader("{ nope"))).isInstanceOf(ImportRejectedException.class)
                .hasMessageStartingWith("This is not a valid JSON file");
        assertThatThrownBy(() -> JsonFormat.read(new StringReader("{\"format\":\"other\"}")))
                .hasMessage("This is not a Schedule Tracker export.");
        assertThatThrownBy(() -> JsonFormat.read(new StringReader("{\"format\":\"schedule-tracker-export\",\"version\":2}")))
                .hasMessageContaining("newer version");
    }

    @Test
    void reportsEveryProblemWithItsLocation() {
        String text = """
                {
                  "format": "schedule-tracker-export", "version": 1,
                  "categories": [
                    {"id": 1, "name": "Work", "color": "#007AFF", "createdAt": "2026-03-02T09:00:00Z", "updatedAt": "2026-03-02T09:00:00Z"},
                    {"id": 1, "name": "work", "color": "blue", "createdAt": "2026-03-02T09:00:00Z", "updatedAt": "2026-03-02T09:00:00Z"}
                  ],
                  "tasks": [
                    {"id": 5, "categoryId": 9, "title": "A", "startDate": "2026-02-30", "createdAt": "2026-03-02T09:00:00Z", "updatedAt": "2026-03-02T09:00:00Z"},
                    {"id": 6, "title": " ", "startDate": "2026-03-02", "createdAt": "2026-03-02T09:00:00Z", "updatedAt": "2026-03-02T09:00:00Z",
                     "recurrence": {"frequency": "WEEKLY", "weekdays": ["FUNDAY"]}},
                    {"id": 7, "title": "B", "startDate": "2026-03-02", "startTime": "7am", "createdAt": "yesterday", "updatedAt": "2026-03-02T09:00:00Z"},
                    {"id": 8, "title": "C", "startDate": "2026-03-02", "createdAt": "2026-03-02T09:00:00Z", "updatedAt": "2026-03-02T09:00:00Z",
                     "recurrence": {"frequency": "DAILY", "until": "2026-01-01"}}
                  ],
                  "completions": [{"taskId": 99, "occurrenceDate": "2026-03-02", "completedAt": "2026-03-02T09:00:00Z"}],
                  "timeEntries": []
                }
                """;

        assertThatThrownBy(() -> JsonFormat.read(new StringReader(text)))
                .isInstanceOfSatisfying(ImportRejectedException.class, e -> assertThat(e.problems()).containsExactly(
                        "categories[1].id: duplicates another category",
                        "categories[1].name: “work” is used by another category",
                        "categories[1]: color must be #RRGGBB but was blue",
                        "tasks[0].categoryId: refers to a category that is not in the file",
                        "tasks[0].startDate: “2026-02-30” is not a date (YYYY-MM-DD)",
                        "tasks[1].recurrence.weekdays: “FUNDAY” is not a weekday",
                        "tasks[2].startTime: “7am” is not a time (HH:mm)",
                        "tasks[2].createdAt: “yesterday” is not a timestamp",
                        "tasks[3]: Recurrence ends 2026-01-01, before start 2026-03-02",
                        "completions[0].taskId: refers to a task that is not in the file"));
    }

    @Test
    void rejectsOverlappingAndDuplicateRunningTimeEntries() throws Exception {
        DataSnapshot base = sample();
        TimeEntry overlapping = new TimeEntry(TimeEntryId.of(102), TaskId.of(10), T.plusSeconds(1800),
                T.plusSeconds(2400), "", T, T);
        DataSnapshot bad = new DataSnapshot(base.categories(), base.goals(), base.tasks(), base.completions(),
                List.of(base.timeEntries().get(0), overlapping, base.timeEntries().get(1)), base.settings());

        assertThatThrownBy(() -> JsonFormat.read(new StringReader(json(bad))))
                .isInstanceOfSatisfying(ImportRejectedException.class, e -> assertThat(e.problems())
                        .containsExactly("timeEntries[1]: overlaps timeEntries[0]"));
    }

    @Test
    void stopsListingAfterAReasonableNumberOfProblems() {
        StringBuilder tasks = new StringBuilder();
        for (int i = 0; i < 80; i++) {
            tasks.append(i == 0 ? "" : ",").append("{\"id\":").append(i + 1).append("}");
        }
        String text = "{\"format\":\"schedule-tracker-export\",\"version\":1,\"tasks\":[" + tasks + "]}";

        assertThatThrownBy(() -> JsonFormat.read(new StringReader(text)))
                .isInstanceOfSatisfying(ImportRejectedException.class,
                        e -> assertThat(e.problems()).hasSize(JsonFormat.MAX_PROBLEMS));
    }

    @Test
    void ignoresUnknownFieldsFromNewerMinorAdditions() throws Exception {
        String text = json(sample()).replace("\"format\"", "\"futureField\" : 42, \"format\"");

        assertThat(JsonFormat.read(new StringReader(text))).isEqualTo(sample());
    }
}
