package app.ui.screens.stats;

import app.service.CategoryHours;
import app.service.DataChanged;
import app.service.DaySummary;
import app.service.GoalProgress;
import app.service.HeatmapDay;
import app.service.StatsService;
import app.service.TaskStreak;
import app.service.TrendPoint;
import app.service.settings.AppSettings;
import app.service.settings.SettingChanged;
import app.service.settings.SettingsService;
import app.ui.Formats;
import app.ui.UiSupport;
import app.ui.ViewModel;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.ReadOnlyObjectProperty;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleObjectProperty;

/** Assembles the Stats screen from {@link StatsService}; all computation lives in the service. */
public final class StatsViewModel extends ViewModel {

    public enum Period {
        WEEK("This Week", 1), FOUR_WEEKS("4 Weeks", 4), TWELVE_WEEKS("12 Weeks", 12);

        private final String label;
        private final int weeks;

        Period(String label, int weeks) {
            this.label = label;
            this.weeks = weeks;
        }

        public String label() {
            return label;
        }

        public int weeks() {
            return weeks;
        }
    }

    public record Snapshot(LocalDate from, LocalDate to, LocalDate today, Duration planned, Duration tracked,
                           int scheduled, int completed, int overloadedDays, Duration dailyLimit, int dayStreak,
                           List<CategoryHours> hours, List<TrendPoint> trend, TrendPoint.Granularity granularity,
                           List<HeatmapDay> heatmap, List<GoalProgress> goals, List<TaskStreak> streaks) {

        public String rangeText() {
            return Formats.dateRange(from, to);
        }

        /** "68%", or an em dash when nothing was scheduled. */
        public String completionRate() {
            return scheduled == 0 ? "—" : Math.round(100.0 * completed / scheduled) + "%";
        }
    }

    static final int HEATMAP_WEEKS = 26;
    static final int STREAK_ROWS = 8;

    private final StatsService stats;
    private final SettingsService settings;
    private final Clock clock;
    private final ObjectProperty<Period> period = new SimpleObjectProperty<>(this, "period", Period.WEEK);
    private final ReadOnlyObjectWrapper<Snapshot> snapshot = new ReadOnlyObjectWrapper<>(this, "snapshot");

    public StatsViewModel(UiSupport ui, StatsService stats, SettingsService settings, Clock clock) {
        super(ui);
        this.stats = stats;
        this.settings = settings;
        this.clock = clock;
        period.addListener((obs, old, now) -> invalidate());
        refreshOn(DataChanged.class, SettingChanged.class);
    }

    public ObjectProperty<Period> periodProperty() {
        return period;
    }

    public ReadOnlyObjectProperty<Snapshot> snapshotProperty() {
        return snapshot.getReadOnlyProperty();
    }

    @Override
    protected void refresh() {
        Period selected = period.get();
        LocalDate today = LocalDate.now(clock);
        load(() -> build(selected, today), snapshot::set);
    }

    private Snapshot build(Period selected, LocalDate today) {
        LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate from = monday.minusWeeks(selected.weeks() - 1L);
        LocalDate to = monday.plusDays(6);
        Duration limit = Duration.ofMinutes(settings.get(AppSettings.DAILY_LIMIT_MINUTES));
        TrendPoint.Granularity granularity = selected == Period.WEEK ? TrendPoint.Granularity.DAY : TrendPoint.Granularity.WEEK;

        List<DaySummary> days = stats.daily(from, to);
        return new Snapshot(from, to, today,
                days.stream().map(DaySummary::planned).reduce(Duration.ZERO, Duration::plus),
                days.stream().map(DaySummary::actual).reduce(Duration.ZERO, Duration::plus),
                days.stream().mapToInt(DaySummary::scheduled).sum(),
                days.stream().mapToInt(DaySummary::completed).sum(),
                stats.overloads(from, to, limit).size(), limit,
                stats.dayStreak(today),
                stats.hoursByCategory(from, to),
                stats.trend(from, to, granularity), granularity,
                stats.heatmap(monday.minusWeeks(HEATMAP_WEEKS - 1L), to),
                stats.goals(today),
                stats.streaks(today, STREAK_ROWS));
    }
}
