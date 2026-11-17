-- Storage conventions (all tables are STRICT):
--   dates     TEXT    'YYYY-MM-DD', validated with date(); lexical order = chronological order
--   times     TEXT    'HH:MM' local wall-clock time
--   instants  INTEGER epoch milliseconds, UTC
--   booleans  INTEGER 0/1
-- created_at/updated_at have no defaults: the application writes them from its injected Clock.

CREATE TABLE categories (
    id          INTEGER PRIMARY KEY,
    name        TEXT    NOT NULL COLLATE NOCASE CHECK (length(trim(name)) > 0),
    color       TEXT    NOT NULL CHECK (color GLOB '#[0-9A-Fa-f][0-9A-Fa-f][0-9A-Fa-f][0-9A-Fa-f][0-9A-Fa-f][0-9A-Fa-f]'),
    sort_order  INTEGER NOT NULL DEFAULT 0,
    archived    INTEGER NOT NULL DEFAULT 0 CHECK (archived IN (0, 1)),
    created_at  INTEGER NOT NULL,
    updated_at  INTEGER NOT NULL,
    CONSTRAINT uq_categories_name UNIQUE (name)
) STRICT;

CREATE TABLE tasks (
    id               INTEGER PRIMARY KEY,
    category_id      INTEGER REFERENCES categories (id) ON DELETE SET NULL,
    title            TEXT    NOT NULL CHECK (length(trim(title)) > 0),
    notes            TEXT,
    -- One-off task: the scheduled date. Recurring task: the series anchor (first possible occurrence).
    start_date       TEXT    NOT NULL CHECK (start_date IS date(start_date)),
    start_time       TEXT    CHECK (start_time IS NULL OR start_time IS strftime('%H:%M', start_time)),
    planned_minutes  INTEGER CHECK (planned_minutes IS NULL OR planned_minutes BETWEEN 1 AND 1440),
    sort_order       INTEGER NOT NULL DEFAULT 0,
    archived         INTEGER NOT NULL DEFAULT 0 CHECK (archived IN (0, 1)),
    created_at       INTEGER NOT NULL,
    updated_at       INTEGER NOT NULL
) STRICT;

CREATE INDEX ix_tasks_category_id ON tasks (category_id);
CREATE INDEX ix_tasks_active_start_date ON tasks (start_date) WHERE archived = 0;

-- At most one rule per task; a task without a row does not repeat.
CREATE TABLE recurrence_rules (
    task_id           INTEGER PRIMARY KEY REFERENCES tasks (id) ON DELETE CASCADE,
    frequency         TEXT    NOT NULL CHECK (frequency IN ('DAILY', 'WEEKLY', 'MONTHLY')),
    interval_count    INTEGER NOT NULL DEFAULT 1 CHECK (interval_count BETWEEN 1 AND 999),
    -- ISO weekday bitmask: Monday = 1 << 0 ... Sunday = 1 << 6.
    weekdays          INTEGER CHECK (weekdays BETWEEN 1 AND 127),
    month_day         INTEGER CHECK (month_day BETWEEN 1 AND 31),
    until_date        TEXT    CHECK (until_date IS NULL OR until_date IS date(until_date)),
    occurrence_count  INTEGER CHECK (occurrence_count IS NULL OR occurrence_count >= 1),
    CONSTRAINT ck_recurrence_single_end CHECK (until_date IS NULL OR occurrence_count IS NULL),
    CONSTRAINT ck_recurrence_weekdays CHECK ((frequency = 'WEEKLY') = (weekdays IS NOT NULL)),
    CONSTRAINT ck_recurrence_month_day CHECK ((frequency = 'MONTHLY') = (month_day IS NOT NULL))
) STRICT;

-- original_date is the date the rule generates, which identifies the occurrence even after a move.
CREATE TABLE occurrence_overrides (
    task_id         INTEGER NOT NULL REFERENCES tasks (id) ON DELETE CASCADE,
    original_date   TEXT    NOT NULL CHECK (original_date IS date(original_date)),
    kind            TEXT    NOT NULL CHECK (kind IN ('SKIP', 'MOVE')),
    new_date        TEXT    CHECK (new_date IS NULL OR new_date IS date(new_date)),
    new_start_time  TEXT    CHECK (new_start_time IS NULL OR new_start_time IS strftime('%H:%M', new_start_time)),
    created_at      INTEGER NOT NULL,
    PRIMARY KEY (task_id, original_date),
    CONSTRAINT ck_override_shape CHECK (
        (kind = 'SKIP' AND new_date IS NULL AND new_start_time IS NULL)
        OR (kind = 'MOVE' AND new_date IS NOT NULL))
) STRICT, WITHOUT ROWID;

CREATE INDEX ix_occurrence_overrides_new_date ON occurrence_overrides (new_date) WHERE new_date IS NOT NULL;

-- occurrence_date is the original (rule-generated) date, matching occurrence_overrides.original_date.
CREATE TABLE completions (
    task_id          INTEGER NOT NULL REFERENCES tasks (id) ON DELETE CASCADE,
    occurrence_date  TEXT    NOT NULL CHECK (occurrence_date IS date(occurrence_date)),
    completed_at     INTEGER NOT NULL,
    PRIMARY KEY (task_id, occurrence_date)
) STRICT, WITHOUT ROWID;

CREATE INDEX ix_completions_occurrence_date ON completions (occurrence_date);

CREATE TABLE time_entries (
    id          INTEGER PRIMARY KEY,
    task_id     INTEGER NOT NULL REFERENCES tasks (id) ON DELETE CASCADE,
    started_at  INTEGER NOT NULL,
    -- NULL while the timer is running; this is what lets a running timer survive restarts.
    ended_at    INTEGER CHECK (ended_at IS NULL OR ended_at >= started_at),
    note        TEXT,
    created_at  INTEGER NOT NULL,
    updated_at  INTEGER NOT NULL
) STRICT;

CREATE INDEX ix_time_entries_task_started ON time_entries (task_id, started_at);
CREATE INDEX ix_time_entries_started_at ON time_entries (started_at);
CREATE UNIQUE INDEX ux_time_entries_one_running_per_task ON time_entries (task_id) WHERE ended_at IS NULL;
