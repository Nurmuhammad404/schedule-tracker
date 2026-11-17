package app.service.data;

import app.domain.Category;
import app.domain.CategoryId;
import app.domain.Recurrence;
import app.domain.RecurrenceEnd;
import app.domain.Task;
import app.domain.TaskId;
import app.domain.TimeEntry;
import java.io.IOException;
import java.io.Writer;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Spreadsheet-friendly CSV (RFC 4180, CRLF line ends, UTF-8). Cells that a spreadsheet would treat
 * as a formula (leading =, +, -, @, tab or CR) are prefixed with an apostrophe, so exported text such
 * as a task named "=HYPERLINK(...)" can never execute.
 */
public final class CsvExport {

    private static final DateTimeFormatter LOCAL = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private CsvExport() {
    }

    /** One row per time entry, times in {@code zone}; running entries have an empty end. */
    public static void timeEntries(DataSnapshot data, ZoneId zone, Instant now, Writer out) throws IOException {
        Map<TaskId, Task> tasks = data.tasks().stream().collect(Collectors.toMap(Task::id, Function.identity()));
        Map<CategoryId, Category> categories = data.categories().stream()
                .collect(Collectors.toMap(Category::id, Function.identity()));
        row(out, List.of("date", "start", "end", "minutes", "task", "category", "note", "running"));
        for (TimeEntry entry : data.timeEntries()) {
            Task task = tasks.get(entry.taskId());
            Category category = task == null || task.categoryId() == null ? null : categories.get(task.categoryId());
            ZonedDateTime start = entry.startedAt().atZone(zone);
            row(out, List.of(
                    start.toLocalDate().toString(),
                    LOCAL.format(start),
                    entry.endedAt() == null ? "" : LOCAL.format(entry.endedAt().atZone(zone)),
                    String.valueOf(entry.duration(now).toMinutes()),
                    task == null ? "" : task.title(),
                    category == null ? "" : category.name(),
                    entry.note(),
                    String.valueOf(entry.isRunning())));
        }
    }

    public static void tasks(DataSnapshot data, Writer out) throws IOException {
        Map<CategoryId, Category> categories = data.categories().stream()
                .collect(Collectors.toMap(Category::id, Function.identity()));
        row(out, List.of("id", "title", "category", "start_date", "start_time", "planned_minutes", "repeat",
                "archived", "notes"));
        for (Task task : data.tasks()) {
            Category category = task.categoryId() == null ? null : categories.get(task.categoryId());
            row(out, List.of(
                    String.valueOf(task.id().value()),
                    task.title(),
                    category == null ? "" : category.name(),
                    task.schedule().startDate().toString(),
                    task.schedule().startTime() == null ? "" : task.schedule().startTime().toString(),
                    task.plannedDuration() == null ? "" : String.valueOf(task.plannedDuration().toMinutes()),
                    repeat(task.schedule().recurrence()),
                    String.valueOf(task.archived()),
                    task.notes()));
        }
    }

    /** Language-neutral rule text, e.g. "WEEKLY every 2 on MONDAY,WEDNESDAY until 2026-03-31". */
    static String repeat(Recurrence recurrence) {
        String rule = switch (recurrence) {
            case Recurrence.None none -> "";
            case Recurrence.Daily d -> "DAILY every " + d.interval();
            case Recurrence.Weekly w -> "WEEKLY every " + w.interval() + " on "
                    + w.orderedDays().stream().map(Enum::name).collect(Collectors.joining(","));
            case Recurrence.MonthlyByDay m -> "MONTHLY every " + m.interval() + " on day " + m.dayOfMonth();
        };
        return rule + switch (recurrence.end()) {
            case RecurrenceEnd.Never never -> "";
            case RecurrenceEnd.Until until -> " until " + until.date();
            case RecurrenceEnd.Count count -> " for " + count.occurrences() + " times";
        };
    }

    static void row(Writer out, List<String> cells) throws IOException {
        for (int i = 0; i < cells.size(); i++) {
            if (i > 0) {
                out.write(',');
            }
            out.write(cell(cells.get(i)));
        }
        out.write("\r\n");
    }

    static String cell(String value) {
        String text = value == null ? "" : value;
        if (!text.isEmpty() && "=+-@\t\r".indexOf(text.charAt(0)) >= 0) {
            text = "'" + text;
        }
        boolean quote = text.contains(",") || text.contains("\"") || text.contains("\n") || text.contains("\r");
        return quote ? "\"" + text.replace("\"", "\"\"") + "\"" : text;
    }
}
