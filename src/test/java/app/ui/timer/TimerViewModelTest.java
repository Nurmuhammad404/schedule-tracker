package app.ui.timer;

import static org.assertj.core.api.Assertions.assertThat;

import app.domain.Schedule;
import app.domain.Task;
import app.domain.TaskDraft;
import app.ui.UiFixture;
import java.time.Duration;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class TimerViewModelTest {

    private final UiFixture f = new UiFixture();
    private final TimerViewModel vm = new TimerViewModel(f.ui, f.services.timeTracking, f.services.tasks, f.services.clock);
    private final Task gym = f.services.tasks.create(new TaskDraft(null, "Gym", "", Schedule.once(LocalDate.of(2026, 3, 2)), null, 0));

    @Test
    void followsTheRunningTimerAndTicks() {
        vm.activate();
        assertThat(vm.activeProperty().get()).isFalse();

        f.services.timeTracking.start(gym.id());
        assertThat(vm.activeProperty().get()).isTrue();
        assertThat(vm.titleProperty().get()).isEqualTo("Gym");
        assertThat(vm.elapsedProperty().get()).isEqualTo("0:00");

        f.services.clock.advance(Duration.ofMinutes(61).plusSeconds(5));
        vm.tick();
        assertThat(vm.elapsedProperty().get()).isEqualTo("1:01:05");

        vm.stop();
        assertThat(vm.activeProperty().get()).isFalse();
        assertThat(vm.elapsedProperty().get()).isEmpty();
    }

    @Test
    void picksUpATimerThatWasAlreadyRunningAtLaunch() {
        f.services.timeTracking.start(gym.id());
        f.services.clock.advance(Duration.ofMinutes(5));

        vm.activate();

        assertThat(vm.titleProperty().get()).isEqualTo("Gym");
        assertThat(vm.elapsedProperty().get()).isEqualTo("5:00");
    }
}
