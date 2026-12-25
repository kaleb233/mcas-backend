-- Phase 3f: standing medication (ADR 0023). A therapy phase may have clock times; what it says is then taken without
-- an entry. What was different on a day is a row of its own; the intakes themselves are never stored.

-- times: sorted JSON array of "HH:mm". everyDays: every n-th day from startDate.
-- countsFrom / countsUntil (epoch ms): intakes count without an entry from the first moment on (0 = never) and before
-- the second one (0 = open); switching off in the middle of a day sets it. paused: switched off, but not ended.
ALTER TABLE medication_schedules ADD COLUMN times TEXT NOT NULL DEFAULT '[]';
ALTER TABLE medication_schedules ADD COLUMN everyDays INTEGER NOT NULL DEFAULT 1;
ALTER TABLE medication_schedules ADD COLUMN countsFrom INTEGER NOT NULL DEFAULT 0;
ALTER TABLE medication_schedules ADD COLUMN countsUntil INTEGER NOT NULL DEFAULT 0;
ALTER TABLE medication_schedules ADD COLUMN paused INTEGER NOT NULL DEFAULT 0;

-- One planned intake that went differently: left out (taken = 0) or taken with another dose. The id is computed from
-- medication, date and time (Ids.intakeId), so every client writes the same row. It belongs to the medication and not
-- to a phase: changing the plan never loses what the person noted.
CREATE TABLE intake_exceptions (
    id              TEXT    NOT NULL PRIMARY KEY,
    medicationDefId TEXT    NOT NULL REFERENCES medication_defs (id) DEFERRABLE INITIALLY DEFERRED,
    date            TEXT    NOT NULL,
    time            TEXT    NOT NULL,
    taken           INTEGER NOT NULL DEFAULT 1,
    dose            REAL,
    createdAt       INTEGER NOT NULL,
    updatedAt       INTEGER NOT NULL,
    rev             INTEGER NOT NULL DEFAULT 0,
    deleted         INTEGER NOT NULL DEFAULT 0,
    updatedBy       TEXT,
    origin          TEXT
);
CREATE INDEX idx_intake_exceptions_date ON intake_exceptions (date);
CREATE INDEX idx_intake_exceptions_med ON intake_exceptions (medicationDefId);
CREATE INDEX idx_intake_exceptions_rev ON intake_exceptions (rev);
