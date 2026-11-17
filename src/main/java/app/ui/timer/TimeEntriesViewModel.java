package app.ui.timer;

import app.domain.Task;
import app.domain.TimeEntry;
import app.service.DataChanged;
import app.service.TimeTrackingService;
import app.ui.Formats;
import app.ui.UiSupport;
import app.ui.ViewModel;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

/** All time entries of one task, newest first, with add, edit and delete. */
public final class TimeEntriesViewModel extends ViewModel {

    private final TimeTrackingService timeTracking;
    private final Task task;
    private final Clock clock;
    private final ObservableList<TimeEntry> entries = FXCollections.observableArrayList();
    private final ReadOnlyStringWrapper total = new ReadOnlyStringWrapper(this, "total", "");

    public TimeEntriesViewModel(UiSupport ui, TimeTrackingService timeTracking, Task task, Clock clock) {
        super(ui);
        this.timeTracking = timeTracking;
        this.task = task;
        this.clock = clock;
        refreshOn(DataChanged.TimeEntries.class);
    }

    public Task task() {
        return task;
    }

    public ObservableList<TimeEntry> entries() {
        return entries;
    }

    /** "Total 3h 20m across 4 entries". */
    public ReadOnlyStringProperty totalProperty() {
        return total.getReadOnlyProperty();
    }

    public TimeEntryFormViewModel newEntry() {
        return new TimeEntryFormViewModel(ui, timeTracking, task.id(), clock);
    }

    public TimeEntryFormViewModel edit(TimeEntry entry) {
        return new TimeEntryFormViewModel(ui, timeTracking, entry, clock);
    }

    public void delete(TimeEntry entry) {
        perform(() -> timeTracking.delete(entry.id()));
    }

    /** "Mon, Mar 2 · 9:00 AM – 10:30 AM · 1h 30m", with "now" for a running entry. */
    public String describe(TimeEntry entry) {
        ZoneId zone = clock.getZone();
        Instant now = clock.instant();
        ZonedDateTime start = entry.startedAt().atZone(zone);
        String end = entry.isRunning() ? "now" : Formats.time(entry.endedAt().atZone(zone).toLocalTime());
        String nextDay = !entry.isRunning() && !entry.endedAt().atZone(zone).toLocalDate().equals(start.toLocalDate())
                ? " (+1 day)" : "";
        return Formats.shortDate(start.toLocalDate(), LocalDate.now(clock)) + "  ·  "
                + Formats.time(start.toLocalTime()) + " – " + end + nextDay
                + "  ·  " + Formats.duration(entry.duration(now));
    }

    @Override
    protected void refresh() {
        load(() -> {
            List<TimeEntry> list = new ArrayList<>(timeTracking.entriesForTask(task.id()));
            Collections.reverse(list);
            return list;
        }, list -> {
            entries.setAll(list);
            Duration sum = list.stream().map(e -> e.duration(clock.instant())).reduce(Duration.ZERO, Duration::plus);
            total.set(list.isEmpty() ? "No time tracked yet"
                    : String.format(Locale.ROOT, "Total %s across %d %s", Formats.duration(sum), list.size(),
                    list.size() == 1 ? "entry" : "entries"));
        });
    }
}
