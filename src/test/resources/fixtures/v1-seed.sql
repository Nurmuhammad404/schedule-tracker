-- Data written by the V1 schema (before settings and weekly goals existed). Used by upgrade tests.
-- Instants are epoch millis; 1772442000000 = 2026-03-02T09:00:00Z.
INSERT INTO categories (id, name, color, sort_order, archived, created_at, updated_at)
VALUES (1, 'Health', '#34C759', 0, 0, 1772442000000, 1772442000000),
       (2, 'Old', '#8E8E93', 1, 1, 1772442000000, 1772442000000);

INSERT INTO tasks (id, category_id, title, notes, start_date, start_time, planned_minutes, sort_order, archived, created_at, updated_at)
VALUES (1, 1, 'Gym', 'legs', '2026-03-02', '07:00', 90, 0, 0, 1772442000000, 1772442000000),
       (2, NULL, 'Dentist', NULL, '2026-03-05', NULL, NULL, 1, 0, 1772442000000, 1772442000000),
       (3, 2, 'Archived thing', NULL, '2026-01-01', NULL, 30, 2, 1, 1772442000000, 1772442000000);

-- Monday and Wednesday (bits 0 and 2), until the end of the year.
INSERT INTO recurrence_rules (task_id, frequency, interval_count, weekdays, month_day, until_date, occurrence_count)
VALUES (1, 'WEEKLY', 1, 5, NULL, '2026-12-31', NULL);

INSERT INTO occurrence_overrides (task_id, original_date, kind, new_date, new_start_time, created_at)
VALUES (1, '2026-03-04', 'MOVE', '2026-03-05', '18:00', 1772442000000),
       (1, '2026-03-09', 'SKIP', NULL, NULL, 1772442000000);

INSERT INTO completions (task_id, occurrence_date, completed_at)
VALUES (1, '2026-03-02', 1772445600000);

INSERT INTO time_entries (id, task_id, started_at, ended_at, note, created_at, updated_at)
VALUES (1, 1, 1772442000000, 1772445600000, 'warm-up', 1772442000000, 1772445600000),
       (2, 2, 1772449200000, NULL, NULL, 1772449200000, 1772449200000);
