-- Mirror tables of the Android app (same table and column names as Room schema v1),
-- plus server metadata: rev (global revision from change_log), deleted (tombstone),
-- updatedBy (last writer) and origin (creator).
-- Foreign keys have no ON DELETE actions: the server tombstones instead of deleting,
-- so a table rebuild in a later migration fails loudly instead of silently removing children.

CREATE TABLE containers (
    id          TEXT    NOT NULL PRIMARY KEY,
    name        TEXT    NOT NULL,
    volumeMl    INTEGER NOT NULL,
    sortOrder   INTEGER NOT NULL DEFAULT 0,
    isActive    INTEGER NOT NULL DEFAULT 1,
    createdAt   INTEGER NOT NULL,
    updatedAt   INTEGER NOT NULL,
    rev         INTEGER NOT NULL DEFAULT 0,
    deleted     INTEGER NOT NULL DEFAULT 0,
    updatedBy   TEXT,
    origin      TEXT
);

CREATE TABLE food_items (
    id              TEXT    NOT NULL PRIMARY KEY,
    name            TEXT    NOT NULL,
    isProteinRich   INTEGER NOT NULL DEFAULT 0,
    isHistamineRich INTEGER NOT NULL DEFAULT 0,
    category        TEXT    NOT NULL DEFAULT 'OTHER',
    isActive        INTEGER NOT NULL DEFAULT 1,
    histamineLevel  INTEGER,
    isLiberator     INTEGER NOT NULL DEFAULT 0,
    isDaoBlocker    INTEGER NOT NULL DEFAULT 0,
    tolerance       TEXT    NOT NULL DEFAULT 'UNKNOWN',
    notes           TEXT,
    createdAt       INTEGER NOT NULL,
    updatedAt       INTEGER NOT NULL,
    rev             INTEGER NOT NULL DEFAULT 0,
    deleted         INTEGER NOT NULL DEFAULT 0,
    updatedBy       TEXT,
    origin          TEXT
);

CREATE TABLE tags (
    id          TEXT    NOT NULL PRIMARY KEY,
    name        TEXT    NOT NULL,
    category    TEXT    NOT NULL DEFAULT 'OTHER',
    color       TEXT,
    sortOrder   INTEGER NOT NULL DEFAULT 0,
    isActive    INTEGER NOT NULL DEFAULT 1,
    createdAt   INTEGER NOT NULL,
    updatedAt   INTEGER NOT NULL,
    rev         INTEGER NOT NULL DEFAULT 0,
    deleted     INTEGER NOT NULL DEFAULT 0,
    updatedBy   TEXT,
    origin      TEXT
);

CREATE TABLE medication_defs (
    id          TEXT    NOT NULL PRIMARY KEY,
    name        TEXT    NOT NULL,
    unit        TEXT    NOT NULL DEFAULT 'mg',
    defaultDose REAL,
    sortOrder   INTEGER NOT NULL DEFAULT 0,
    isActive    INTEGER NOT NULL DEFAULT 1,
    kind        TEXT,
    asNeeded    INTEGER NOT NULL DEFAULT 0,
    brand       TEXT,
    excipients  TEXT,
    createdAt   INTEGER NOT NULL,
    updatedAt   INTEGER NOT NULL,
    rev         INTEGER NOT NULL DEFAULT 0,
    deleted     INTEGER NOT NULL DEFAULT 0,
    updatedBy   TEXT,
    origin      TEXT
);

CREATE TABLE drink_entries (
    id          TEXT    NOT NULL PRIMARY KEY,
    date        TEXT    NOT NULL,
    timestamp   INTEGER NOT NULL,
    containerId TEXT REFERENCES containers (id) DEFERRABLE INITIALLY DEFERRED,
    volumeMl    INTEGER NOT NULL,
    isNight     INTEGER NOT NULL DEFAULT 0,
    comment     TEXT,
    createdAt   INTEGER NOT NULL,
    updatedAt   INTEGER NOT NULL,
    rev         INTEGER NOT NULL DEFAULT 0,
    deleted     INTEGER NOT NULL DEFAULT 0,
    updatedBy   TEXT,
    origin      TEXT
);
CREATE INDEX idx_drink_entries_date ON drink_entries (date);
CREATE INDEX idx_drink_entries_container ON drink_entries (containerId);

CREATE TABLE daily_logs (
    id              TEXT    NOT NULL PRIMARY KEY,
    date            TEXT    NOT NULL UNIQUE,
    weightMorningKg REAL,
    weightEveningKg REAL,
    energyLevel     INTEGER,
    sleepStartTime  INTEGER,
    firstDrinkTime  INTEGER,
    urinVolumeMl    INTEGER,
    urinSG          REAL,
    comment         TEXT,
    createdAt       INTEGER NOT NULL,
    updatedAt       INTEGER NOT NULL,
    rev             INTEGER NOT NULL DEFAULT 0,
    deleted         INTEGER NOT NULL DEFAULT 0,
    updatedBy       TEXT,
    origin          TEXT
);

CREATE TABLE meal_entries (
    id          TEXT    NOT NULL PRIMARY KEY,
    date        TEXT    NOT NULL,
    timestamp   INTEGER NOT NULL,
    size        TEXT    NOT NULL DEFAULT 'LARGE',
    comment     TEXT,
    preparation TEXT,
    createdAt   INTEGER NOT NULL,
    updatedAt   INTEGER NOT NULL,
    rev         INTEGER NOT NULL DEFAULT 0,
    deleted     INTEGER NOT NULL DEFAULT 0,
    updatedBy   TEXT,
    origin      TEXT
);
CREATE INDEX idx_meal_entries_date ON meal_entries (date);

