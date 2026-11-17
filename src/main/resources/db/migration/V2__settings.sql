-- Application preferences as typed key/value pairs; values are encoded by app.service.settings.Setting.
CREATE TABLE settings (
    key         TEXT    PRIMARY KEY CHECK (length(key) > 0),
    value       TEXT    NOT NULL,
    updated_at  INTEGER NOT NULL
) STRICT, WITHOUT ROWID;
