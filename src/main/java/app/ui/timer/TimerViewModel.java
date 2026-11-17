package app.ui.timer;

import app.domain.Task;
import app.domain.TimeEntry;
import app.service.DataChanged;
import app.service.TaskService;
import app.service.TimeTrackingService;
import app.ui.Formats;
import app.ui.UiSupport;
import app.ui.ViewModel;
import java.time.Clock;
import java.util.Optional;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;

/**
 * The app-wide running timer. Its state lives in the database (an entry without an end), so a timer
 * started before quitting is picked up again on launch. {@link #tick()} is driven once a second by the view.
 */
public final class TimerViewModel extends ViewModel {

    record State(TimeEntry entry, String title) {
    }

    private final TimeTrackingService timeTracking;
    private final TaskService tasks;
    private final Clock clock;
    private final ReadOnlyObjectWrapper<TimeEntry> running = new ReadOnlyObjectWrapper<>(this, "running");
    private final ReadOnlyBooleanWrapper active = new ReadOnlyBooleanWrapper(this, "active");
    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(this, "title", "");
    private final ReadOnlyStringWrapper elapsed = new ReadOnlyStringWrapper(this, "elapsed", "");

    public TimerViewModel(UiSupport ui, TimeTrackingService timeTracking, TaskService tasks, Clock clock) {
        super(ui);
        this.timeTracking = timeTracking;
        this.tasks = tasks;
        this.clock = clock;
        refreshOn(DataChanged.TimeEntries.class, DataChanged.Tasks.class);
    }

    public ReadOnlyObjectProperty<TimeEntry> runningProperty() {
        return running.getReadOnlyProperty();
    }

    public ReadOnlyBooleanProperty activeProperty() {
        return active.getReadOnlyProperty();
    }

    public ReadOnlyStringProperty titleProperty() {
        return title.getReadOnlyProperty();
    }

    public ReadOnlyStringProperty elapsedProperty() {
        return elapsed.getReadOnlyProperty();
    }

    public void tick() {
        TimeEntry entry = running.get();
        elapsed.set(entry == null ? "" : Formats.elapsed(entry.duration(clock.instant())));
    }

    public void stop() {
        perform(timeTracking::stopAll);
    }

    @Override
    protected void refresh() {
        load(() -> {
            Optional<TimeEntry> entry = timeTracking.running();
            String name = entry.flatMap(e -> tasks.find(e.taskId())).map(Task::title).orElse("");
            return new State(entry.orElse(null), name);
        }, state -> {
            running.set(state.entry());
            title.set(state.title());
            active.set(state.entry() != null);
            tick();
        });
    }
}
