-- Phase 2: symptoms and reactions (episodes). Same conventions as the mirror tables so they
-- can sync with the app later: client UUIDs, createdAt/updatedAt, rev/deleted/updatedBy/origin,
-- deferred foreign keys without ON DELETE actions. List columns hold JSON arrays of ids.

CREATE TABLE symptom_defs (
    id          TEXT    NOT NULL PRIMARY KEY,
    seedKey     TEXT,
    name        TEXT,
    organSystem TEXT    NOT NULL DEFAULT 'OTHER',
    sortOrder   INTEGER NOT NULL DEFAULT 0,
    isActive    INTEGER NOT NULL DEFAULT 1,
    createdAt   INTEGER NOT NULL,
    updatedAt   INTEGER NOT NULL,
    rev         INTEGER NOT NULL DEFAULT 0,
    deleted     INTEGER NOT NULL DEFAULT 0,
    updatedBy   TEXT,
    origin      TEXT
);
CREATE UNIQUE INDEX idx_symptom_defs_seed ON symptom_defs (seedKey) WHERE seedKey IS NOT NULL;
CREATE INDEX idx_symptom_defs_rev ON symptom_defs (rev);

CREATE TABLE episodes (
    id               TEXT    NOT NULL PRIMARY KEY,
    date             TEXT    NOT NULL,
    startTime        INTEGER NOT NULL,
    endTime          INTEGER,
    grade            INTEGER NOT NULL DEFAULT 1,
    suspectedFoodIds TEXT    NOT NULL DEFAULT '[]',
    suspectedTagIds  TEXT    NOT NULL DEFAULT '[]',
    comment          TEXT,
    createdAt        INTEGER NOT NULL,
    updatedAt        INTEGER NOT NULL,
    rev              INTEGER NOT NULL DEFAULT 0,
    deleted          INTEGER NOT NULL DEFAULT 0,
    updatedBy        TEXT,
    origin           TEXT
);
CREATE INDEX idx_episodes_date ON episodes (date);
CREATE INDEX idx_episodes_start ON episodes (startTime);
CREATE INDEX idx_episodes_rev ON episodes (rev);

-- timestamp is the onset as entered by the user, not the time of logging (createdAt).
CREATE TABLE symptom_entries (
    id           TEXT    NOT NULL PRIMARY KEY,
    date         TEXT    NOT NULL,
    timestamp    INTEGER NOT NULL,
    timeApprox   INTEGER NOT NULL DEFAULT 0,
    symptomDefId TEXT    NOT NULL REFERENCES symptom_defs (id) DEFERRABLE INITIALLY DEFERRED,
    severity     INTEGER NOT NULL DEFAULT 2,
    durationMin  INTEGER,
    episodeId    TEXT REFERENCES episodes (id) DEFERRABLE INITIALLY DEFERRED,
    comment      TEXT,
    createdAt    INTEGER NOT NULL,
    updatedAt    INTEGER NOT NULL,
    rev          INTEGER NOT NULL DEFAULT 0,
    deleted      INTEGER NOT NULL DEFAULT 0,
    updatedBy    TEXT,
    origin       TEXT
);
CREATE INDEX idx_symptom_entries_date ON symptom_entries (date);
CREATE INDEX idx_symptom_entries_time ON symptom_entries (timestamp);
CREATE INDEX idx_symptom_entries_def ON symptom_entries (symptomDefId);
CREATE INDEX idx_symptom_entries_episode ON symptom_entries (episodeId);
CREATE INDEX idx_symptom_entries_rev ON symptom_entries (rev);

-- Server extensions of mirror tables: a SYMPTOM tag can stand for a catalogue symptom, and a
-- check-in can state "no symptoms today" so a quiet day counts as observed rather than empty.
ALTER TABLE tags ADD COLUMN symptomDefId TEXT REFERENCES symptom_defs (id) DEFERRABLE INITIALLY DEFERRED;
ALTER TABLE daily_logs ADD COLUMN symptomFree INTEGER;
