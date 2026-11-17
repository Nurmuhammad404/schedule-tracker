package app;

import static org.assertj.core.api.Assertions.assertThat;

import app.domain.Recurrence;
import app.domain.Schedule;
import app.domain.Task;
import app.domain.TaskDraft;
import app.infra.AppPaths;
import app.service.AgendaItem;
import app.service.DataChanged;
import app.service.undo.UndoState;
import app.testing.MutableClock;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Clock;
import java.time.ZoneId;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** End-to-end through the real wiring: executor, services, JDBC, SQLite, event bus. */
class AppContextTest {

    private static final LocalDate MAR_2 = LocalDate.of(2026, 3, 2);

    @TempDir
    Path home;

    @Test
    void servicesWorkThroughTheExecutorAgainstARealDatabase() throws Exception {
        MutableClock clock = new MutableClock(Instant.parse("2026-03-02T12:00:00Z"), ZoneId.of("Europe/Berlin"));
        List<String> eventThreads = new CopyOnWriteArrayList<>();

        try (AppContext context = AppContext.start(AppPaths.underHome(home), clock)) {
            context.bus().subscribe(DataChanged.class, e -> eventThreads.add(Thread.currentThread().getName()));

            Task task = context.executor().write(() -> context.tasks().create(new TaskDraft(null, "Gym", "",
                    Schedule.repeating(MAR_2, Recurrence.daily()), Duration.ofMinutes(45), 0))).get(5, TimeUnit.SECONDS);
            context.executor().write(() -> context.completions().toggle(task.id(), MAR_2)).get(5, TimeUnit.SECONDS);

            List<AgendaItem> agenda = context.executor().read(() -> context.tasks().agenda(MAR_2, MAR_2.plusDays(1)))
                    .get(5, TimeUnit.SECONDS);
            assertThat(agenda).extracting(AgendaItem::completed).containsExactly(true, false);
            assertThat(eventThreads).isNotEmpty().allMatch(name -> name.startsWith("app-write-"));

            context.executor().write(() -> context.undo().undo()).get(5, TimeUnit.SECONDS);
            assertThat(context.undo().state()).isEqualTo(new UndoState(true, true, "New Task", "Complete Task"));
            assertThat(context.executor().read(() -> context.stats().day(MAR_2)).get(5, TimeUnit.SECONDS).completed())
                    .isZero();
        }

        try (AppContext reopened = AppContext.start(AppPaths.underHome(home), clock)) {
            assertThat(reopened.tasks().findAll(false)).extracting(Task::title).containsExactly("Gym");
        }
    }

    @Test
    void aRunningTimerSurvivesARestart() throws Exception {
        MutableClock clock = new MutableClock(Instant.parse("2026-03-02T12:00:00Z"), ZoneId.of("Europe/Berlin"));
        Task task;
        try (AppContext context = AppContext.start(AppPaths.underHome(home), clock)) {
            task = context.tasks().create(new TaskDraft(null, "Deep work", "", Schedule.once(MAR_2), null, 0));
            context.executor().write(() -> context.timeTracking().start(task.id())).get(5, TimeUnit.SECONDS);
        }

        clock.advance(Duration.ofMinutes(42));
        try (AppContext reopened = AppContext.start(AppPaths.underHome(home), clock)) {
            var running = reopened.timeTracking().running().orElseThrow();
            assertThat(running.taskId()).isEqualTo(task.id());
            assertThat(running.duration(clock.instant())).isEqualTo(Duration.ofMinutes(42));
        }
    }

    @Test
    void closingTwiceIsHarmless() throws Exception {
        AppContext context = AppContext.start(AppPaths.underHome(home), Clock.systemUTC());

        context.close();
        context.close();
    }
}
