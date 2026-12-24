-- Phase 3e: sync between the phone's own database and the server (ADR 0022). The first three tables are filled only
-- on the phone; on the server they stay empty, so both keep the same schema. They are bookkeeping, not synced rows:
-- no rev and no change_log.

-- What the phone knows about each row on the server.
CREATE TABLE sync_rows (
    tbl       TEXT    NOT NULL,
    rowId     TEXT    NOT NULL,
    -- The rev of the server's row as last seen; 0 while the server has not confirmed the row.
    serverRev INTEGER NOT NULL DEFAULT 0,
    -- The server's row as last seen (JSON): the common past of the next merge. NULL when there is none.
    base      TEXT,
    -- The phone's rev of the row while it equals the base. Any other rev is a change that has to be sent.
    localRev  INTEGER NOT NULL DEFAULT 0,
    -- The versions of the row sent on top of the base without knowing yet whether they arrived (JSON list).
    sent      TEXT,
    -- 1 if the row was on a server whose data was replaced since. Other phones may have sent it to the new one too.
    lost      INTEGER NOT NULL DEFAULT 0,
    PRIMARY KEY (tbl, rowId)
);

-- Open questions: rows that stay on the phone until the person decides.
CREATE TABLE sync_issues (
    tbl     TEXT    NOT NULL,
    rowId   TEXT    NOT NULL,
    -- What happened to the row as a whole: deleted_on_server, deleted_on_phone, in_use, rejected; or NULL.
    kind    TEXT,
    -- The fields that phone and server changed differently (JSON list).
    fields  TEXT    NOT NULL DEFAULT '[]',
    -- For rejected rows: the server's error code and message.
    code    TEXT,
    message TEXT,
    at      INTEGER NOT NULL,
    PRIMARY KEY (tbl, rowId)
);

-- Where the sync stands: the server's epoch, the cursor in its changes, the last success.
CREATE TABLE sync_state (
    key   TEXT NOT NULL PRIMARY KEY,
    value TEXT NOT NULL
);

-- On the server: when a device last synced, and when it first sent changes (a backup is made before that).
ALTER TABLE devices ADD COLUMN lastSyncAt INTEGER;
ALTER TABLE devices ADD COLUMN firstPushAt INTEGER;
