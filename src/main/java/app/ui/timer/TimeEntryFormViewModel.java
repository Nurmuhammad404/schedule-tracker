package app.ui.timer;

import app.domain.QuickAddParser;
import app.domain.TaskId;
import app.domain.TimeEntry;
import app.service.OverlappingTimeException;
import app.service.TimeTrackingService;
import app.ui.Formats;
import app.ui.UiSupport;
import app.ui.ViewModel;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import javafx.beans.Observable;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;

/**
 * Add or edit one time entry as a date with start and end times. An end time earlier than the start
 * means the entry runs past midnight. A running entry keeps running; only its start and note change.
 */
public final class TimeEntryFormViewModel extends ViewModel {

    private record Span(Instant start, Instant end) {
    }

    private final TimeTrackingService timeTracking;
    private final TaskId taskId;
    private final TimeEntry original;
    private final ZoneId zone;
    private final ObjectProperty<LocalDate> date = new SimpleObjectProperty<>(this, "date");
    private final StringProperty startText = new SimpleStringProperty(this, "startText", "");
    private final StringProperty endText = new SimpleStringProperty(this, "endText", "");
    private final StringProperty note = new SimpleStringProperty(this, "note", "");
    private final ReadOnlyStringWrapper problem = new ReadOnlyStringWrapper(this, "problem", "");
    private final ReadOnlyStringWrapper hint = new ReadOnlyStringWrapper(this, "hint", "");
    private final ReadOnlyBooleanWrapper valid = new ReadOnlyBooleanWrapper(this, "valid");

    /** New entry: the last half hour, on quarter-hour boundaries. */
    public TimeEntryFormViewModel(UiSupport ui, TimeTrackingService timeTracking, TaskId taskId, Clock clock) {
        super(ui);
        this.timeTracking = timeTracking;
        this.taskId = taskId;
        this.original = null;
        this.zone = clock.getZone();
        ZonedDateTime now = clock.instant().atZone(zone);
        ZonedDateTime end = now.truncatedTo(ChronoUnit.HOURS).plusMinutes(now.getMinute() / 15 * 15);
        ZonedDateTime start = end.minusMinutes(30);
        date.set(start.toLocalDate());
        startText.set(Formats.time(start.toLocalTime()));
        endText.set(Formats.time(end.toLocalTime()));
        watch();
    }

    public TimeEntryFormViewModel(UiSupport ui, TimeTrackingService timeTracking, TimeEntry entry, Clock clock) {
        super(ui);
        this.timeTracking = timeTracking;
        this.taskId = entry.taskId();
        this.original = entry;
        this.zone = clock.getZone();
        ZonedDateTime start = entry.startedAt().atZone(zone);
        date.set(start.toLocalDate());
        startText.set(Formats.time(start.toLocalTime()));
        endText.set(entry.isRunning() ? "" : Formats.time(entry.endedAt().atZone(zone).toLocalTime()));
        note.set(entry.note());
        watch();
    }

    public boolean isNew() {
        return original == null;
    }

    /** A running entry has no end to edit. */
    public boolean isRunning() {
        return original != null && original.isRunning();
    }

    public ObjectProperty<LocalDate> dateProperty() {
        return date;
    }

    public StringProperty startTextProperty() {
        return startText;
    }

    public StringProperty endTextProperty() {
        return endText;
    }

    public StringProperty noteProperty() {
        return note;
    }

    public ReadOnlyStringProperty problemProperty() {
        return problem.getReadOnlyProperty();
    }

    /** "1h 30m", or "1h 30m, ends the next day". */
    public ReadOnlyStringProperty hintProperty() {
        return hint.getReadOnlyProperty();
    }

    public ReadOnlyBooleanProperty validProperty() {
        return valid.getReadOnlyProperty();
    }

    /**
     * Saves in the background. Completes normally when stored; on an overlap the message is shown in
     * {@link #problemProperty()} and the future fails, so the form can stay open.
     */
    public CompletableFuture<TimeEntry> save() {
        Optional<Span> span = span();
        if (span.isEmpty()) {
            return CompletableFuture.failedFuture(new IllegalStateException(problem.get()));
        }
        Span s = span.get();
        String text = note.get();
        return perform(() -> isNew()
                ? timeTracking.addManual(taskId, s.start(), s.end(), text)
                : timeTracking.update(new TimeEntry(original.id(), taskId, s.start(), s.end(), text,
                original.createdAt(), original.updatedAt())), failure -> {
            if (failure instanceof OverlappingTimeException overlap) {
                problem.set(overlap.getMessage());
                valid.set(false);
                return true;
            }
            return false;
        });
    }

    private void watch() {
        for (Observable input : new Observable[] {date, startText, endText, note}) {
            input.addListener(o -> span());
        }
        span();
    }

    private Optional<Span> span() {
        hint.set("");
        Optional<LocalTime> start = QuickAddParser.parseTime(startText.get());
        Optional<LocalTime> end = isRunning() ? Optional.empty() : QuickAddParser.parseTime(endText.get());
        String message = date.get() == null ? "Choose a date."
                : start.isEmpty() ? "Enter a start time like 9:00 or 2pm."
                : !isRunning() && end.isEmpty() ? "Enter an end time like 10:30 or 3pm."
                : !isRunning() && end.get().equals(start.get()) ? "The entry must have a length."
                : "";
        problem.set(message);
        valid.set(message.isEmpty());
        if (!message.isEmpty()) {
            return Optional.empty();
        }
        ZonedDateTime from = date.get().atTime(start.get()).atZone(zone);
        if (isRunning()) {
            hint.set("Running");
            return Optional.of(new Span(from.toInstant(), null));
        }
        boolean nextDay = end.get().isBefore(start.get());
        ZonedDateTime to = date.get().plusDays(nextDay ? 1 : 0).atTime(end.get()).atZone(zone);
        hint.set(Formats.duration(Duration.between(from, to)) + (nextDay ? ", ends the next day" : ""));
        return Optional.of(new Span(from.toInstant(), to.toInstant()));
    }
}
