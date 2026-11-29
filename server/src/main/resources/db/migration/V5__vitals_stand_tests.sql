-- Phase 4c: vital signs and stand tests. Server-only tables with the conventions of V2–V4:
-- client UUIDs, createdAt/updatedAt, rev/deleted/updatedBy/origin, no foreign keys needed.

-- One measurement: pulse, blood pressure and SpO2 in a body position. Any subset of the values may be present,
-- blood pressure only as a pair.
CREATE TABLE vital_entries (
    id        TEXT    NOT NULL PRIMARY KEY,
    date      TEXT    NOT NULL,
    timestamp INTEGER NOT NULL,
    position  TEXT    NOT NULL DEFAULT 'SITTING',
    heartRate INTEGER,
    systolic  INTEGER,
    diastolic INTEGER,
    spo2      INTEGER,
    comment   TEXT,
    createdAt INTEGER NOT NULL,
    updatedAt INTEGER NOT NULL,
    rev       INTEGER NOT NULL DEFAULT 0,
    deleted   INTEGER NOT NULL DEFAULT 0,
    updatedBy TEXT,
    origin    TEXT
);
CREATE INDEX idx_vital_entries_date ON vital_entries (date);
CREATE INDEX idx_vital_entries_rev ON vital_entries (rev);

-- An active stand test (NASA lean test or Schellong): 10 min supine, then standing. readings is a JSON array of
-- {phase SUPINE|STANDING, minute, heartRate?, systolic?, diastolic?, spo2?, symptoms[]}, at most one per phase and
-- minute. Readings are not vital entries: the test values must not mix into resting values. The evaluation is derived.
CREATE TABLE stand_tests (
    id              TEXT    NOT NULL PRIMARY KEY,
    date            TEXT    NOT NULL,
    startTime       INTEGER NOT NULL,
    protocol        TEXT    NOT NULL DEFAULT 'NASA_LEAN',
    mode            TEXT    NOT NULL DEFAULT 'MANUAL',
    status          TEXT    NOT NULL DEFAULT 'COMPLETED',
    abortedAtMinute INTEGER,
    abortReason     TEXT,
    readings        TEXT    NOT NULL DEFAULT '[]',
    comment         TEXT,
    createdAt       INTEGER NOT NULL,
    updatedAt       INTEGER NOT NULL,
    rev             INTEGER NOT NULL DEFAULT 0,
    deleted         INTEGER NOT NULL DEFAULT 0,
    updatedBy       TEXT,
    origin          TEXT
);
CREATE INDEX idx_stand_tests_date ON stand_tests (date);
CREATE INDEX idx_stand_tests_rev ON stand_tests (rev);
