package app.ui.timer;

import static org.assertj.core.api.Assertions.assertThat;

import app.domain.Schedule;
import app.domain.Task;
import app.domain.TaskDraft;
import app.domain.TimeEntry;
import app.ui.UiFixture;
import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class TimeEntriesViewModelTest {

    private static final LocalDate MON = LocalDate.of(2026, 3, 2);

    private final UiFixture f = new UiFixture();
    private final Task gym = f.services.tasks.create(new TaskDraft(null, "Gym", "", Schedule.once(MON), null, 0));
    private final TimeEntriesViewModel vm = new TimeEntriesViewModel(f.ui, f.services.timeTracking, gym, f.services.clock);

    private Instant local(LocalDate date, int hour, int minute) {
        return date.atTime(hour, minute).atZone(f.services.clock.getZone()).toInstant();
    }

    @Test
    void listsNewestFirstWithATotalAndRefreshesOnChange() {
        vm.activate();
        assertThat(vm.totalProperty().get()).isEqualTo("No time tracked yet");

        f.services.timeTracking.addManual(gym.id(), local(MON, 6, 0), local(MON, 7, 0), "");
        f.services.timeTracking.addManual(gym.id(), local(MON, 7, 30), local(MON, 8, 0), "cooldown");

        assertThat(vm.entries()).extracting(TimeEntry::note).containsExactly("cooldown", "");
        assertThat(vm.totalProperty().get()).isEqualTo("Total 1h 30m across 2 entries");

        vm.delete(vm.entries().getFirst());
        assertThat(vm.entries()).hasSize(1);
        assertThat(vm.totalProperty().get()).isEqualTo("Total 1h across 1 entry");
    }

    @Test
    void describesEntriesIncludingRunningAndOvernightOnes() {
        TimeEntry overnight = f.services.timeTracking.addManual(gym.id(), local(MON.minusDays(1), 23, 0), local(MON, 0, 30), "");
        TimeEntry running = f.services.timeTracking.start(gym.id());

        assertThat(vm.describe(overnight)).contains("(+1 day)").endsWith("1h 30m");
        assertThat(vm.describe(running)).contains("– now");
    }
}
