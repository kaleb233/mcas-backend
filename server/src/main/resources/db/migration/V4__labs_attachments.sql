-- Phase 4b: lab values, documents and photos. Server-only tables with the conventions of V2/V3:
-- client UUIDs, createdAt/updatedAt, rev/deleted/updatedBy/origin, deferred foreign keys without ON DELETE.

-- Catalogue of lab tests. Built-in tests are seeded like symptoms (UUIDv5 + seedKey, name NULL = localized).
-- unit only pre-fills new values; every value keeps the unit printed on its report.
CREATE TABLE lab_tests (
    id        TEXT    NOT NULL PRIMARY KEY,
    seedKey   TEXT,
    name      TEXT,
    category  TEXT    NOT NULL DEFAULT 'OTHER',
    specimen  TEXT    NOT NULL DEFAULT 'OTHER',
    unit      TEXT,
    sortOrder INTEGER NOT NULL DEFAULT 0,
    isActive  INTEGER NOT NULL DEFAULT 1,
    createdAt INTEGER NOT NULL,
    updatedAt INTEGER NOT NULL,
    rev       INTEGER NOT NULL DEFAULT 0,
    deleted   INTEGER NOT NULL DEFAULT 0,
    updatedBy TEXT,
    origin    TEXT
);
CREATE UNIQUE INDEX idx_lab_tests_seed ON lab_tests (seedKey) WHERE seedKey IS NOT NULL;
CREATE INDEX idx_lab_tests_rev ON lab_tests (rev);

-- A photo or document. The content lives on disk under files/<first two hex digits>/<sha256>;
-- mime, sizeBytes and sha256 are always determined by the server from the uploaded bytes.
CREATE TABLE attachments (
    id          TEXT    NOT NULL PRIMARY KEY,
    kind        TEXT    NOT NULL DEFAULT 'DOCUMENT',
    mime        TEXT    NOT NULL,
    sizeBytes   INTEGER NOT NULL,
    sha256      TEXT    NOT NULL,
    fileName    TEXT    NOT NULL,
    title       TEXT,
    docType     TEXT,
    date        TEXT    NOT NULL,
    timestamp   INTEGER,
    episodeId   TEXT REFERENCES episodes (id) DEFERRABLE INITIALLY DEFERRED,
    challengeId TEXT REFERENCES food_challenges (id) DEFERRABLE INITIALLY DEFERRED,
    comment     TEXT,
    createdAt   INTEGER NOT NULL,
    updatedAt   INTEGER NOT NULL,
    rev         INTEGER NOT NULL DEFAULT 0,
    deleted     INTEGER NOT NULL DEFAULT 0,
    updatedBy   TEXT,
    origin      TEXT
);
CREATE INDEX idx_attachments_date ON attachments (date);
CREATE INDEX idx_attachments_sha ON attachments (sha256);
CREATE INDEX idx_attachments_episode ON attachments (episodeId);
CREATE INDEX idx_attachments_challenge ON attachments (challengeId);
CREATE INDEX idx_attachments_rev ON attachments (rev);

-- One lab value as printed on the report: value (with comparator for "< 1,0") or a qualitative text,
-- the unit and reference exactly as on the report. attachmentId points to the report file.
CREATE TABLE lab_results (
    id           TEXT    NOT NULL PRIMARY KEY,
    labTestId    TEXT    NOT NULL REFERENCES lab_tests (id) DEFERRABLE INITIALLY DEFERRED,
    date         TEXT    NOT NULL,
    timestamp    INTEGER,
    value        REAL,
    comparator   TEXT,
    valueText    TEXT,
    unit         TEXT,
    refLow       REAL,
    refHigh      REAL,
    refText      TEXT,
    context      TEXT    NOT NULL DEFAULT 'ROUTINE',
    episodeId    TEXT REFERENCES episodes (id) DEFERRABLE INITIALLY DEFERRED,
    attachmentId TEXT REFERENCES attachments (id) DEFERRABLE INITIALLY DEFERRED,
    comment      TEXT,
    createdAt    INTEGER NOT NULL,
    updatedAt    INTEGER NOT NULL,
    rev          INTEGER NOT NULL DEFAULT 0,
    deleted      INTEGER NOT NULL DEFAULT 0,
    updatedBy    TEXT,
    origin       TEXT
);
CREATE INDEX idx_lab_results_test ON lab_results (labTestId);
CREATE INDEX idx_lab_results_date ON lab_results (date);
CREATE INDEX idx_lab_results_episode ON lab_results (episodeId);
CREATE INDEX idx_lab_results_attachment ON lab_results (attachmentId);
CREATE INDEX idx_lab_results_rev ON lab_results (rev);
