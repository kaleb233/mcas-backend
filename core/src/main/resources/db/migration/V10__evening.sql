-- Phase 3f-4: the evening answer and usual meals (ADR 0024).

-- How a day compares with the person's usual ones: -1 less (better), 0 as usual, 1 more (worse), NULL not answered.
-- nightRating is about the night before the day.
ALTER TABLE daily_logs ADD COLUMN thirst INTEGER;
ALTER TABLE daily_logs ADD COLUMN nightRating INTEGER;
ALTER TABLE daily_logs ADD COLUMN complaints INTEGER;

-- A phone that syncs may have noted these fields of the server's rows before it had a column for them. It never had their
-- values, so they must not look as if the person had cleared them there.
UPDATE sync_rows SET base = json_remove(base, '$.data.thirst', '$.data.nightRating', '$.data.complaints')
WHERE tbl = 'daily_logs' AND base IS NOT NULL;

-- What the person eats much the same most days, to be entered with one tap. time is "HH:mm", foodIds a sorted JSON
-- array. Nothing points here: what is entered from it is an ordinary meal (its id is Ids.usualMealEntryId) and stays
-- as it is when the usual meal changes or goes.
CREATE TABLE usual_meals (
    id          TEXT    NOT NULL PRIMARY KEY,
    name        TEXT    NOT NULL,
    time        TEXT    NOT NULL,
    foodIds     TEXT    NOT NULL DEFAULT '[]',
    size        TEXT    NOT NULL DEFAULT 'LARGE',
    preparation TEXT,
    createdAt   INTEGER NOT NULL,
    updatedAt   INTEGER NOT NULL,
    rev         INTEGER NOT NULL DEFAULT 0,
    deleted     INTEGER NOT NULL DEFAULT 0,
    updatedBy   TEXT,
    origin      TEXT
);
CREATE INDEX idx_usual_meals_rev ON usual_meals (rev);
