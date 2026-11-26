# CLAUDE.md – Gemeinsames Gedächtnis für alle Claude Code Sessions

## Projekt

MCAS Tracker Server – selbst gehostetes Backend + Desktop-Web-App zur Android-App `kaleb233/mcas-app`.
Single-User. Ziel: Erfassen und Auswerten, um individuelle MCAS-Auslöser zu finden („was geht, was nicht“).
Deployment wie Actual Budget: **ein Container, ein `/data`-Volume, SQLite**.

## Tech-Stack

- **Server:** Kotlin 2.4, Ktor 3.6 (Netty), JVM 21, kotlinx.serialization, Gradle 8.14 (Kotlin DSL + Version Catalog)
- **DB:** SQLite (xerial sqlite-jdbc) über **schlanke JDBC-Schicht + Tabellen-Registry** (bewusst kein Exposed: Import/Merge/Sync laufen generisch über Tabellen-Metadaten), Flyway-SQL-Migrationen
- **Auth:** Argon2id (password4j), Session-Cookie `mcas_session` (HttpOnly, SameSite=Strict), CSRF-Header `X-Requested-With: mcas` Pflicht bei schreibenden `/api`-Aufrufen, Login-Rate-Limit
- **Web:** React 19, TypeScript 7, Vite 8, Mantine 9, TanStack Query 5 / Router 1 / Table **8** (v9 hat neue API), ECharts 6 (eigener Wrapper `components/EChart.tsx`), react-i18next, Figtree
- **Tests:** JUnit 5 + Ktor `testApplication`, Vitest, Playwright 1.63 (passt zum vorinstallierten Chromium der Cloud-Umgebung)
- **CI:** `.github/workflows/ci.yml` – Tests + e2e, Docker-Smoke-Test; auf `main`: Multi-Arch-Image nach `ghcr.io/kaleb233/mcas-backend` (`latest` + `v0.0.N`), Tag + GitHub Release

## Struktur

```
server/src/main/kotlin/com/mcas/server/
├── Application.kt        Services (Verdrahtung), main(), mcasModule() (Plugins, StatusPages, Routing)
├── config/AppConfig.kt   Umgebungsvariablen (MCAS_*, TZ, PUID/PGID nur im Entrypoint)
├── db/                   Database (1 Writer IMMEDIATE + Reader-Pool), Tables (Registry), RowStore (Writes + change_log),
│                         Values (Typ-Konvertierung, JSON), Ids (UUIDv5 DailyLog, Tokens), SettingsStore, Jdbc-Helfer
├── merge/ThreeWayMerge   feldweiser 3-Wege-Merge (Import heute, Sync in Phase 3)
├── importexport/         ImportSources (App-.db + CSV-ZIP v1), ImportService (Abgleich/Ersetzen), ExportService, Csv
├── api/                  Dtos, Validation, Errors, DayService (Tagesdetail/-übersicht), EntryService (CRUD, Kataloge, PATCH)
├── auth/AuthService      Setup/Login/Sessions/Rate-Limit
├── backup/               BackupService (VACUUM INTO, Aufbewahrung, Restore), BackupScheduler
├── web/                  Plugins (Security-Header, CSRF, authenticated{}), Routes (/api), WebRoutes (SPA)
└── typegen/              TypeScriptGenerator → web/src/api/types.gen.ts
server/src/main/resources/db/migration/V1__core.sql
web/src/{api, components, features/<bereich>, i18n/{de,en}.ts, lib, router.tsx, theme.ts}
fixtures/make_fixture.py  erzeugt app-backup-v1.db + app-export-v1.zip (Room-Schema v1, 120 Tage, eingebaute Trigger)
```

## Datenmodell & Regeln (wichtig!)

- Spiegeltabellen = Room-Schema v1 der App, **gleiche Tabellen- und Spaltennamen (camelCase)**, plus `rev`, `deleted`, `updatedBy`, `origin`.
  Server-Erweiterungen: food_items (isActive, histamineLevel, isLiberator, isDaoBlocker, tolerance, notes), tags.isActive,
  meal_entries.preparation, medication_defs (kind, asNeeded, brand, excipients).
- **Nie hart löschen** – immer `RowStore.tombstone`. Kataloge: archivieren (`isActive=false`); Löschen nur wenn unbenutzt.
- **Jeder Schreibzugriff über `RowStore.put`** innerhalb `db.write { }` → schreibt `change_log` (dessen Key = neue `rev`).
- `daily_logs`: ID ist **immer** `Ids.dailyLogId(date)` (UUIDv5, Namespace `9b3f5c2e-6d4a-4e1b-8f7c-2a5d9e0b1c34` – die App muss denselben nutzen).
- `meal_food_cross_ref` wird nie direkt gesynct: Mahlzeiten tragen `foodIds`.
- Fremdschlüssel ohne ON-DELETE-Aktionen, `DEFERRABLE INITIALLY DEFERRED`.
- Web-PUT/DELETE brauchen `baseRev` → 409 `stale` bei Abweichung. DailyLog wird feldweise per PATCH geändert.
- Import-Abgleich: Basis = `import_base` (letzter Handy-Stand je Zeile); nur Spalten der Quelle werden verglichen.
- Neue Migration = neue Datei `V<n>__name.sql`; bestehende nie ändern. Tabellen-Umbau nur als Java-Migration ohne Transaktion.

## Konventionen

- Sprache im Code: Englisch. UI-Texte nur über `web/src/i18n/de.ts` **und** `en.ts` (en ist gegen de typisiert).
- Commits: Englisch, conventional commits (feat/fix/ci/docs/test/chore).
- Kommentare nur für nicht-offensichtliches „Warum“.
- DTO geändert → `UPDATE_TS_TYPES=1 ./gradlew :server:test --tests '*TsTypesTest*'` (CI schlägt sonst fehl).
- Blockierendes JDBC in Routen immer in `withContext(Dispatchers.IO)`.
- Fehler als `ApiException(status, code)`; Codes werden im Web unter `errors.<code>` übersetzt.

## Arbeiten in der Cloud-Session

- npm braucht: `NO_PROXY=localhost no_proxy=localhost npm --noproxy=localhost install` (globale npmrc nimmt die Registry vom Proxy aus).
- Kein Docker-Daemon → Image-Build/Smoke-Test nur in CI.
- E2E lokal: `./gradlew :server:installDist && cd web && npm run build && npx playwright test`
  (Screenshots mit `SCREENSHOT_DIR=<pfad>`).

## Roadmap / Status

- [x] Phase 0 – Fundament (Container, Auth, Backups, CI)
- [x] Phase 1 – Import/Export mit 3-Wege-Abgleich, Tagebuch, Tabelle, Trends, Kataloge
- [ ] Checkpoint: Nutzer deployt aufs Homelab und importiert sein Backup → Feedback
- [ ] Phase 2 – Symptome/Episoden (sync-fähig entwerfen!), Trigger-Analyse, gute/schlechte Tage, Korrelationen
- [ ] Phase 3a – App-Härtung (eigenes App-Release: Schema-Export, v5-IDs, Archiv statt Löschen, kein REPLACE)
- [ ] Phase 3b – Sync (Regeln in `docs/sync-protocol.md` sind verbindlich), Swagger/OpenAPI-Doku
- [ ] Phase 4 – Austesten, Therapiephasen, Labor & Dokumente, Vitals/Stehtest, Arztbericht & Notfallausweis
- [ ] Phase 5 – Health Connect, Erinnerungen, multivariate Modelle
