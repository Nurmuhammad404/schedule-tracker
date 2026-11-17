package app.service.data;

import app.domain.Category;
import app.domain.CategoryId;
import app.domain.Completion;
import app.domain.OccurrenceOverride;
import app.domain.Recurrence;
import app.domain.RecurrenceEnd;
import app.domain.Schedule;
import app.domain.Task;
import app.domain.TaskId;
import app.domain.TimeEntry;
import app.domain.TimeEntryId;
import app.domain.WeeklyGoal;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The JSON export format, version {@value #VERSION}. Values are strings in ISO-8601 (dates, instants)
 * or "HH:mm" (times), so the file is readable and stable across Java versions. Ids and timestamps are
 * kept, which makes an import a faithful restore. Unknown fields are ignored so newer minor additions
 * still load; a newer {@code version} is rejected.
 * <p>
 * Reading validates everything before returning and reports all problems (up to {@value #MAX_PROBLEMS}),
 * each prefixed with its location, e.g. {@code tasks[3].startDate: not a date}.
 */
public final class JsonFormat {

    public static final String FORMAT = "schedule-tracker-export";
    public static final int VERSION = 1;
    static final int MAX_PROBLEMS = 50;

    private static final DateTimeFormatter HH_MM = DateTimeFormatter.ofPattern("HH:mm");
    private static final ObjectMapper MAPPER = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .setSerializationInclusion(JsonInclude.Include.NON_NULL);

    public record ExportFile(String format, Integer version, String exportedAt, String appVersion,
                             List<CategoryDto> categories, List<TaskDto> tasks, List<CompletionDto> completions,
                             List<TimeEntryDto> timeEntries, Map<String, String> settings) {
    }

    public record CategoryDto(Long id, String name, String color, Integer sortOrder, Boolean archived,
                              Integer weeklyGoalMinutes, String createdAt, String updatedAt) {
    }

    public record TaskDto(Long id, Long categoryId, String title, String notes, String startDate, String startTime,
                          Integer plannedMinutes, Integer sortOrder, Boolean archived, String createdAt,
                          String updatedAt, RecurrenceDto recurrence, List<OverrideDto> overrides) {
    }

    public record RecurrenceDto(String frequency, Integer interval, List<String> weekdays, Integer monthDay,
                                String until, Integer count) {
    }

    public record OverrideDto(String originalDate, String kind, String newDate, String newStartTime) {
    }

    public record CompletionDto(Long taskId, String occurrenceDate, String completedAt) {
    }

    public record TimeEntryDto(Long id, Long taskId, String startedAt, String endedAt, String note, String createdAt,
                               String updatedAt) {
    }

    private JsonFormat() {
    }

    // ---------- Writing ----------

    public static void write(DataSnapshot data, String appVersion, Instant exportedAt, Writer out) throws IOException {
        Map<CategoryId, Integer> goals = new HashMap<>();
        data.goals().forEach(g -> goals.put(g.categoryId(), (int) g.target().toMinutes()));
        ExportFile file = new ExportFile(FORMAT, VERSION, exportedAt.toString(), appVersion,
                data.categories().stream().map(c -> new CategoryDto(c.id().value(), c.name(), c.color(), c.sortOrder(),
                        c.archived(), goals.get(c.id()), c.createdAt().toString(), c.updatedAt().toString())).toList(),
                data.tasks().stream().map(JsonFormat::task).toList(),
                data.completions().stream().map(c -> new CompletionDto(c.taskId().value(), c.occurrenceDate().toString(),
                        c.completedAt().toString())).toList(),
                data.timeEntries().stream().map(e -> new TimeEntryDto(e.id().value(), e.taskId().value(),
                        e.startedAt().toString(), e.endedAt() == null ? null : e.endedAt().toString(),
                        e.note().isEmpty() ? null : e.note(), e.createdAt().toString(), e.updatedAt().toString())).toList(),
                new java.util.TreeMap<>(data.settings()));
        MAPPER.writeValue(out, file);
    }

    private static TaskDto task(Task t) {
        Schedule s = t.schedule();
        List<OverrideDto> overrides = s.overrides().values().stream()
                .sorted(Comparator.comparing(OccurrenceOverride::originalDate))
                .map(o -> switch (o) {
                    case OccurrenceOverride.Skip skip -> new OverrideDto(skip.originalDate().toString(), "SKIP", null, null);
                    case OccurrenceOverride.Move move -> new OverrideDto(move.originalDate().toString(), "MOVE",
                            move.newDate().toString(), move.newStartTime() == null ? null : HH_MM.format(move.newStartTime()));
                }).toList();
        return new TaskDto(t.id().value(), t.categoryId() == null ? null : t.categoryId().value(), t.title(),
                t.notes().isEmpty() ? null : t.notes(), s.startDate().toString(),
                s.startTime() == null ? null : HH_MM.format(s.startTime()),
                t.plannedDuration() == null ? null : (int) t.plannedDuration().toMinutes(), t.sortOrder(), t.archived(),
                t.createdAt().toString(), t.updatedAt().toString(), recurrence(s.recurrence()),
                overrides.isEmpty() ? null : overrides);
    }

    private static RecurrenceDto recurrence(Recurrence r) {
        String until = r.end() instanceof RecurrenceEnd.Until u ? u.date().toString() : null;
        Integer count = r.end() instanceof RecurrenceEnd.Count c ? c.occurrences() : null;
        return switch (r) {
            case Recurrence.None none -> null;
            case Recurrence.Daily d -> new RecurrenceDto("DAILY", d.interval(), null, null, until, count);
            case Recurrence.Weekly w -> new RecurrenceDto("WEEKLY", w.interval(),
                    w.orderedDays().stream().map(DayOfWeek::name).toList(), null, until, count);
            case Recurrence.MonthlyByDay m -> new RecurrenceDto("MONTHLY", m.interval(), null, m.dayOfMonth(), until, count);
        };
    }

    // ---------- Reading ----------

    /** @throws ImportRejectedException listing every problem found */
    public static DataSnapshot read(Reader in) throws IOException {
        ExportFile file;
        try {
            file = MAPPER.readValue(in, ExportFile.class);
        } catch (JsonProcessingException e) {
            String where = e.getLocation() == null ? "" : " (line " + e.getLocation().getLineNr() + ")";
            throw new ImportRejectedException(List.of("This is not a valid JSON file" + where + "."));
        }
        if (file == null || !FORMAT.equals(file.format())) {
            throw new ImportRejectedException(List.of("This is not a Schedule Tracker export."));
        }
        if (file.version() == null || file.version() < 1) {
            throw new ImportRejectedException(List.of("version: missing or invalid."));
        }
        if (file.version() > VERSION) {
            throw new ImportRejectedException(List.of(
                    "This export was made by a newer version of Schedule Tracker (format " + file.version() + ")."));
        }
        return new Reading().read(file);
    }

    /** Collects problems while mapping DTOs to domain objects. */
    private static final class Reading {
        private final List<String> problems = new ArrayList<>();

        DataSnapshot read(ExportFile file) {
            List<Category> categories = new ArrayList<>();
            List<WeeklyGoal> goals = new ArrayList<>();
            Set<Long> categoryIds = new HashSet<>();
            Set<String> categoryNames = new HashSet<>();
            List<CategoryDto> categoryDtos = list(file.categories());
            for (int i = 0; i < categoryDtos.size(); i++) {
                String at = "categories[" + i + "]";
                CategoryDto dto = categoryDtos.get(i);
                if (dto == null) {
                    problem(at, "is empty");
                    continue;
                }
                Long id = id(dto.id(), at + ".id");
                if (id != null && !categoryIds.add(id)) {
                    problem(at + ".id", "duplicates another category");
                }
                if (dto.name() != null && !categoryNames.add(dto.name().strip().toLowerCase(Locale.ROOT))) {
                    problem(at + ".name", "“" + dto.name() + "” is used by another category");
                }
                Instant created = instant(dto.createdAt(), at + ".createdAt", true);
                Instant updated = instant(dto.updatedAt(), at + ".updatedAt", true);
                if (id == null || created == null || updated == null) {
                    continue;
                }
                Category category = build(at, () -> new Category(CategoryId.of(id), dto.name(), dto.color(),
                        orZero(dto.sortOrder()), Boolean.TRUE.equals(dto.archived()), created, updated));
                if (category != null) {
                    categories.add(category);
                    if (dto.weeklyGoalMinutes() != null) {
                        WeeklyGoal goal = build(at + ".weeklyGoalMinutes",
                                () -> new WeeklyGoal(category.id(), Duration.ofMinutes(dto.weeklyGoalMinutes())));
                        if (goal != null) {
                            goals.add(goal);
                        }
                    }
                }
            }

            List<Task> tasks = new ArrayList<>();
            Set<Long> taskIds = new HashSet<>();
            List<TaskDto> taskDtos = list(file.tasks());
            for (int i = 0; i < taskDtos.size(); i++) {
                String at = "tasks[" + i + "]";
                TaskDto dto = taskDtos.get(i);
                if (dto == null) {
                    problem(at, "is empty");
                    continue;
                }
                Long id = id(dto.id(), at + ".id");
                if (id != null && !taskIds.add(id)) {
                    problem(at + ".id", "duplicates another task");
                }
                if (dto.categoryId() != null && !categoryIds.contains(dto.categoryId())) {
                    problem(at + ".categoryId", "refers to a category that is not in the file");
                }
                LocalDate start = date(dto.startDate(), at + ".startDate", true);
                LocalTime time = time(dto.startTime(), at + ".startTime");
                Recurrence recurrence = recurrence(dto.recurrence(), at + ".recurrence");
                Map<LocalDate, OccurrenceOverride> overrides = overrides(dto.overrides(), at + ".overrides");
                Instant created = instant(dto.createdAt(), at + ".createdAt", true);
                Instant updated = instant(dto.updatedAt(), at + ".updatedAt", true);
                if (id == null || start == null || recurrence == null || overrides == null || created == null || updated == null) {
                    continue;
                }
                Schedule schedule = build(at, () -> new Schedule(start, time, recurrence, overrides));
                if (schedule == null) {
                    continue;
                }
                Task task = build(at, () -> new Task(TaskId.of(id),
                        dto.categoryId() == null ? null : CategoryId.of(dto.categoryId()), dto.title(), dto.notes(),
                        schedule, dto.plannedMinutes() == null ? null : Duration.ofMinutes(dto.plannedMinutes()),
                        orZero(dto.sortOrder()), Boolean.TRUE.equals(dto.archived()), created, updated));
                if (task != null) {
                    tasks.add(task);
                }
            }

            List<Completion> completions = new ArrayList<>();
            Set<String> completionKeys = new HashSet<>();
            List<CompletionDto> completionDtos = list(file.completions());
            for (int i = 0; i < completionDtos.size(); i++) {
                String at = "completions[" + i + "]";
                CompletionDto dto = completionDtos.get(i);
                if (dto == null) {
                    problem(at, "is empty");
                    continue;
                }
                Long taskId = reference(dto.taskId(), taskIds, at + ".taskId");
                LocalDate date = date(dto.occurrenceDate(), at + ".occurrenceDate", true);
                Instant completedAt = instant(dto.completedAt(), at + ".completedAt", true);
                if (taskId == null || date == null || completedAt == null) {
                    continue;
                }
                if (!completionKeys.add(taskId + "/" + date)) {
                    problem(at, "completes the same occurrence twice");
                    continue;
                }
                completions.add(new Completion(TaskId.of(taskId), date, completedAt));
            }

            List<TimeEntry> entries = new ArrayList<>();
            Set<Long> entryIds = new HashSet<>();
            List<TimeEntryDto> entryDtos = list(file.timeEntries());
            Map<TimeEntry, String> locations = new LinkedHashMap<>();
            for (int i = 0; i < entryDtos.size(); i++) {
                String at = "timeEntries[" + i + "]";
                TimeEntryDto dto = entryDtos.get(i);
                if (dto == null) {
                    problem(at, "is empty");
                    continue;
                }
                Long id = id(dto.id(), at + ".id");
                if (id != null && !entryIds.add(id)) {
                    problem(at + ".id", "duplicates another time entry");
                }
                Long taskId = reference(dto.taskId(), taskIds, at + ".taskId");
                Instant started = instant(dto.startedAt(), at + ".startedAt", true);
                Instant ended = instant(dto.endedAt(), at + ".endedAt", false);
                Instant created = instant(dto.createdAt(), at + ".createdAt", true);
                Instant updated = instant(dto.updatedAt(), at + ".updatedAt", true);
                if (id == null || taskId == null || started == null || created == null || updated == null) {
                    continue;
                }
                TimeEntry entry = build(at, () -> new TimeEntry(TimeEntryId.of(id), TaskId.of(taskId), started, ended,
                        dto.note(), created, updated));
                if (entry != null) {
                    entries.add(entry);
                    locations.put(entry, at);
                }
            }
            checkOverlaps(entries, locations);

            Map<String, String> settings = new LinkedHashMap<>();
            if (file.settings() != null) {
                file.settings().forEach((key, value) -> {
                    if (key == null || key.isBlank() || value == null) {
                        problem("settings", "contains an empty key or value");
                    } else {
                        settings.put(key, value);
                    }
                });
            }

            if (!problems.isEmpty()) {
                throw new ImportRejectedException(problems);
            }
            return new DataSnapshot(categories, goals, tasks, completions, entries, settings);
        }

        /** Same rule as the app: entries never overlap; a running entry extends indefinitely. */
        private void checkOverlaps(List<TimeEntry> entries, Map<TimeEntry, String> locations) {
            List<TimeEntry> sorted = new ArrayList<>(entries);
            sorted.sort(Comparator.comparing(TimeEntry::startedAt));
            TimeEntry previous = null;
            for (TimeEntry entry : sorted) {
                if (previous != null && (previous.endedAt() == null || previous.endedAt().isAfter(entry.startedAt()))) {
                    problem(locations.get(entry), "overlaps " + locations.get(previous));
                }
                if (previous == null || previous.endedAt() != null
                        && (entry.endedAt() == null || entry.endedAt().isAfter(previous.endedAt()))) {
                    previous = entry;
                }
            }
        }

        private Recurrence recurrence(RecurrenceDto dto, String at) {
            if (dto == null) {
                return Recurrence.NONE;
            }
            if (dto.until() != null && dto.count() != null) {
                problem(at, "has both an until date and a count");
                return null;
            }
            RecurrenceEnd end = RecurrenceEnd.NEVER;
            if (dto.until() != null) {
                LocalDate until = date(dto.until(), at + ".until", true);
                if (until == null) {
                    return null;
                }
                end = RecurrenceEnd.until(until);
            } else if (dto.count() != null) {
                RecurrenceEnd counted = build(at + ".count", () -> RecurrenceEnd.count(dto.count()));
                if (counted == null) {
                    return null;
                }
                end = counted;
            }
            int interval = dto.interval() == null ? 1 : dto.interval();
            RecurrenceEnd finalEnd = end;
            String frequency = dto.frequency() == null ? "" : dto.frequency();
            return switch (frequency) {
                case "DAILY" -> build(at, () -> new Recurrence.Daily(interval, finalEnd));
                case "WEEKLY" -> {
                    EnumSet<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
                    for (String day : list(dto.weekdays())) {
                        try {
                            days.add(DayOfWeek.valueOf(day));
                        } catch (IllegalArgumentException | NullPointerException e) {
                            problem(at + ".weekdays", "“" + day + "” is not a weekday");
                            yield null;
                        }
                    }
                    yield build(at, () -> new Recurrence.Weekly(interval, days, finalEnd));
                }
                case "MONTHLY" -> dto.monthDay() == null ? missing(at + ".monthDay")
                        : build(at, () -> new Recurrence.MonthlyByDay(interval, dto.monthDay(), finalEnd));
                default -> {
                    problem(at + ".frequency", "must be DAILY, WEEKLY or MONTHLY");
                    yield null;
                }
            };
        }

        private Map<LocalDate, OccurrenceOverride> overrides(List<OverrideDto> dtos, String at) {
            Map<LocalDate, OccurrenceOverride> result = new HashMap<>();
            boolean ok = true;
            List<OverrideDto> list = list(dtos);
            for (int i = 0; i < list.size(); i++) {
                String path = at + "[" + i + "]";
                OverrideDto dto = list.get(i);
                LocalDate original = dto == null ? null : date(dto.originalDate(), path + ".originalDate", true);
                if (original == null) {
                    ok = false;
                    continue;
                }
                OccurrenceOverride override = switch (dto.kind() == null ? "" : dto.kind()) {
                    case "SKIP" -> OccurrenceOverride.skip(original);
                    case "MOVE" -> {
                        LocalDate newDate = date(dto.newDate(), path + ".newDate", true);
                        LocalTime newTime = time(dto.newStartTime(), path + ".newStartTime");
                        yield newDate == null ? null : build(path, () -> OccurrenceOverride.move(original, newDate, newTime));
                    }
                    default -> {
                        problem(path + ".kind", "must be SKIP or MOVE");
                        yield null;
                    }
                };
                if (override == null) {
                    ok = false;
                } else if (result.put(original, override) != null) {
                    problem(path, "overrides the same occurrence twice");
                    ok = false;
                }
            }
            return ok ? result : null;
        }

        private <T> T build(String at, Supplier<T> constructor) {
            try {
                return constructor.get();
            } catch (IllegalArgumentException | NullPointerException e) {
                problem(at, e.getMessage() == null ? "is incomplete" : e.getMessage());
                return null;
            }
        }

        private Long id(Long value, String at) {
            if (value == null || value <= 0) {
                problem(at, "must be a positive number");
                return null;
            }
            return value;
        }

        private Long reference(Long value, Set<Long> known, String at) {
            if (value == null) {
                problem(at, "is missing");
                return null;
            }
            if (!known.contains(value)) {
                problem(at, "refers to a task that is not in the file");
                return null;
            }
            return value;
        }

        private LocalDate date(String value, String at, boolean required) {
            if (value == null) {
                return required ? missing(at) : null;
            }
            try {
                return LocalDate.parse(value);
            } catch (RuntimeException e) {
                problem(at, "“" + value + "” is not a date (YYYY-MM-DD)");
                return null;
            }
        }

        private LocalTime time(String value, String at) {
            if (value == null) {
                return null;
            }
            try {
                return LocalTime.parse(value, HH_MM);
            } catch (RuntimeException e) {
                problem(at, "“" + value + "” is not a time (HH:mm)");
                return null;
            }
        }

        private Instant instant(String value, String at, boolean required) {
            if (value == null) {
                return required ? missing(at) : null;
            }
            try {
                return Instant.parse(value);
            } catch (RuntimeException e) {
                problem(at, "“" + value + "” is not a timestamp");
                return null;
            }
        }

        private <T> T missing(String at) {
            problem(at, "is missing");
            return null;
        }

        private void problem(String at, String message) {
            if (problems.size() < MAX_PROBLEMS) {
                problems.add(at + ": " + message);
            }
        }

        private static <T> List<T> list(List<T> value) {
            return value == null ? List.of() : value;
        }

        private static int orZero(Integer value) {
            return value == null ? 0 : value;
        }
    }
}
