# Sync protocol v1 (superseded)

> **Superseded (2026-11-29):** the mobile client is a new native app with three modes
> ([ADR 0016](adr/0016-mobile-client.md)). Identity, client ids, retries, the field-wise merge and final deletions
> are now defined in [ADR 0018](adr/0018-client-writes.md); the change feed and batch push follow with the sync mode
> (phase 3e in the [roadmap](roadmap.md)). This draft for syncing the old app's Room database is kept for reference only.

Status: design, not implemented yet. The rules below came out of an adversarial design review and are
binding for the implementation. Phases 0–1 already lay the groundwork on the server: `rev`, `deleted`,
`updatedBy`, `origin`, `change_log` (full row snapshots, never pruned in v1) and the three-way merge.

## Identity

- All rows keep their client-generated UUID. Exception: **`daily_logs.id = UUIDv5(NS, date)`** with
  `NS = 9b3f5c2e-6d4a-4e1b-8f7c-2a5d9e0b1c34`, so the same day created on two devices is one row.
  The app rewrites existing DailyLog ids in its migration and creates new ones only via a factory.
- Seeded catalog rows (symptoms, lab tests; phase 2/4) use deterministic UUIDv5 ids plus a `seedKey`,
  `name = NULL` until renamed (display is localized), and are inserted with `INSERT OR IGNORE`.
  Symptoms (phase 2, implemented): `id = UUIDv5(4f6a2c1e-8b3d-4a7f-9e5c-1d2b3c4d5e6f, "symptom:" + seedKey)`,
  seed rows have `createdAt = updatedAt = 0`. A seed whose id exists – even as a tombstone – is never re-inserted.

## Tables beyond the app's schema v1

Phase 2 added server tables that are designed to sync unchanged once the app has them (app migration in phase 4):

| Table | Notes |
|---|---|
| `symptom_defs` | catalog (archive-only); `seedKey`, `name` (null = localized seed name), `organSystem`, `sortOrder`, `isActive` |
| `symptom_entries` | `timestamp` is the **onset** entered by the user, `timeApprox` flags a guessed time; `episodeId` optional |
| `episodes` | `startTime`, `endTime` (null = ongoing), `grade` 1–4; `suspectedFoodIds` / `suspectedTagIds` are JSON arrays |

- JSON list columns are stored sorted and deduplicated; the sync merge must treat them **as sets**, like `foodIds` of meals.
- Server extension columns on mirror tables: `tags.symptomDefId` (a SYMPTOM tag stands for a catalog symptom) and
  `daily_logs.symptomFree` (the day was explicitly symptom-free – "observed", not just empty).
- Until the app knows these tables, imports and the app CSV export only touch tables that come from the app
  (`Tables.app`), so a replace import never tombstones server-only rows.

## Pairing

1. Web → *Settings → Devices → Connect* shows a QR code `mcas://pair?url=<base>&code=<one-time code>` (10 min).
2. The app scans it (Google code scanner, no camera permission) or the user types URL + code.
3. `POST /api/devices/pair {code, deviceName}` → `{deviceId, token}`. The server stores only a hash of the token.
4. The app keeps the token in `noBackupFilesDir` (excluded via `dataExtractionRules`). Re-pairing only replaces
   the token; sync state stays.

## App-side change capture

- SQLite triggers `AFTER INSERT/UPDATE/DELETE` on every synced table write `(seq, tbl, rowId)` into
  `sync_outbox` (`INSERT OR REPLACE`, `UNIQUE(tbl, rowId)`, `seq INTEGER PRIMARY KEY AUTOINCREMENT`).
  FK cascades fire the child triggers (verified), so cascaded deletes are captured too.
- Trigger condition: `WHEN NOT EXISTS (SELECT 1 FROM sync_control WHERE applying = 1)` – a missing control
  row must not disable capture.
- Triggers are (re)installed idempotently by `installSync(db)` in `RoomDatabase.Callback.onOpen`, not only in
  a migration (fresh installs never run migrations). `applying` is reset to 0 on open.
- Delete triggers also store `OLD.serverRev` and the deletion time in the outbox.
- `meal_food_cross_ref` changes enqueue the parent meal (`meal_entries`, `mealEntryId`).
- Before sync ships, the app gets a hardening release: no `@Insert(REPLACE)` on parent tables (REPLACE
  cascades deletes into children, verified), catalogs archive instead of delete, schema export + migration test.

## `POST /api/sync/v1`

Request:

```json
{
  "schema": 2,
  "deviceId": "…",
  "cursor": 1234,
  "serverEpoch": "…",
  "clientTime": 1795000000000,
  "changes": [
    { "t": "meal_entries", "id": "…", "baseRev": 1200, "deleted": false, "updatedAt": 1795000000000,
      "data": { "date": "2026-11-20", "timestamp": 1795000000000, "foodIds": ["…"] } }
  ]
}
```

Response: per-item results `[{t, id, status: applied|merged|rejected, rev}]`, changes since `cursor`
(paged, `hasMore`), the new `cursor` and the current `serverEpoch`.

## Server rules

- Writes run in one `BEGIN IMMEDIATE` transaction on the single writer connection; `rev` is assigned inside it
  (never from an in-memory counter, otherwise out-of-order commits make cursors skip rows).
- Catalog rows are applied first; FK checks are deferred to commit; results are per item, one bad item does
  not fail the batch.
- **Field-wise three-way merge** for every table: base = `change_log` snapshot at `baseRev`. Without a base
  (unknown `baseRev`, first contact) the base is "all fields null". A field missing in `data` means unchanged.
  One-sided change wins; changed on both sides → newer `updatedAt` (corrected by the `clientTime` offset).
  `foodIds` merge as a set (additions/removals relative to base).
- Every outcome except a fast-forward gets a **new rev**, so the client pulls the merged row.
- Delete vs. edit: the newer side wins. A pushed row that references a tombstoned catalog row restores that
  catalog row as archived (reference beats deletion). Catalogs are archive-only on the server.
- Pull pages are staged and applied by the client in FK-safe order.
- `serverEpoch` changes on every server restore. A client that sees a different epoch runs a first sync.

## First sync

The client sends the id set per table. The server tombstones rows with `origin = import` that are not in the
set (they were deleted on the phone after the last import) and returns everything the client lacks.

## Client rules

1. Read the outbox snapshot, build changes, push.
2. Ack each pushed item by **exact** `(tbl, rowId, seq)` – never `seq <= snapshot`; an entry edited during the
   push got a new seq and stays pending.
3. In **one** transaction with `applying = 1`: delete acked outbox entries, store `serverRev`, apply pulled rows
   **except rows that still have an outbox entry** (they go up next round and come back merged), store the cursor
   and epoch. Set `applying = 0` before commit.
4. Pulled rows are written with upsert/`@Update`, never with REPLACE.
5. Sync, backup, restore and CSV import share one lock in the app.
6. Triggers: WorkManager every 15 min, debounced after local writes, on app start and manually.
