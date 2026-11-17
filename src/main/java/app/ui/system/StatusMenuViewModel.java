package app.ui.system;

import app.domain.Task;
import app.domain.TimeEntry;
import app.service.DataChanged;
import app.service.DaySummary;
import app.service.StatsService;
import app.service.TaskService;
import app.service.TimeTrackingService;
import app.ui.Formats;
import app.ui.UiSupport;
import app.ui.ViewModel;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Optional;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;

/**
 * The menu bar extra: its title shows the running timer's elapsed time, or today's progress when no
 * timer runs; its menu summarizes the timer and the day.
 */
public final class StatusMenuViewModel extends ViewModel {

    record State(TimeEntry running, String runningTitle, DaySummary today) {
    }

    private final TimeTrackingService timeTracking;
    private final TaskService tasks;
    private final StatsService stats;
    private final Clock clock;
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(this, "title", "");
    private final ReadOnlyStringWrapper timerLine = new ReadOnlyStringWrapper(this, "timerLine", "No timer running");
    private final ReadOnlyStringWrapper todayLine = new ReadOnlyStringWrapper(this, "todayLine", "");
    private final ReadOnlyBooleanWrapper running = new ReadOnlyBooleanWrapper(this, "running");
    private State state;

    public StatusMenuViewModel(UiSupport ui, TimeTrackingService timeTracking, TaskService tasks, StatsService stats,
                               Clock clock) {
        super(ui);
        this.timeTracking = timeTracking;
        this.tasks = tasks;
        this.stats = stats;
        this.clock = clock;
        refreshOn(DataChanged.class);
    }

    /** "● 12:34" while a timer runs, "✓ 3/7" otherwise ("✓" when nothing is scheduled). */
    public ReadOnlyStringProperty titleProperty() {
        return title.getReadOnlyProperty();
    }

    public ReadOnlyStringProperty timerLineProperty() {
        return timerLine.getReadOnlyProperty();
    }

    public ReadOnlyStringProperty todayLineProperty() {
        return todayLine.getReadOnlyProperty();
    }

    public ReadOnlyBooleanProperty runningProperty() {
        return running.getReadOnlyProperty();
    }

    public void stopTimer() {
        perform(timeTracking::stopAll);
    }

    /** Called once a second by the view while a timer runs, and after every refresh. */
    public void tick() {
        if (state == null) {
            return;
        }
        DaySummary day = state.today();
        if (state.running() != null) {
            String elapsed = Formats.elapsed(state.running().duration(clock.instant()));
            title.set("● " + elapsed);
            timerLine.set("Timer: " + state.runningTitle() + "  ·  " + elapsed);
        } else {
            title.set(day.scheduled() == 0 ? "✓" : "✓ " + day.completed() + "/" + day.scheduled());
            timerLine.set("No timer running");
        }
        todayLine.set("Today: " + day.completed() + " of " + day.scheduled() + " done  ·  "
                + Formats.duration(day.actual()) + " tracked of " + Formats.duration(day.planned()) + " planned");
    }

    @Override
    protected void refresh() {
        load(() -> {
            Optional<TimeEntry> entry = timeTracking.running();
            String name = entry.flatMap(e -> tasks.find(e.taskId())).map(Task::title).orElse("");
            return new State(entry.orElse(null), name, stats.day(LocalDate.now(clock)));
        }, loaded -> {
            state = loaded;
            running.set(loaded.running() != null);
            tick();
        });
    }
}
