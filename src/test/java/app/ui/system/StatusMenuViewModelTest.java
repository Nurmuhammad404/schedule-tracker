package app.ui.system;

import static org.assertj.core.api.Assertions.assertThat;

import app.domain.Schedule;
import app.domain.Task;
import app.domain.TaskDraft;
import app.ui.UiFixture;
import java.time.Duration;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class StatusMenuViewModelTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 3, 2);

    private final UiFixture f = new UiFixture();
    private final StatusMenuViewModel vm = new StatusMenuViewModel(f.ui, f.services.timeTracking, f.services.tasks,
            f.services.stats, f.services.clock);

    @Test
    void idleTitleShowsTodaysProgress() {
        vm.activate();
        assertThat(vm.titleProperty().get()).isEqualTo("✓");

        Task a = f.services.tasks.create(new TaskDraft(null, "A", "", Schedule.once(TODAY), Duration.ofHours(1), 0));
        f.services.tasks.create(new TaskDraft(null, "B", "", Schedule.once(TODAY), null, 1));
        f.services.completions.setCompleted(a.id(), TODAY, true);

        assertThat(vm.titleProperty().get()).isEqualTo("✓ 1/2");
        assertThat(vm.timerLineProperty().get()).isEqualTo("No timer running");
        assertThat(vm.todayLineProperty().get()).isEqualTo("Today: 1 of 2 done  ·  — tracked of 1h planned");
        assertThat(vm.runningProperty().get()).isFalse();
    }

    @Test
    void runningTimerTicksInTheTitleAndCanBeStopped() {
        Task gym = f.services.tasks.create(new TaskDraft(null, "Gym", "", Schedule.once(TODAY), null, 0));
        vm.activate();

        f.services.timeTracking.start(gym.id());
        assertThat(vm.runningProperty().get()).isTrue();
        assertThat(vm.titleProperty().get()).isEqualTo("● 0:00");

        f.services.clock.advance(Duration.ofMinutes(12).plusSeconds(34));
        vm.tick();
        assertThat(vm.titleProperty().get()).isEqualTo("● 12:34");
        assertThat(vm.timerLineProperty().get()).isEqualTo("Timer: Gym  ·  12:34");

        vm.stopTimer();
        assertThat(vm.runningProperty().get()).isFalse();
        assertThat(vm.titleProperty().get()).isEqualTo("✓ 0/1");
    }
}
