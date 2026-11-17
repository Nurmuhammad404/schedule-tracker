package app.ui.timer;

import static org.assertj.core.api.Assertions.assertThat;

import app.domain.Schedule;
import app.domain.Task;
import app.domain.TaskDraft;
import app.domain.TimeEntry;
import app.ui.UiFixture;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import org.junit.jupiter.api.Test;

class TimeEntryFormViewModelTest {

    private static final LocalDate MON = LocalDate.of(2026, 3, 2);

    private final UiFixture f = new UiFixture();
    private final Task gym = f.services.tasks.create(new TaskDraft(null, "Gym", "", Schedule.once(MON), null, 0));

    private Instant local(LocalDate date, int hour, int minute) {
        return date.atTime(hour, minute).atZone(f.services.clock.getZone()).toInstant();
    }

    @Test
    void newEntryDefaultsToTheLastHalfHourOnQuarterHours() {
        f.services.clock.set(local(MON, 9, 7));

        TimeEntryFormViewModel form = new TimeEntryFormViewModel(f.ui, f.services.timeTracking, gym.id(), f.services.clock);

        assertThat(app.domain.QuickAddParser.parseTime(form.startTextProperty().get())).contains(LocalTime.of(8, 30));
        assertThat(app.domain.QuickAddParser.parseTime(form.endTextProperty().get())).contains(LocalTime.of(9, 0));
        assertThat(form.hintProperty().get()).isEqualTo("30m");
        assertThat(form.validProperty().get()).isTrue();
    }

    @Test
    void endBeforeStartRunsPastMidnight() {
        TimeEntryFormViewModel form = new TimeEntryFormViewModel(f.ui, f.services.timeTracking, gym.id(), f.services.clock);
        form.dateProperty().set(MON.minusDays(1));
        form.startTextProperty().set("11pm");
        form.endTextProperty().set("1:30am");

        assertThat(form.hintProperty().get()).isEqualTo("2h 30m, ends the next day");
        form.save();

        TimeEntry saved = f.services.timeTracking.entriesForTask(gym.id()).getFirst();
        assertThat(saved.startedAt()).isEqualTo(local(MON.minusDays(1), 23, 0));
        assertThat(saved.endedAt()).isEqualTo(local(MON, 1, 30));
    }

    @Test
    void invalidTimesAndOverlapsAreShownInline() {
        f.services.timeTracking.addManual(gym.id(), local(MON, 8, 0), local(MON, 9, 0), "");
        TimeEntryFormViewModel form = new TimeEntryFormViewModel(f.ui, f.services.timeTracking, gym.id(), f.services.clock);
        form.dateProperty().set(MON);

        form.startTextProperty().set("soon");
        assertThat(form.problemProperty().get()).isEqualTo("Enter a start time like 9:00 or 2pm.");
        form.startTextProperty().set("8:30");
        form.endTextProperty().set("8:30");
        assertThat(form.problemProperty().get()).isEqualTo("The entry must have a length.");

        form.endTextProperty().set("8:45");
        assertThat(form.save()).isCompletedExceptionally();
        assertThat(form.problemProperty().get()).isEqualTo("This overlaps another time entry.");
        assertThat(f.errors.messageProperty().get()).isEmpty();
    }

    @Test
    void editingARunningEntryKeepsItRunning() {
        TimeEntry running = f.services.timeTracking.start(gym.id());
        f.services.clock.advance(Duration.ofMinutes(40));
        TimeEntryFormViewModel form = new TimeEntryFormViewModel(f.ui, f.services.timeTracking, running, f.services.clock);

        assertThat(form.isRunning()).isTrue();
        assertThat(form.hintProperty().get()).isEqualTo("Running");
        form.startTextProperty().set("8:45");
        form.noteProperty().set("started late");
        form.save();

        TimeEntry saved = f.services.timeTracking.running().orElseThrow();
        assertThat(saved.startedAt()).isEqualTo(local(MON, 8, 45));
        assertThat(saved.note()).isEqualTo("started late");
        assertThat(f.services.undo.state().undoLabel()).isEqualTo("Edit Time Entry");
    }
}
