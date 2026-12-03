-- Phase 4d: the profile behind the doctor's report and the emergency card. Exactly one row with a fixed id
-- (UUIDv5 of "profile:singleton" in the seed namespace), so a future client writes the same row.
-- Lists are JSON documents: diagnoses [{text, status CONFIRMED|SUSPECTED, since?}],
-- intolerances [{substance, kind DRUG|EXCIPIENT|FOOD|OTHER, reaction?, severe}],
-- emergencyMeds [{medicationDefId?, name, dose?, instructions?}], contacts [{name, relation?, phone}],
-- doctors [{name, specialty?, phone?, address?}]. Everything is entered by the person – nothing is derived.
CREATE TABLE profile (
    id                  TEXT    NOT NULL PRIMARY KEY,
    name                TEXT,
    birthDate           TEXT,
    bloodType           TEXT,
    diagnoses           TEXT    NOT NULL DEFAULT '[]',
    intolerances        TEXT    NOT NULL DEFAULT '[]',
    emergencyMeds       TEXT    NOT NULL DEFAULT '[]',
    contacts            TEXT    NOT NULL DEFAULT '[]',
    doctors             TEXT    NOT NULL DEFAULT '[]',
    emergencyPlan       TEXT,
    emergencyPlanAuthor TEXT,
    emergencyPlanDate   TEXT,
    anesthesiaNotes     TEXT,
    notes               TEXT,
    createdAt           INTEGER NOT NULL,
    updatedAt           INTEGER NOT NULL,
    rev                 INTEGER NOT NULL DEFAULT 0,
    deleted             INTEGER NOT NULL DEFAULT 0,
    updatedBy           TEXT,
    origin              TEXT
);
CREATE INDEX idx_profile_rev ON profile (rev);
