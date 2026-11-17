package app.service;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;

/**
 * Consecutive completed occurrences. Skipped occurrences are not generated, so they never break a
 * streak; an open occurrence today does not break it either until the day is over.
 */
public record Streak(int current, int longest) {

    public static final Streak NONE = new Streak(0, 0);

    /** @param occurrences one task's occurrences up to and including {@code today} */
    public static Streak of(List<AgendaItem> occurrences, LocalDate today) {
        List<AgendaItem> ordered = occurrences.stream()
                .filter(i -> !i.occurrence().date().isAfter(today))
                .sorted(Comparator.comparing((AgendaItem i) -> i.occurrence().date())
                        .thenComparing(i -> i.occurrence().originalDate()))
                .toList();
        int run = 0;
        int longest = 0;
        for (AgendaItem item : ordered) {
            if (item.completed()) {
                run++;
                longest = Math.max(longest, run);
            } else if (!item.occurrence().date().equals(today)) {
                run = 0;
            }
        }
        return new Streak(run, longest);
    }

    /**
     * Consecutive days, ending today, on which everything scheduled was completed. Days without
     * anything scheduled are neutral; an unfinished today is still open and does not count yet.
     *
     * @param days summaries in any order, typically ending today
     */
    public static int dayStreak(List<DaySummary> days, LocalDate today) {
        List<DaySummary> newestFirst = days.stream()
                .filter(d -> !d.date().isAfter(today))
                .sorted(Comparator.comparing(DaySummary::date).reversed())
                .toList();
        int streak = 0;
        for (DaySummary day : newestFirst) {
            if (day.scheduled() == 0) {
                continue;
            }
            if (day.completed() >= day.scheduled()) {
                streak++;
            } else if (!day.date().equals(today)) {
                break;
            }
        }
        return streak;
    }
}
