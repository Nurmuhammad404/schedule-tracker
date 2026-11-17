package app.service.data;

import app.domain.Category;
import app.domain.Completion;
import app.domain.Task;
import app.domain.TimeEntry;
import app.domain.WeeklyGoal;
import java.util.List;
import java.util.Map;

/** Everything the app stores, as validated domain objects. */
public record DataSnapshot(List<Category> categories, List<WeeklyGoal> goals, List<Task> tasks,
                           List<Completion> completions, List<TimeEntry> timeEntries, Map<String, String> settings) {

    public DataSnapshot {
        categories = List.copyOf(categories);
        goals = List.copyOf(goals);
        tasks = List.copyOf(tasks);
        completions = List.copyOf(completions);
        timeEntries = List.copyOf(timeEntries);
        settings = Map.copyOf(settings);
    }

    /** "12 tasks, 3 categories, 240 completions, 96 time entries". */
    public String summary() {
        return count(tasks.size(), "task") + ", " + count(categories.size(), "category", "categories") + ", "
                + count(completions.size(), "completion") + ", " + count(timeEntries.size(), "time entry", "time entries");
    }

    private static String count(int n, String singular) {
        return count(n, singular, singular + "s");
    }

    private static String count(int n, String singular, String plural) {
        return n + " " + (n == 1 ? singular : plural);
    }
}