CREATE TABLE meal_food_cross_ref (
    mealEntryId TEXT NOT NULL REFERENCES meal_entries (id) DEFERRABLE INITIALLY DEFERRED,
    foodItemId  TEXT NOT NULL REFERENCES food_items (id) DEFERRABLE INITIALLY DEFERRED,
    PRIMARY KEY (mealEntryId, foodItemId)
);
CREATE INDEX idx_meal_food_cross_ref_food ON meal_food_cross_ref (foodItemId);

CREATE TABLE day_tags (
    id          TEXT    NOT NULL PRIMARY KEY,
    date        TEXT    NOT NULL,
    tagId       TEXT    NOT NULL REFERENCES tags (id) DEFERRABLE INITIALLY DEFERRED,
    timestamp   INTEGER,
    comment     TEXT,
    createdAt   INTEGER NOT NULL,
    updatedAt   INTEGER NOT NULL,
    rev         INTEGER NOT NULL DEFAULT 0,
    deleted     INTEGER NOT NULL DEFAULT 0,
    updatedBy   TEXT,
    origin      TEXT
);
CREATE INDEX idx_day_tags_date ON day_tags (date);
CREATE INDEX idx_day_tags_tag ON day_tags (tagId);

CREATE TABLE medication_entries (
    id              TEXT    NOT NULL PRIMARY KEY,
    date            TEXT    NOT NULL,
    timestamp       INTEGER NOT NULL,
    medicationDefId TEXT    NOT NULL REFERENCES medication_defs (id) DEFERRABLE INITIALLY DEFERRED,
    dose            REAL,
    comment         TEXT,
    createdAt       INTEGER NOT NULL,
    updatedAt       INTEGER NOT NULL,
    rev             INTEGER NOT NULL DEFAULT 0,
    deleted         INTEGER NOT NULL DEFAULT 0,
    updatedBy       TEXT,
    origin          TEXT
);
CREATE INDEX idx_medication_entries_date ON medication_entries (date);
CREATE INDEX idx_medication_entries_def ON medication_entries (medicationDefId);

CREATE TABLE night_entries (
    id            TEXT    NOT NULL PRIMARY KEY,
    date          TEXT    NOT NULL,
    wakeTime      INTEGER NOT NULL,
    drinkVolumeMl INTEGER,
    comment       TEXT,
    createdAt     INTEGER NOT NULL,
    updatedAt     INTEGER NOT NULL,
    rev           INTEGER NOT NULL DEFAULT 0,
    deleted       INTEGER NOT NULL DEFAULT 0,
    updatedBy     TEXT,
    origin        TEXT
);
CREATE INDEX idx_night_entries_date ON night_entries (date);

CREATE INDEX idx_containers_rev ON containers (rev);
CREATE INDEX idx_food_items_rev ON food_items (rev);
CREATE INDEX idx_tags_rev ON tags (rev);
CREATE INDEX idx_medication_defs_rev ON medication_defs (rev);
CREATE INDEX idx_drink_entries_rev ON drink_entries (rev);
CREATE INDEX idx_daily_logs_rev ON daily_logs (rev);
CREATE INDEX idx_meal_entries_rev ON meal_entries (rev);
CREATE INDEX idx_day_tags_rev ON day_tags (rev);
CREATE INDEX idx_medication_entries_rev ON medication_entries (rev);
CREATE INDEX idx_night_entries_rev ON night_entries (rev);

-- Every write gets a row here; its AUTOINCREMENT key is the row's new rev.
-- The snapshot is the full row after the change and is the merge base for later syncs.
CREATE TABLE change_log (
    rev      INTEGER PRIMARY KEY AUTOINCREMENT,
    tbl      TEXT    NOT NULL,
    rowId    TEXT    NOT NULL,
    op       TEXT    NOT NULL,
    snapshot TEXT    NOT NULL,
    source   TEXT    NOT NULL,
    at       INTEGER NOT NULL
);
CREATE INDEX idx_change_log_row ON change_log (tbl, rowId);

-- Last state of each row as seen in an imported phone backup: the base of the
-- three-way merge that keeps web edits and propagates phone deletions on re-import.
CREATE TABLE import_base (
    tbl      TEXT NOT NULL,
    rowId    TEXT NOT NULL,
    snapshot TEXT NOT NULL,
    PRIMARY KEY (tbl, rowId)
);

CREATE TABLE users (
    id           TEXT    NOT NULL PRIMARY KEY,
    username     TEXT    NOT NULL UNIQUE COLLATE NOCASE,
    passwordHash TEXT    NOT NULL,
    createdAt    INTEGER NOT NULL
);

CREATE TABLE sessions (
    tokenHash  TEXT    NOT NULL PRIMARY KEY,
    userId     TEXT    NOT NULL REFERENCES users (id),
    createdAt  INTEGER NOT NULL,
    lastSeenAt INTEGER NOT NULL,
    expiresAt  INTEGER NOT NULL,
    userAgent  TEXT
);
CREATE INDEX idx_sessions_user ON sessions (userId);

CREATE TABLE settings (
    key   TEXT NOT NULL PRIMARY KEY,
    value TEXT NOT NULL
);
