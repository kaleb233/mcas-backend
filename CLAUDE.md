# CLAUDE.md – Gemeinsames Gedächtnis für alle Claude Code Sessions

## Projekt

MCAS Tracker Server – selbst gehostetes Backend + Desktop-Web-App zur Android-App `kaleb233/mcas-app`.
Single-User. Ziel: Erfassen und Auswerten, um individuelle MCAS-Auslöser zu finden („was geht, was nicht“).
Deployment wie Actual Budget: **ein Container, ein `/data`-Volume, SQLite**.
**Öffentlich:** Repo und Image `ghcr.io/kaleb233/mcas-backend` sind public, Lizenz AGPL-3.0-only (`LICENSE`).
Die App `kaleb233/mcas-app` bleibt privat (Signier-Keystore im Repo).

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
│                         Values (Typ-Konvertierung, JSON), Ids (UUIDv5 DailyLog, Tokens), Seeds (Symptom-Katalog),
│                         SettingsStore, Jdbc-Helfer
├── analysis/             Reactions (Ereignisse → Reaktions-Cluster), NightNormalization (Alt-Aufwachzeiten +24 h),
│                         AnalysisData (Laden je Zeitraum), Blocks, Outcomes/ReactionShifter (Verschiebetest),
│                         TriggerAnalysis, DayAnalysis, Correlations, Stats, AnalysisService (Parameter, Cache, DTOs)
├── merge/ThreeWayMerge   feldweiser 3-Wege-Merge (Import heute, Sync in Phase 3)
├── importexport/         ImportSources (App-.db + CSV-ZIP v1), ImportService (Abgleich/Ersetzen), ExportService, Csv
├── api/                  Dtos, Validation, Errors, DayService (Tagesdetail/-übersicht, Reaktionen, Zeitfenster-Timeline),
│                         EntryService (CRUD, Kataloge, PATCH)
├── auth/AuthService      Setup/Login/Sessions/Rate-Limit
├── backup/               BackupService (VACUUM INTO, Aufbewahrung, Restore), BackupScheduler
├── web/                  Plugins (Security-Header, CSRF, authenticated{}), Routes (/api), WebRoutes (SPA)
└── typegen/              TypeScriptGenerator → web/src/api/types.gen.ts
server/src/main/resources/db/migration/V1__core.sql, V2__symptoms_episodes.sql
web/src/{api, components, features/<bereich>, i18n/{de,en}.ts, lib, router.tsx, theme.ts}
fixtures/make_fixture.py  erzeugt app-backup-v1.db + app-export-v1.zip (Room-Schema v1, 120 Tage, eingebaute Trigger)
```

## Datenmodell & Regeln (wichtig!)

- Spiegeltabellen = Room-Schema v1 der App, **gleiche Tabellen- und Spaltennamen (camelCase)**, plus `rev`, `deleted`, `updatedBy`, `origin`.
  Server-Erweiterungen: food_items (isActive, histamineLevel, isLiberator, isDaoBlocker, tolerance, notes), tags (isActive,
  symptomDefId), meal_entries.preparation, medication_defs (kind, asNeeded, brand, excipients), daily_logs.symptomFree.
- Server-eigene Tabellen (V2, gleiche Konventionen, sync-fähig): `symptom_defs`, `symptom_entries`, `episodes`.
  Listen-Spalten (`suspectedFoodIds`, `suspectedTagIds`) sind `ColType.JSON_LIST` (JSON-Array, sortiert, als Menge verglichen).
- `TableSpec.appCsvHeader` ≠ null ⇔ Tabelle kommt aus der App (`Tables.app`). **Import und App-CSV-Export nur über
  `Tables.app`** – sonst tombstonet ein Ersetzen-Import die Server-Tabellen. Gesamtexport/Backup nutzen `Tables.all`.
- Symptom-Seeds: ID = UUIDv5(Namespace `4f6a2c1e-8b3d-4a7f-9e5c-1d2b3c4d5e6f`, `"symptom:<seedKey>"`), `name = null` →
  lokalisierter Name (`symptoms.<seedKey>` in i18n). Eingefügt nur, wenn die ID fehlt (auch nicht als Tombstone).
- **Nie hart löschen** – immer `RowStore.tombstone`. Kataloge: archivieren (`isActive=false`); Löschen nur wenn unbenutzt.
- **Jeder Schreibzugriff über `RowStore.put`** innerhalb `db.write { }` → schreibt `change_log` (dessen Key = neue `rev`).
- `daily_logs`: ID ist **immer** `Ids.dailyLogId(date)` (UUIDv5, Namespace `9b3f5c2e-6d4a-4e1b-8f7c-2a5d9e0b1c34` – die App muss denselben nutzen).
- `meal_food_cross_ref` wird nie direkt gesynct: Mahlzeiten tragen `foodIds`.
- Fremdschlüssel ohne ON-DELETE-Aktionen, `DEFERRABLE INITIALLY DEFERRED`.
- Web-PUT/DELETE brauchen `baseRev` → 409 `stale` bei Abweichung. DailyLog wird feldweise per PATCH geändert.
- Import-Abgleich: Basis = `import_base` (letzter Handy-Stand je Zeile); nur Spalten der Quelle werden verglichen.
- Import „Nur ergänzen“ (`mode=add`): fügt nur unbekannte Zeilen ein, ändert/löscht nie, ordnet Kataloge über den Namen
  zu (Behälter: Name + Volumen) und fasst `import_base` und das Backup-Wasserzeichen nicht an – sonst hielte der nächste
  Handy-Abgleich die ergänzten Zeilen für „auf dem Handy gelöscht“.
- Neue Migration = neue Datei `V<n>__name.sql`; bestehende nie ändern. Tabellen-Umbau nur als Java-Migration ohne Transaktion.

## Reaktionen (Basis der Analyse)

- Ereignisse: Symptom-Einträge ab Schwere 2 (`timestamp` = Beginn, nicht Erfassung), Episoden-Beginn und SYMPTOM-Tags,
  die live erfasst wurden (|timestamp − createdAt| ≤ 2 min, gelten als „Zeit ungefähr“). Nachgetragene SYMPTOM-Tags
  zählen nur auf Tagesebene.
- Cluster (`Reactions.cluster`): Episoden schlucken Ereignisse von 1 h vor Beginn bis 2 h nach Ende (offen = 6 h);
  sonst gehört ein Ereignis zur laufenden Reaktion, wenn es ≤ 2 h nach dem vorherigen kommt, max. 6 h ab Beginn.
- Symptomlast eines Tages = Σ über Organsysteme der Max-Schwere. Ein SYMPTOM-Tag zählt als Schwere 2 im Organsystem
  seines `symptomDefId`, ohne Zuordnung unter OTHER.
- Nacht-Normalisierung nur in Lese-Sichten: Aufwach-Zeit 22–26 h vor `createdAt` → +24 h (Alt-Bug der App).

## Analyse (Methodik verbindlich in `docs/analysis.md`)

- Vergleich in Zellen Uhrzeit-Slot × ~4-Wochen-Block × Phase (kurz nach Reaktion ja/nein); kleine Zellen werden je
  Slot/Phase gepoolt. Mahlzeiten während einer aktiven Reaktion zählen nicht.
- Entscheidung: CMH-z gegen das 95. Perzentil des Maximums über Tages-Verschiebungen (nur über **beobachtete** Tage
  verschieben – sonst verschlucken Lücken Reaktionen und die Schwelle fällt). `verdächtig` = z > Schwelle, O ≥ 3, n ≥ 5.
- Null-Kalibrierung ist ein Test (`AnalysisTest`): Änderungen an der Methode müssen ihn bestehen (≤ 10 % Fehlalarme).
- Nie den Verträglichkeits-Status automatisch setzen; keine „schützend“-Listen; Grad ≥ 3 / Atemwege / Kreislauf im
  Fenster → „mit Arzt besprechen“ (unabhängig von den gewählten Quellen).

## Konventionen

- **Öffentliches Repo:** niemals echte Gesundheitsdaten, Backups, Exporte, `data/`-Inhalte, Tokens oder Passwörter
  committen. Fixtures, Testdaten und Screenshots nur synthetisch (`fixtures/make_fixture.py`).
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
- [x] Checkpoint: Nutzer deployt aufs Homelab und importiert sein Backup (28.11.2026) → Feedback läuft
- [x] Phase 2a – Symptome & Reaktionen (Katalog mit Seeds, Episoden, Vorgeschichte, Notfall-Labor-Checkliste)
- [x] Phase 2b – Trigger-Analyse (geschichtetes O/E + Tages-Verschiebetest), gute/schlechte Tage, Korrelationen, Übersicht
- [ ] Phase 2c – KI-Auswertung (optional): beliebiger OpenAI-kompatibler Endpunkt (OpenAI, Anthropic, Gemini, Mistral,
      OpenRouter oder lokal: Ollama, LM Studio, llama.cpp, vLLM). Stufe 1 erklären (Analyse, Schub-Nachbesprechung,
      Wochenrückblick, Datenqualität), Stufe 2 Vorschläge (Notizen → Auslöser, Lebensmittel-Eigenschaften,
      Hilfsstoff-Check), Stufe 3 Chat und Entwürfe (mit Phase 4). Opt-in, datensparsam, die KI schreibt und rechnet
      nie selbst – Konzept in `docs/ai.md`
- [ ] Phase 3 – **Neu (Nutzer, 26.11.2026, noch nicht endgültig):** Die Android-App wird voraussichtlich neu als
      Client dieses Backends geschrieben. Dann entfallen App-Härtung (3a) und Outbox-Sync (3b); stattdessen
      Geräte-Token, OpenAPI-Doku und eine API, die für einen mobilen Client (ggf. mit Offline-Warteschlange) taugt.
      Die alte App bleibt nur Datenquelle (Import). Neue Tabellen müssen nicht Room-kompatibel sein;
      `docs/sync-protocol.md` ist bis dahin nur Referenz.
- [ ] Phase 4 – Austesten, Therapiephasen, Labor & Dokumente, Vitals/Stehtest, Arztbericht & Notfallausweis
      (zusammen mit KI-Stufe 3: Arzttermin vorbereiten, Austest-Assistent, Notfallausweis-Text)
- [ ] Phase 5 – Health Connect, Erinnerungen, multivariate Modelle
