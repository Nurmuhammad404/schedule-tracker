package app.service;

import app.domain.RecurrenceEngine;
import app.service.undo.UndoManager;
import app.testing.MutableClock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** All services wired to in-memory fakes, recording every published event. */
public final class ServiceFixture {

    public static final ZoneId ZONE = ZoneId.of("America/New_York");
    public static final Instant T0 = Instant.parse("2026-03-02T14:00:00Z");

    public final MutableClock clock = new MutableClock(T0, ZONE);
    public final FakeDatabase db = new FakeDatabase(clock);
    public final EventBus bus = new EventBus();
    public final UndoManager undo = new UndoManager(bus);
    public final RecurrenceEngine engine = new RecurrenceEngine();
    public final List<Object> events = new CopyOnWriteArrayList<>();
    /** Whether a transaction was still open when each event was delivered. */
    public final List<Boolean> deliveredInsideTransaction = new CopyOnWriteArrayList<>();

    public final TaskService tasks = new TaskService(db.tx, db.tasks, db.completions, db.timeEntries, engine, bus, undo);
    public final CompletionService completions = new CompletionService(db.tx, db.tasks, db.completions, engine, bus, undo, clock);
    public final CategoryService categories = new CategoryService(db.tx, db.categories, db.goals, bus);
    public final TimeTrackingService timeTracking = new TimeTrackingService(db.tx, db.timeEntries, bus, undo, clock);
    public final app.service.settings.SettingsService settings =
            new app.service.settings.SettingsService(db.tx, db.settings, bus);
    public final QuickAddService quickAdd = new QuickAddService(tasks, categories, clock);
    public final StatsService stats = new StatsService(db.tx, db.tasks, db.completions, db.timeEntries, db.categories, db.goals, engine, clock);

    public ServiceFixture() {
        bus.subscribe(Object.class, event -> {
            events.add(event);
            deliveredInsideTransaction.add(db.tx.active());
        });
    }

    public List<DataChanged> dataEvents() {
        return events.stream().filter(DataChanged.class::isInstance).map(DataChanged.class::cast).toList();
    }

    public void clearEvents() {
        events.clear();
        deliveredInsideTransaction.clear();
    }
}
