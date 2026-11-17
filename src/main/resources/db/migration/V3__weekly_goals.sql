-- One weekly target of tracked time per category; deleting the category removes its goal.
CREATE TABLE weekly_goals (
    category_id     INTEGER PRIMARY KEY REFERENCES categories (id) ON DELETE CASCADE,
    target_minutes  INTEGER NOT NULL CHECK (target_minutes BETWEEN 1 AND 10080),
    updated_at      INTEGER NOT NULL
) STRICT;
