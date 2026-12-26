-- Phase 3f-6: trials (ADR 0025). Something for a few days – a food, a medication, another dose, without a medication, a
-- habit –, compared with the days around it. With a medication it stands beside medication_schedules and never changes
-- them: the intakes of its days follow from both, and once it is over the plan is what it always was.
--
-- kind says which of foodItemId, medicationDefId (with dose) and title tells what is tried. Both days belong to it.
-- times (JSON array of HH:mm, sorted) and everyDays say when a new medication is taken; with another dose times is empty
-- if it is taken at the usual ones. beginsAt and endsAt are moments (epoch ms) on the first and on the last day: of a trial
-- started at noon the morning was as usual, and once it is ended at noon the evening is; NULL is the whole day.
-- skippedDates is a sorted JSON array of days on which the person did without. verdict is only set by the person.
-- safetyConfirmedAt is when the person said that a doctor knows of everything severe about the same thing, never a moment
-- still to come. It covers what was over by then and the entries they were shown: safetyConfirmedFor names those and how
-- severe they were (sorted JSON array of <entry>:<severity>). held is 1 for one that was planned ahead and does not begin by
-- itself: something severe had happened with the same thing by then, and nobody had said so. Whoever writes something of the
-- kind down sets it, up to the end of the first day; only the person takes it back, by giving the trial another beginning.
CREATE TABLE trials (
    id                TEXT    NOT NULL PRIMARY KEY,
    kind              TEXT    NOT NULL,
    foodItemId        TEXT REFERENCES food_items (id) DEFERRABLE INITIALLY DEFERRED,
    medicationDefId   TEXT REFERENCES medication_defs (id) DEFERRABLE INITIALLY DEFERRED,
    title             TEXT,
    dose              REAL,
    times             TEXT    NOT NULL DEFAULT '[]',
    everyDays         INTEGER NOT NULL DEFAULT 1,
    startDate         TEXT    NOT NULL,
    endDate           TEXT    NOT NULL,
    beginsAt          INTEGER,
    endsAt            INTEGER,
    amount            TEXT,
    time              TEXT,
    skippedDates      TEXT    NOT NULL DEFAULT '[]',
    verdict           TEXT,
    safetyConfirmedAt INTEGER,
    safetyConfirmedFor TEXT   NOT NULL DEFAULT '[]',
    held              INTEGER NOT NULL DEFAULT 0,
    comment           TEXT,
    createdAt         INTEGER NOT NULL,
    updatedAt         INTEGER NOT NULL,
    rev               INTEGER NOT NULL DEFAULT 0,
    deleted           INTEGER NOT NULL DEFAULT 0,
    updatedBy         TEXT,
    origin            TEXT
);
CREATE INDEX idx_trials_food ON trials (foodItemId);
CREATE INDEX idx_trials_med ON trials (medicationDefId);
CREATE INDEX idx_trials_rev ON trials (rev);

-- The confirmation of a food challenge covers the same.
ALTER TABLE food_challenges ADD COLUMN safetyConfirmedFor TEXT NOT NULL DEFAULT '[]';
