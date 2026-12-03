-- Phase 4a: therapy phases and food challenges. Server-only tables with the conventions of V2:
-- client UUIDs, createdAt/updatedAt, rev/deleted/updatedBy/origin, deferred foreign keys without ON DELETE.

-- One phase of a regular medication: from startDate to endDate (inclusive, NULL = ongoing).
-- rampUpDays is how long the therapy needs to take effect; the before/after comparison skips it.
CREATE TABLE medication_schedules (
    id              TEXT    NOT NULL PRIMARY KEY,
    medicationDefId TEXT    NOT NULL REFERENCES medication_defs (id) DEFERRABLE INITIALLY DEFERRED,
    startDate       TEXT    NOT NULL,
    endDate         TEXT,
    dose            REAL,
    timesPerDay     INTEGER,
    rampUpDays      INTEGER,
    comment         TEXT,
    createdAt       INTEGER NOT NULL,
    updatedAt       INTEGER NOT NULL,
    rev             INTEGER NOT NULL DEFAULT 0,
    deleted         INTEGER NOT NULL DEFAULT 0,
    updatedBy       TEXT,
    origin          TEXT
);
CREATE INDEX idx_medication_schedules_med ON medication_schedules (medicationDefId);
CREATE INDEX idx_medication_schedules_rev ON medication_schedules (rev);

-- A structured re-introduction of one food. steps is an ordered JSON array of
-- {dayOffset, amount, mealEntryId?, time?, outcome?, note?}; outcome is what the user confirmed.
-- verdict is only set by the user; the food's tolerance changes only on an explicit "apply".
CREATE TABLE food_challenges (
    id                TEXT    NOT NULL PRIMARY KEY,
    foodItemId        TEXT    NOT NULL REFERENCES food_items (id) DEFERRABLE INITIALLY DEFERRED,
    startDate         TEXT    NOT NULL,
    status            TEXT    NOT NULL DEFAULT 'PLANNED',
    observationHours  INTEGER NOT NULL DEFAULT 72,
    steps             TEXT    NOT NULL DEFAULT '[]',
    verdict           TEXT,
    safetyConfirmedAt INTEGER,
    comment           TEXT,
    createdAt         INTEGER NOT NULL,
    updatedAt         INTEGER NOT NULL,
    rev               INTEGER NOT NULL DEFAULT 0,
    deleted           INTEGER NOT NULL DEFAULT 0,
    updatedBy         TEXT,
    origin            TEXT
);
CREATE INDEX idx_food_challenges_food ON food_challenges (foodItemId);
CREATE INDEX idx_food_challenges_rev ON food_challenges (rev);
