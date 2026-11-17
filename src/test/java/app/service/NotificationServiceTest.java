package app.service;

import static org.assertj.core.api.Assertions.assertThat;

import app.domain.Recurrence;
import app.domain.Schedule;
import app.domain.Task;
import app.domain.TaskDraft;
import app.service.settings.AppSettings;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** ServiceFixture's clock: Monday 2026-03-02, 09:00 in New York. */
class NotificationServiceTest {

    private static final LocalDate MON = LocalDate.of(2026, 3, 2);

    private final ServiceFixture f = new ServiceFixture();
    private final List<String> shown = new ArrayList<>();
    private final NotificationService notifications = new NotificationService(f.tasks, f.stats, f.settings,
            (title, message) -> shown.add(title + " | " + message), f.clock);

    private Instant local(LocalDate date, int hour, int minute) {
        return date.atTime(hour, minute).atZone(ServiceFixture.ZONE).toInstant();
    }

    private Task timed(String title, LocalDate date, LocalTime time) {
        return f.tasks.create(new TaskDraft(null, title, "", Schedule.once(date, time), Duration.ofMinutes(30), 0));
    }

    @Test
    void remindsOnceWithinTheLeadWindow() {
        timed("Standup", MON, LocalTime.of(9, 30));

        f.clock.set(local(MON, 9, 24));
        assertThat(notifications.tick()).isEmpty();

        f.clock.set(local(MON, 9, 25));
        assertThat(notifications.tick()).containsExactly("Standup");
        assertThat(shown.getFirst()).startsWith("Standup | Starts at 9:30").endsWith("30m planned");

        f.clock.set(local(MON, 9, 27));
        assertThat(notifications.tick()).isEmpty();
    }

    @Test
    void lateLaunchStillRemindsWithinTheGracePeriodButNotAfter() {
        timed("Standup", MON, LocalTime.of(9, 30));
        timed("Earlier", MON, LocalTime.of(9, 0));

        f.clock.set(local(MON, 9, 33));
        assertThat(notifications.tick()).containsExactly("Standup");
        assertThat(shown.getFirst()).contains("Started at 9:30");
    }

    @Test
    void completedAllDayAndDisabledAreSkipped() {
        Task done = timed("Done", MON, LocalTime.of(9, 30));
        f.completions.setCompleted(done.id(), MON, true);
        f.tasks.create(new TaskDraft(null, "All day", "", Schedule.once(MON), null, 0));
        timed("Later", MON, LocalTime.of(9, 31));
        f.clock.set(local(MON, 9, 28));

        f.settings.set(AppSettings.REMINDERS_ENABLED, false);
        assertThat(notifications.tick()).isEmpty();

        f.settings.set(AppSettings.REMINDERS_ENABLED, true);
        assertThat(notifications.tick()).containsExactly("Later");
    }

    @Test
    void leadTimeIsConfigurableAndCoversJustAfterMidnight() {
        timed("Early flight", MON.plusDays(1), LocalTime.of(0, 10));
        f.settings.set(AppSettings.REMINDER_LEAD_MINUTES, 30);

        f.clock.set(local(MON, 23, 39));
        assertThat(notifications.tick()).isEmpty();
        f.clock.set(local(MON, 23, 40));
        assertThat(notifications.tick()).containsExactly("Early flight");
    }

    @Test
    void aMovedOccurrenceIsRemindedAtItsNewTime() {
        Task gym = f.tasks.create(new TaskDraft(null, "Gym", "",
                Schedule.repeating(MON, LocalTime.of(9, 30), Recurrence.daily()), null, 0));
        f.clock.set(local(MON, 9, 26));
        assertThat(notifications.tick()).containsExactly("Gym");

        f.tasks.moveOccurrence(gym.id(), MON, MON, LocalTime.of(18, 0));
        f.clock.set(local(MON, 17, 56));
        assertThat(notifications.tick()).containsExactly("Gym");
    }

    @Test
    void warnsAboutAnOverloadedDayOncePerDay() {
        f.tasks.create(new TaskDraft(null, "Marathon", "", Schedule.once(MON), Duration.ofHours(9), 0));

        assertThat(notifications.tick()).containsExactly("Today is overloaded");
        assertThat(shown.getFirst()).isEqualTo("Today is overloaded | 9h planned, 1h over your 8h daily limit.");
        assertThat(notifications.tick()).isEmpty();

        f.tasks.create(new TaskDraft(null, "Also long", "", Schedule.once(MON.plusDays(1)), Duration.ofHours(10), 0));
        f.clock.set(local(MON.plusDays(1), 8, 0));
        assertThat(notifications.tick()).containsExactly("Today is overloaded");
    }

    @Test
    void overloadWarningsCanBeTurnedOff() {
        f.tasks.create(new TaskDraft(null, "Marathon", "", Schedule.once(MON), Duration.ofHours(9), 0));
        f.settings.set(AppSettings.OVERLOAD_WARNINGS, false);

        assertThat(notifications.tick()).isEmpty();
    }

    @Test
    void reminderKeysIncludeTheStartSoRescheduledTimesCountAsNew() {
        Task task = timed("x", MON, LocalTime.of(10, 0));
        var item = f.tasks.agenda(MON, MON).getFirst();
        var due = Reminders.due(List.of(item), ServiceFixture.ZONE, local(MON, 9, 58), Duration.ofMinutes(5), Set.of(),
                Locale.US);

        assertThat(due).singleElement().extracting(Reminders.Reminder::key)
                .isEqualTo(task.id().value() + "/2026-03-02@2026-03-02T10:00");
    }
}
