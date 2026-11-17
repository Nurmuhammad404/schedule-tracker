package app.domain;

import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.Month;
import java.time.MonthDay;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses lines like {@code gym every mon,wed 1.5h #health tomorrow} into a {@link QuickAdd}.
 *
 * <p>Recognized fragments may appear anywhere and are removed from the title. Rules run in a fixed
 * order (repeat, end, time, duration, date, category) and each claims its text, so later rules
 * cannot reinterpret it; e.g. the "2 weeks" in "every 2 weeks" is never read as a date. Text in
 * double quotes is always kept literally in the title.
 *
 * <p>Interpretation choices:
 * <ul>
 *   <li>Abbreviated weekdays count as dates only after on/next/this ("on sat"); full names always
 *       do. This keeps titles like "Buy sun cream" intact.</li>
 *   <li>A weekday means the next such day, today included; "next mon" excludes today.</li>
 *   <li>A month and day without a year means the next time that date comes around.</li>
 *   <li>"at 5" without am/pm means 17:00 for hours 1–6 and the morning for 7–11. Bare "5:30" is
 *       read as 24-hour time.</li>
 *   <li>Without a date, the task is placed on {@code defaultDate} (the day being viewed); relative
 *       words such as "tomorrow" are relative to {@code today}.</li>
 * </ul>
 */
public final class QuickAddParser {

    private static final String WEEKDAY = "(?:mon(?:day)?|tue(?:s(?:day)?)?|wed(?:s|nesday)?|thu(?:rs?(?:day)?)?"
            + "|fri(?:day)?|sat(?:urday)?|sun(?:day)?)";
    private static final String FULL_WEEKDAY = "(?:monday|tuesday|wednesday|thursday|friday|saturday|sunday)";
    private static final String PLURAL_WEEKDAY = "(?:mondays|tuesdays|wednesdays|thursdays|fridays|saturdays|sundays)";
    private static final String SEPARATOR = "\\s*(?:,\\s*and|,|/|&|\\+|and)\\s*";
    private static final String WEEKDAY_LIST = WEEKDAY + "(?:" + SEPARATOR + WEEKDAY + ")*";
    private static final String PLURAL_LIST = PLURAL_WEEKDAY + "(?:" + SEPARATOR + PLURAL_WEEKDAY + ")*";
    private static final String MONTH = "(?:jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|june?|july?"
            + "|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?)";
    private static final String ORDINAL = "(?:st|nd|rd|th)?";
    private static final String DATE_PREFIX = "(?:(?:on|from|starting(?:\\s+on)?|beginning|due)\\s+)?";
    private static final String DATE = DATE_PREFIX + "(?:\\d{4}-\\d{2}-\\d{2}"
            + "|" + MONTH + "\\.?\\s+\\d{1,2}" + ORDINAL + "(?:,?\\s+\\d{4})?"
            + "|\\d{1,2}" + ORDINAL + "\\s+(?:of\\s+)?" + MONTH + "\\.?(?:,?\\s+\\d{4})?"
            + "|today|tomorrow|tmrw|tmr"
            + "|in\\s+\\d+\\s+(?:days?|weeks?|months?)"
            + "|next\\s+week"
            + "|(?:on|next|this)\\s+" + WEEKDAY
            + "|" + FULL_WEEKDAY + ")";

    private static final Pattern REPEAT_INTERVAL = Pattern.compile("\\bevery\\s+(other|\\d+)\\s+(day|week|month)s?"
            + "(?:\\s+on\\s+(" + WEEKDAY_LIST + "))?(?:\\s+on\\s+(?:the\\s+)?(\\d{1,2})" + ORDINAL + ")?\\b");
    private static final Pattern REPEAT_WEEKDAYS_ONLY = Pattern.compile("\\b(?:every\\s+weekday|weekdays|every\\s+work\\s*day)\\b");
    private static final Pattern REPEAT_WEEKENDS = Pattern.compile("\\b(?:every\\s+weekend|weekends)\\b");
    private static final Pattern REPEAT_DAILY = Pattern.compile("\\b(?:every\\s*day|daily)\\b");
    private static final Pattern REPEAT_WEEKLY = Pattern.compile("\\b(?:every\\s+week|weekly)(?:\\s+on\\s+(" + WEEKDAY_LIST + "))?\\b");
    private static final Pattern REPEAT_MONTHLY = Pattern.compile("\\b(?:every\\s+month|monthly)(?:\\s+on\\s+(?:the\\s+)?(\\d{1,2})" + ORDINAL + ")?\\b");
    private static final Pattern REPEAT_MONTH_DAY = Pattern.compile("\\bevery\\s+(\\d{1,2})(?:st|nd|rd|th)\\b");
    private static final Pattern REPEAT_ON_WEEKDAYS = Pattern.compile("\\bevery\\s+(" + WEEKDAY_LIST + ")\\b");
    private static final Pattern REPEAT_PLURAL_WEEKDAYS = Pattern.compile("\\b(?:on\\s+)?(" + PLURAL_LIST + ")\\b");

    private static final Pattern END_UNTIL = Pattern.compile("\\b(?:until|till|through|thru|ending)\\s+(" + DATE + ")\\b");
    private static final Pattern END_COUNT = Pattern.compile("\\b(?:for\\s+)?(\\d+)\\s*times\\b");

    private static final Pattern TIME_MERIDIEM = Pattern.compile("\\b(?:at\\s+)?(1[0-2]|0?[1-9])(?::([0-5]\\d))?[\\s\\u00A0\\u202F]*(am|pm)\\b");
    private static final Pattern TIME_AT = Pattern.compile("\\bat\\s+([01]?\\d|2[0-3])(?::([0-5]\\d))?\\b");
    private static final Pattern TIME_24H = Pattern.compile("\\b([01]?\\d|2[0-3]):([0-5]\\d)\\b");
    private static final Pattern TIME_NAMED = Pattern.compile("\\b(?:at\\s+)?(noon|midday|midnight)\\b");

    private static final Pattern DURATION_HOURS_MINUTES = Pattern.compile(
            "\\b(?:for\\s+)?(\\d+)\\s*(?:hours?|hrs?|h)\\s*(?:and\\s+)?(\\d+)\\s*(?:minutes?|mins?|m)\\b");
    private static final Pattern DURATION_HOURS = Pattern.compile("\\b(?:for\\s+)?(\\d+(?:[.,]\\d+)?)\\s*(?:hours?|hrs?|h)\\b");
    private static final Pattern DURATION_MINUTES = Pattern.compile("\\b(?:for\\s+)?(\\d+)\\s*(?:minutes?|mins?|m)\\b");

    private static final Pattern DATE_ANYWHERE = Pattern.compile("\\b(" + DATE + ")\\b");
    private static final Pattern CATEGORY = Pattern.compile("(?<![\\p{L}\\p{N}_])#([\\p{L}\\p{N}][\\p{L}\\p{N}_-]*)");

    private static final Pattern ISO_DATE = Pattern.compile("(\\d{4})-(\\d{2})-(\\d{2})");
    private static final Pattern MONTH_FIRST = Pattern.compile("(" + MONTH + ")\\.?\\s+(\\d{1,2})" + ORDINAL + "(?:,?\\s+(\\d{4}))?");
    private static final Pattern DAY_FIRST = Pattern.compile("(\\d{1,2})" + ORDINAL + "\\s+(?:of\\s+)?(" + MONTH + ")\\.?(?:,?\\s+(\\d{4}))?");
    private static final Pattern IN_UNITS = Pattern.compile("in\\s+(\\d+)\\s+(day|week|month)s?");
    private static final Pattern WEEKDAY_TOKEN = Pattern.compile(WEEKDAY);
    private static final Pattern LEADING_PREFIX = Pattern.compile("^(?:on|from|starting|beginning|due|this)\\s+");

    private static final char CLAIMED = '\u0001';

    private QuickAddParser() {
    }

    /**
     * @param today       the actual current date, for relative words
     * @param defaultDate where the task goes when the line names no date
     * @throws QuickAddException when the line cannot become a valid task
     */
    public static QuickAdd parse(String input, LocalDate today, LocalDate defaultDate) {
        return new Run(input == null ? "" : input, today).parse(defaultDate);
    }

    /** Parses a standalone time such as "7:30pm", "19:30" or "noon", for form fields. */
    public static Optional<LocalTime> parseTime(String text) {
        try {
            Run run = new Run(text == null ? "" : text.strip(), LocalDate.EPOCH);
            LocalTime time = run.time();
            return time != null && run.remainingIsBlank() ? Optional.of(time) : Optional.empty();
        } catch (QuickAddException e) {
            return Optional.empty();
        }
    }

    /** Parses a standalone duration such as "1h 30m", "90m" or "1.5h", for form fields. */
    public static Optional<Duration> parseDuration(String text) {
        try {
            Run run = new Run(text == null ? "" : text.strip(), LocalDate.EPOCH);
            Duration duration = run.duration();
            return duration != null && run.remainingIsBlank() ? Optional.of(duration) : Optional.empty();
        } catch (QuickAddException e) {
            return Optional.empty();
        }
    }

    private enum Unit { DAY, WEEK, MONTH }

    private record RepeatSpec(Unit unit, int interval, Set<DayOfWeek> days, Integer monthDay) {
        Recurrence build(LocalDate start, RecurrenceEnd end) {
            return switch (unit) {
                case DAY -> new Recurrence.Daily(interval, end);
                case WEEK -> new Recurrence.Weekly(interval,
                        days == null || days.isEmpty() ? EnumSet.of(start.getDayOfWeek()) : days, end);
                case MONTH -> new Recurrence.MonthlyByDay(interval, monthDay == null ? start.getDayOfMonth() : monthDay, end);
            };
        }
    }

    /** One parse: a lowercase working copy in which claimed text is blanked so later rules skip it. */
    private static final class Run {
        private final String original;
        private final char[] work;
        private final boolean[] claimed;
        private final LocalDate today;
        private final List<int[]> tokenSpans = new ArrayList<>();
        private final List<QuickAdd.Kind> tokenKinds = new ArrayList<>();

        Run(String original, LocalDate today) {
            this.original = original;
            this.today = today;
            this.work = new char[original.length()];
            this.claimed = new boolean[original.length()];
            // Character-wise lowercasing keeps indices aligned with the original text.
            for (int i = 0; i < work.length; i++) {
                work[i] = Character.toLowerCase(original.charAt(i));
            }
            protectQuotes();
        }

        QuickAdd parse(LocalDate defaultDate) {
            RepeatSpec repeat = repeat();
            RecurrenceEnd end = end();
            LocalTime time = time();
            Duration duration = duration();
            LocalDate date = date();
            String category = category();

            String title = title();
            if (title.isEmpty()) {
                throw new QuickAddException("Add a title before the details.");
            }
            LocalDate start = date != null ? date : defaultDate;
            if (repeat == null && end != null) {
                throw new QuickAddException("“until” and “times” only apply to repeating tasks.");
            }
            if (end instanceof RecurrenceEnd.Until until && until.date().isBefore(start)) {
                throw new QuickAddException("The repeat ends before it starts.");
            }
            Recurrence recurrence = repeat == null ? Recurrence.NONE
                    : repeat.build(start, end == null ? RecurrenceEnd.NEVER : end);
            return new QuickAdd(title, start, time, duration, recurrence, category, tokens());
        }

        boolean remainingIsBlank() {
            for (int i = 0; i < work.length; i++) {
                if (!claimed[i] && !Character.isWhitespace(original.charAt(i))) {
                    return false;
                }
            }
            return true;
        }

        private void protectQuotes() {
            int open = -1;
            for (int i = 0; i < work.length; i++) {
                char c = original.charAt(i);
                boolean quote = c == '"' || c == '“' || c == '”';
                if (!quote) {
                    continue;
                }
                if (open < 0) {
                    open = i;
                } else {
                    for (int j = open + 1; j < i; j++) {
                        work[j] = CLAIMED;
                    }
                    claimed[open] = true;
                    claimed[i] = true;
                    work[open] = CLAIMED;
                    work[i] = CLAIMED;
                    open = -1;
                }
            }
        }

        private Matcher find(Pattern pattern) {
            Matcher matcher = pattern.matcher(new String(work));
            return matcher.find() ? matcher : null;
        }

        private void claim(Matcher matcher, QuickAdd.Kind kind) {
            for (int i = matcher.start(); i < matcher.end(); i++) {
                claimed[i] = true;
                work[i] = CLAIMED;
            }
            tokenSpans.add(new int[] {matcher.start(), matcher.end()});
            tokenKinds.add(kind);
        }

        private RepeatSpec repeat() {
            Matcher m;
            if ((m = find(REPEAT_INTERVAL)) != null) {
                int interval = m.group(1).equals("other") ? 2 : Integer.parseInt(m.group(1));
                Unit unit = Unit.valueOf(m.group(2).toUpperCase(Locale.ROOT));
                Set<DayOfWeek> days = m.group(3) == null ? null : weekdays(m.group(3));
                Integer monthDay = m.group(4) == null ? null : Integer.parseInt(m.group(4));
                if (days != null && unit != Unit.WEEK) {
                    throw new QuickAddException("Weekdays only apply to weekly repeats.");
                }
                if (monthDay != null && unit != Unit.MONTH) {
                    throw new QuickAddException("A day of the month only applies to monthly repeats.");
                }
                requireInterval(interval);
                claim(m, QuickAdd.Kind.REPEAT);
                return new RepeatSpec(unit, interval, days, monthDay(monthDay));
            }
            if ((m = find(REPEAT_WEEKDAYS_ONLY)) != null) {
                claim(m, QuickAdd.Kind.REPEAT);
                return new RepeatSpec(Unit.WEEK, 1, EnumSet.range(DayOfWeek.MONDAY, DayOfWeek.FRIDAY), null);
            }
            if ((m = find(REPEAT_WEEKENDS)) != null) {
                claim(m, QuickAdd.Kind.REPEAT);
                return new RepeatSpec(Unit.WEEK, 1, EnumSet.of(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY), null);
            }
            if ((m = find(REPEAT_DAILY)) != null) {
                claim(m, QuickAdd.Kind.REPEAT);
                return new RepeatSpec(Unit.DAY, 1, null, null);
            }
            if ((m = find(REPEAT_WEEKLY)) != null) {
                Set<DayOfWeek> days = m.group(1) == null ? null : weekdays(m.group(1));
                claim(m, QuickAdd.Kind.REPEAT);
                return new RepeatSpec(Unit.WEEK, 1, days, null);
            }
            if ((m = find(REPEAT_MONTHLY)) != null) {
                Integer day = m.group(1) == null ? null : Integer.parseInt(m.group(1));
                claim(m, QuickAdd.Kind.REPEAT);
                return new RepeatSpec(Unit.MONTH, 1, null, monthDay(day));
            }
            if ((m = find(REPEAT_MONTH_DAY)) != null) {
                int day = Integer.parseInt(m.group(1));
                claim(m, QuickAdd.Kind.REPEAT);
                return new RepeatSpec(Unit.MONTH, 1, null, monthDay(day));
            }
            if ((m = find(REPEAT_ON_WEEKDAYS)) != null) {
                Set<DayOfWeek> days = weekdays(m.group(1));
                claim(m, QuickAdd.Kind.REPEAT);
                return new RepeatSpec(Unit.WEEK, 1, days, null);
            }
            if ((m = find(REPEAT_PLURAL_WEEKDAYS)) != null) {
                Set<DayOfWeek> days = weekdays(m.group(1));
                claim(m, QuickAdd.Kind.REPEAT);
                return new RepeatSpec(Unit.WEEK, 1, days, null);
            }
            return null;
        }

        private RecurrenceEnd end() {
            Matcher m;
            if ((m = find(END_UNTIL)) != null) {
                LocalDate until = resolveDate(m.group(1), today);
                claim(m, QuickAdd.Kind.END);
                return RecurrenceEnd.until(until);
            }
            if ((m = find(END_COUNT)) != null) {
                int count = Integer.parseInt(m.group(1));
                if (count < 1) {
                    throw new QuickAddException("Repeat at least once.");
                }
                claim(m, QuickAdd.Kind.END);
                return RecurrenceEnd.count(count);
            }
            return null;
        }

        LocalTime time() {
            Matcher m;
            if ((m = find(TIME_MERIDIEM)) != null) {
                int hour = Integer.parseInt(m.group(1)) % 12;
                int minute = m.group(2) == null ? 0 : Integer.parseInt(m.group(2));
                claim(m, QuickAdd.Kind.TIME);
                return LocalTime.of(m.group(3).equals("pm") ? hour + 12 : hour, minute);
            }
            if ((m = find(TIME_AT)) != null) {
                int hour = Integer.parseInt(m.group(1));
                int minute = m.group(2) == null ? 0 : Integer.parseInt(m.group(2));
                claim(m, QuickAdd.Kind.TIME);
                // Without am/pm, small hours are far more likely to mean the afternoon.
                return LocalTime.of(hour >= 1 && hour <= 6 ? hour + 12 : hour, minute);
            }
            if ((m = find(TIME_24H)) != null) {
                claim(m, QuickAdd.Kind.TIME);
                return LocalTime.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)));
            }
            if ((m = find(TIME_NAMED)) != null) {
                claim(m, QuickAdd.Kind.TIME);
                return m.group(1).equals("midnight") ? LocalTime.MIDNIGHT : LocalTime.NOON;
            }
            return null;
        }

        Duration duration() {
            Matcher m;
            Duration duration = null;
            if ((m = find(DURATION_HOURS_MINUTES)) != null) {
                duration = Duration.ofHours(Long.parseLong(m.group(1))).plusMinutes(Long.parseLong(m.group(2)));
            } else if ((m = find(DURATION_HOURS)) != null) {
                double hours = Double.parseDouble(m.group(1).replace(',', '.'));
                duration = Duration.ofMinutes(Math.round(hours * 60));
            } else if ((m = find(DURATION_MINUTES)) != null) {
                duration = Duration.ofMinutes(Long.parseLong(m.group(1)));
            }
            if (duration == null) {
                return null;
            }
            if (duration.isZero() || duration.compareTo(Task.MAX_PLANNED_DURATION) > 0) {
                throw new QuickAddException("Planned time must be between 1 minute and 24 hours.");
            }
            claim(m, QuickAdd.Kind.DURATION);
            return duration;
        }

        private LocalDate date() {
            Matcher m = find(DATE_ANYWHERE);
            if (m == null) {
                return null;
            }
            LocalDate date = resolveDate(m.group(1), today);
            claim(m, QuickAdd.Kind.DATE);
            return date;
        }

        private String category() {
            Matcher first = find(CATEGORY);
            if (first == null) {
                return null;
            }
            String name = original.substring(first.start(1), first.end(1));
            claim(first, QuickAdd.Kind.CATEGORY);
            if (find(CATEGORY) != null) {
                throw new QuickAddException("Use one #category per task.");
            }
            return name;
        }

        private String title() {
            StringBuilder title = new StringBuilder();
            // Quoted text is masked from the rules but never claimed, so it survives; the quote marks are claimed.
            for (int i = 0; i < original.length(); i++) {
                title.append(claimed[i] ? ' ' : original.charAt(i));
            }
            return title.toString()
                    .replaceAll("\\s+", " ")
                    .replaceAll("^[\\s,;:–—-]+|[\\s,;:–—-]+$", "")
                    .replaceAll("\\s+([,;:])", "$1");
        }

        private List<QuickAdd.Token> tokens() {
            List<Integer> order = new ArrayList<>();
            for (int i = 0; i < tokenSpans.size(); i++) {
                order.add(i);
            }
            order.sort(Comparator.comparingInt(i -> tokenSpans.get(i)[0]));
            List<QuickAdd.Token> tokens = new ArrayList<>();
            for (int i : order) {
                int[] span = tokenSpans.get(i);
                tokens.add(new QuickAdd.Token(tokenKinds.get(i), original.substring(span[0], span[1]).strip()));
            }
            return tokens;
        }

        private static void requireInterval(int interval) {
            if (interval < 1 || interval > Recurrence.MAX_INTERVAL) {
                throw new QuickAddException("Repeat every 1 to " + Recurrence.MAX_INTERVAL + " units.");
            }
        }

        private static Integer monthDay(Integer day) {
            if (day != null && (day < 1 || day > 31)) {
                throw new QuickAddException("A month has days 1 to 31.");
            }
            return day;
        }
    }

    private static Set<DayOfWeek> weekdays(String list) {
        EnumSet<DayOfWeek> days = EnumSet.noneOf(DayOfWeek.class);
        Matcher m = WEEKDAY_TOKEN.matcher(list);
        while (m.find()) {
            days.add(weekday(m.group()));
        }
        return days;
    }

    private static DayOfWeek weekday(String text) {
        return switch (text.substring(0, 3)) {
            case "mon" -> DayOfWeek.MONDAY;
            case "tue" -> DayOfWeek.TUESDAY;
            case "wed" -> DayOfWeek.WEDNESDAY;
            case "thu" -> DayOfWeek.THURSDAY;
            case "fri" -> DayOfWeek.FRIDAY;
            case "sat" -> DayOfWeek.SATURDAY;
            default -> DayOfWeek.SUNDAY;
        };
    }

    private static Month month(String text) {
        for (Month month : Month.values()) {
            if (month.name().toLowerCase(Locale.ROOT).startsWith(text.substring(0, 3))) {
                return month;
            }
        }
        throw new QuickAddException("Unknown month " + text);
    }

    /** Resolves one fragment matched by {@link #DATE} (already lowercase). */
    static LocalDate resolveDate(String fragment, LocalDate today) {
        String text = fragment.strip().replaceAll("\\s+", " ");
        if (text.equals("next week")) {
            return today.with(TemporalAdjusters.next(DayOfWeek.MONDAY));
        }
        boolean next = false;
        while (true) {
            if (text.startsWith("next ")) {
                next = true;
                text = text.substring(5);
                continue;
            }
            Matcher prefix = LEADING_PREFIX.matcher(text);
            if (!prefix.find()) {
                break;
            }
            text = text.substring(prefix.end());
        }

        try {
            Matcher m;
            if ((m = ISO_DATE.matcher(text)).matches()) {
                return LocalDate.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
            }
            if ((m = MONTH_FIRST.matcher(text)).matches()) {
                return monthDay(month(m.group(1)), Integer.parseInt(m.group(2)), m.group(3), today);
            }
            if ((m = DAY_FIRST.matcher(text)).matches()) {
                return monthDay(month(m.group(2)), Integer.parseInt(m.group(1)), m.group(3), today);
            }
        } catch (DateTimeException e) {
            throw new QuickAddException("“" + fragment.strip() + "” is not a valid date.");
        }
        if ((text.equals("today"))) {
            return today;
        }
        if (text.equals("tomorrow") || text.equals("tmrw") || text.equals("tmr")) {
            return today.plusDays(1);
        }
        Matcher in = IN_UNITS.matcher(text);
        if (in.matches()) {
            int amount = Integer.parseInt(in.group(1));
            return switch (in.group(2)) {
                case "day" -> today.plusDays(amount);
                case "week" -> today.plusWeeks(amount);
                default -> today.plusMonths(amount);
            };
        }
        if (WEEKDAY_TOKEN.matcher(text).matches()) {
            DayOfWeek day = weekday(text);
            return today.with(next ? TemporalAdjusters.next(day) : TemporalAdjusters.nextOrSame(day));
        }
        throw new QuickAddException("“" + fragment.strip() + "” is not a date I understand.");
    }

    private static LocalDate monthDay(Month month, int day, String year, LocalDate today) {
        if (year != null) {
            return LocalDate.of(Integer.parseInt(year), month, day);
        }
        MonthDay monthDay = MonthDay.of(month, day);
        LocalDate thisYear = monthDay.isValidYear(today.getYear()) ? monthDay.atYear(today.getYear()) : null;
        if (thisYear != null && !thisYear.isBefore(today)) {
            return thisYear;
        }
        // Feb 29 in a non-leap year rolls forward to the next leap year.
        int candidate = today.getYear() + 1;
        while (!monthDay.isValidYear(candidate)) {
            candidate++;
        }
        return monthDay.atYear(candidate);
    }
}
