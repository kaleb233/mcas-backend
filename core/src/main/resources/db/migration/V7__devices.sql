-- Phase 3: paired devices (mobile client). Like users and sessions these are not synced rows: no rev, no
-- change_log. Tokens and pairing codes are stored only as SHA-256 hashes; a revoked device keeps its row so its
-- token can be answered with "device_revoked".
CREATE TABLE devices (
    id         TEXT    NOT NULL PRIMARY KEY,
    userId     TEXT    NOT NULL REFERENCES users (id),
    name       TEXT    NOT NULL,
    platform   TEXT,
    appVersion TEXT,
    tokenHash  TEXT    NOT NULL UNIQUE,
    createdAt  INTEGER NOT NULL,
    lastSeenAt INTEGER,
    revokedAt  INTEGER
);
CREATE INDEX idx_devices_user ON devices (userId);

-- One-time codes shown as QR in the web app; valid for 10 minutes, usable once.
CREATE TABLE pairing_codes (
    codeHash  TEXT    NOT NULL PRIMARY KEY,
    userId    TEXT    NOT NULL REFERENCES users (id),
    createdAt INTEGER NOT NULL,
    expiresAt INTEGER NOT NULL,
    usedAt    INTEGER,
    deviceId  TEXT
);
