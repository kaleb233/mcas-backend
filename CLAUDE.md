# CLAUDE.md – Gemeinsames Gedächtnis für alle Claude Code Sessions

## Projekt

MCAS Tracker Server – selbst gehostetes Backend + Desktop-Web-App; der mobile Client (native Android-App) entsteht
in Phase 3 im Repo `kaleb233/mcas-app-android`.
Single-User. Ziel: Erfassen und Auswerten, um individuelle MCAS-Auslöser zu finden („was geht, was nicht“).
Deployment wie Actual Budget: **ein Container, ein `/data`-Volume, SQLite**.
**Öffentlich:** Repo und Image `ghcr.io/kaleb233/mcas-backend` sind public, Lizenz AGPL-3.0-only (`LICENSE`).

## Dokumentation (bei Bedarf lesen, beim Ändern mitpflegen)

| Datei | Inhalt |
|---|---|
| `docs/roadmap.md` | Produktplan, Nutzer-Entscheidungen, Stand, **Spezifikation des nächsten Schritts**, bekannte Grenzen |
| `docs/architecture.md` | Aufbau Server/Web, Datenfluss, Schreibpfad, Analyse-Pipeline, Auslieferung |
| `docs/adr/` | Grundsatzentscheidungen mit Begründung (neue Entscheidung = neue ADR-Datei) |
| `docs/analysis.md` | verbindliche Methodik der Analyse, Labor-Einheiten und Tryptase-Regel, Ruhewerte und Stehtest |
| `docs/ai.md` | Konzept KI-Auswertung (Phase 2c) |
| `docs/testing.md` | Tests, Fixture-Fakten, Null-Kalibrierung, E2E |
| `docs/deployment.md`, `README.md` | Betrieb und Funktionen für Nutzer |
| `docs/sync-protocol.md` | früherer Sync-Entwurf, nicht mehr maßgeblich – gültige Regeln zu Identität, Merge und Tombstones stehen hier, in ADR 0004 und in der Phase-3-Spezifikation der Roadmap |
| `CONTRIBUTING.md`, `SECURITY.md` | für das öffentliche Repo |

## Arbeitsweise

- Ablauf je Phase: planen → Nutzer gibt frei → umsetzen mit Tests → ein PR → Nutzer merged. `main` baut automatisch
  Image und Release; der Nutzer deployt und testet selbst.
- Das Homelab (Docker-Host, VPN, Reverse Proxy, Backups dort) betreibt der Nutzer selbst – gehört nicht zum Projekt,
  nicht danach fragen.
- Gespräch, Doku und Oberfläche auf Deutsch, Code und Commits auf Englisch. Der Nutzer schätzt direkte Empfehlungen.
- Abweichungen vom freigegebenen Plan offen benennen und begründen (in PR und Doku).
- Feedback mit echten Daten nie in öffentliche Issues; Screenshots für Doku nur aus den synthetischen Testdaten.
- Repos: gearbeitet wird nur in `mcas-backend` und `mcas-app-android` (mobiler Client); keine weiteren Repos
  einbinden (`add_repo`).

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
├── db/                   Database (1 Writer IMMEDIATE + Reader-Pool), Tables (Registry, ColType JSON_LIST/JSON), RowStore (Writes + change_log),
│                         Values (Typ-Konvertierung, JSON), Ids (UUIDv5 DailyLog, Tokens), Seeds (Symptom- und Labortest-Katalog),
│                         SettingsStore, Jdbc-Helfer
├── analysis/             Reactions (Ereignisse → Reaktions-Cluster), NightNormalization (Alt-Aufwachzeiten +24 h),
│                         AnalysisData (Laden je Zeitraum), Blocks, Outcomes/ReactionShifter (Verschiebetest),
│                         TriggerAnalysis, DayAnalysis, Correlations, Stats, AnalysisService (Parameter, Cache, DTOs),
│                         Regimens + TherapyChanges (Medikamentenänderungen), Therapy + BeforeAfter (Adhärenz, Vorher/Nachher),
│                         ChallengeEvaluator + Safety (Austest-Auswertung, „nur nach ärztlicher Rücksprache“),
│                         LabUnits (Einheiten-Arten, exakte Zehnerpotenzen) + LabReport (Reihen, Tryptase-Regel),
│                         RestingVitals (Ruhewerte je Tag/Lage, Hauptlage) + StandTestEvaluator (Puls-/Blutdruck-Befund)
├── merge/ThreeWayMerge   feldweiser 3-Wege-Merge (heute für den Import; Basis für künftige Clients)
├── importexport/         ImportSources (App-.db + CSV-ZIP v1), ImportService (Abgleich/Ersetzen), ExportService, Csv
├── api/                  Dtos, Validation, Errors, DayService (Tagesdetail/-übersicht, Reaktionen, Zeitfenster-Timeline),
│                         EntryService (CRUD, Kataloge, PATCH, prepare-Hook), ScheduleService (Therapiephasen),
│                         ChallengeService (Austeste: CRUD, Auswertung, Vorabprüfung, Status übernehmen),
│                         LabService (Labortests, Werte, Befund als Batch, Bericht),
│                         AttachmentService (Upload, Metadaten, Löschen, Ausliefern, Statistik, Aufräumen),
│                         VitalService (Messungen, Bericht), StandTestService (Stehtest: CRUD, Auswertung, Vorabprüfung),
│                         ProfileService (Singleton-Profil, Upsert mit baseRev), ReportService + ReportDtos (Arztbericht)
├── files/                FileStore (content-adressiert, Staging, Hash-Prüfung), FileTypes (Erkennung am Inhalt),
│                         Exif (JPEG-Kopf), Thumbnails (ImageIO, abgesichert)
├── auth/AuthService      Setup/Login/Sessions/Rate-Limit
├── backup/               BackupService (VACUUM INTO, Aufbewahrung, Restore), BackupScheduler
├── web/                  Plugins (Security-Header, CSRF, authenticated{}), Routes (/api), WebRoutes (SPA)
└── typegen/              TypeScriptGenerator → web/src/api/types.gen.ts
server/src/main/resources/db/migration/V1__core.sql, V2__symptoms_episodes.sql, V3__challenges_schedules.sql,
                                     V4__labs_attachments.sql, V5__vitals_stand_tests.sql, V6__profile.sql
web/src/{api, components, features/<bereich>, i18n/{de,en}.ts, lib, router.tsx, theme.ts}
fixtures/make_fixture.py  erzeugt app-backup-v1.db + app-export-v1.zip (Room-Schema v1, 120 Tage, eingebaute Trigger)
```

## Datenmodell & Regeln (wichtig!)

- Spiegeltabellen = Room-Schema v1 der App, **gleiche Tabellen- und Spaltennamen (camelCase)**, plus `rev`, `deleted`, `updatedBy`, `origin`.
  Server-Erweiterungen: food_items (isActive, histamineLevel, isLiberator, isDaoBlocker, tolerance, notes), tags (isActive,
  symptomDefId), meal_entries.preparation, medication_defs (kind, asNeeded, brand, excipients), daily_logs.symptomFree.
- Server-eigene Tabellen (gleiche Konventionen, sync-fähig): V2 `symptom_defs`, `symptom_entries`, `episodes`;
  V3 `medication_schedules` (Therapiephasen), `food_challenges` (Austeste); V4 `lab_tests` (Katalog), `lab_results`,
  `attachments`; V5 `vital_entries`, `stand_tests`; V6 `profile` (genau eine Zeile).
  Listen-Spalten (`suspectedFoodIds`, `suspectedTagIds`) sind `ColType.JSON_LIST` (JSON-Array, sortiert, als Menge verglichen);
  geordnete Dokumente (`food_challenges.steps`, `stand_tests.readings`, die Listen in `profile`) sind `ColType.JSON`
  (ein Feld, Reihenfolge zählt).
- `TableSpec.appCsvHeader` ≠ null ⇔ Tabelle kommt aus der App (`Tables.app`). **Import und App-CSV-Export nur über
  `Tables.app`** – sonst tombstonet ein Ersetzen-Import die Server-Tabellen. Gesamtexport/Backup nutzen `Tables.all`.
- Symptom-Seeds: ID = UUIDv5(Namespace `4f6a2c1e-8b3d-4a7f-9e5c-1d2b3c4d5e6f`, `"symptom:<seedKey>"`), `name = null` →
  lokalisierter Name (`symptoms.<seedKey>` in i18n). Eingefügt nur, wenn die ID fehlt (auch nicht als Tombstone).
  Labortest-Seeds genauso mit `"labtest:<seedKey>"` und `labTests.<seedKey>`; `Seeds.ensure` läuft beim Start und
  nach jedem Wiederherstellen.
- **Nie hart löschen** – immer `RowStore.tombstone`. Kataloge: archivieren (`isActive=false`); Löschen nur wenn unbenutzt
  (`usageCount` je Katalog pflegen, sonst ist ein benutzter Eintrag löschbar). `EntryService.delete` setzt optionale
  Verweise lebender Zeilen auf die gelöschte Zeile auf `null` (generisch über `TableSpec.fks`); der Import nicht.
- **Jeder Schreibzugriff über `RowStore.put`** innerhalb `db.write { }` → schreibt `change_log` (dessen Key = neue `rev`).
- `daily_logs`: ID ist **immer** `Ids.dailyLogId(date)` (UUIDv5, Namespace `9b3f5c2e-6d4a-4e1b-8f7c-2a5d9e0b1c34` – jeder Client muss denselben nutzen).
- `meal_food_cross_ref` wird nie direkt gesynct: Mahlzeiten tragen `foodIds`.
- Fremdschlüssel ohne ON-DELETE-Aktionen, `DEFERRABLE INITIALLY DEFERRED`.
- Web-PUT/DELETE brauchen `baseRev` → 409 `stale` bei Abweichung. DailyLog wird feldweise per PATCH geändert.
- Import-Abgleich: Basis = `import_base` (letzter Handy-Stand je Zeile); nur Spalten der Quelle werden verglichen.
- Import „Nur ergänzen“ (`mode=add`): fügt nur unbekannte Zeilen ein, ändert/löscht nie, ordnet Kataloge über den Namen
  zu (Behälter: Name + Volumen) und fasst `import_base` und das Backup-Wasserzeichen nicht an – sonst hielte der nächste
  Handy-Abgleich die ergänzten Zeilen für „auf dem Handy gelöscht“.
- Neue Migration = neue Datei `V<n>__name.sql`; bestehende nie ändern. Tabellen-Umbau nur als Java-Migration ohne Transaktion.
- Austeste ([ADR 0012](docs/adr/0012-challenges-therapy-phases.md)): Urteil und Verträglichkeit setzt **nur** der Mensch
  (`apply-verdict`), „im Austest“ wird abgeleitet; `status` ≠ `verdict` (UNCLEAR übernimmt nichts); höchstens ein ACTIVE;
  Starten im Sicherheitsfall nur mit frischer Bestätigung (`safetyConfirmedAt`, Server erzwingt 409). Die Auswertung
  (`GET …/evaluation`) schreibt nie; geänderte Mahlzeit-Links müssen lebend sein und das Lebensmittel enthalten.
- Therapiephasen: keine Überlappung je Medikament (409 `schedule_overlap`), Dosiswechsel über `POST …/change` (atomar).
  Lebensmittel/Medikamente mit Austest bzw. Phase sind „in use“ und kommen nach Handy-Löschung archiviert zurück.
- Austest-, Labor-, Datei-, Stehtest- und Profil-Writes zählen nicht zur Analyse-Cache-Version (`AnalysisService.IGNORED_TABLES`);
  `vital_entries` zählt nur für die Zusammenhänge (`version(withVitals = true)`); Phasen schon (Blockgrenzen).
- Laborwerte ([ADR 0013](docs/adr/0013-labs-files.md)): Wert, Vergleichszeichen, Text, Einheit und Referenz **genau wie
  im Befund**; umgerechnet wird nur in `LabUnits` für Diagramm und Tryptase-Regel (Zehnerpotenzen, nie molar). Ein Befund
  → viele Werte über `lab_results.attachmentId`. Tryptase-Regel: akut ≥ 1,2 × Basis + 2 ng/ml, Basis = nächster
  Basiswert ohne Reaktion in den 24 h davor; Wortwahl „erfüllt das Konsens-Kriterium“, nie Diagnose.
- Dateien: `/data/files/<aa>/<sha256>`, Typ/Größe/Hash immer vom Server (JPEG, PNG, WebP, HEIC/HEIF, PDF – nie SVG,
  HTML, Text). Pfade **nur** über `FileStore` aus geprüften Hashes (Hashes aus der DB sind nicht vertrauenswürdig).
  Upload in einem Schritt; Löschen: Tombstone committen, dann im zweiten `db.write` die Datei entfernen, wenn kein
  lebender Anhang sie noch nutzt. Backups enthalten nur die DB (Entscheidung des Nutzers); „Aufräumen“ nur von Hand
  und nie für Dateien, die ein aufbewahrtes Backup kennt. `/data/cache` (Vorschaubilder) ist abgeleitet.
- Vitals ([ADR 0014](docs/adr/0014-vitals-stand-test.md)): Ruhewerte = Median je Tag und Lage ohne Messungen während
  einer Reaktion (Symptom ohne Dauer 1 h), abgeleitet, nie gespeichert; Trends/Tabelle/Zusammenhänge nutzen die
  Hauptlage (meiste Tage, Gleichstand sitzend). Vitals nie in Auslöser-/Tage-Analyse oder „beobachtete Tage“.
- Stehtest: Werte als JSON-Dokument (nie `vital_entries`); Beschwerden nur als feste Codes
  (`StandTestEvaluator.SYMPTOMS`), **nie** als Symptom-Einträge (wären sonst Reaktionen). Zwei Befunde: Puls ≥ 30 in
  ≥ 2 Messungen der Stehminuten 1–10; Blutdruck-Abfall ≥ 20/10. „Entspricht dem Puls-Kriterium“ nur mit gemessenem
  Blutdruck ohne Abfall; abgebrochene/kurze Tests nie „nicht erfüllt“; Minute 0 zählt nicht. Wortwahl nie
  „positiv/negativ/normal/unauffällig“, kein POTS-Badge; Sicherheits-Checkliste nur im Browser (Bestätigung, keine Sperre).
- Profil ([ADR 0015](docs/adr/0015-doctor-report-emergency-card.md)): genau eine Zeile mit fester ID
  `UUIDv5(Seeds.NAMESPACE, "profile:singleton")`, Upsert per `PUT /api/profile` mit `baseRev` (0 = noch keins). Alles
  trägt die Person ein: **nie** Diagnosen vorschlagen (auch nicht aus Analyse, Tryptase oder Stehtest), Übernahme aus
  dem Katalog nur per Knopf und **nie mit Dosis**. Nicht im App-Import, aber in Gesamtexport und Backup.
- Arztbericht (`GET /api/reports/doctor`): stellt nur zusammen, rechnet nichts Neues und schreibt nie. Auslöser-Hinweise
  („verdächtig“ + nachrangig „beobachten“) aus dem Standard-Analysezeitraum, Austeste nur mit dem Urteil des Menschen,
  kein Vorher/Nachher, Tagebuch-Notizen nur mit Häkchen. Wortwahl wie in der Web-App („nach“, nie „durch“) – ein Vitest
  prüft `reports`, `profile` und `card`.
- Notfallausweis: nie still kürzen – auf der Karte nur ganze Einträge, sonst „+N → Beiblatt / see sheet“, plus
  Überlauf-Prüfung im DOM; das Beiblatt hat alles. Überschriften über `i18n.getFixedT('de'/'en')`. Druckauftrag des
  Berichts in `localStorage` (`mcas.report.job`, nie in der URL), beim Abmelden löschen.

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
  Slot/Phase gepoolt. Mahlzeiten während einer aktiven Reaktion zählen nicht. Blockgrenzen aus `TherapyChanges`:
  Therapiephasen (Start, Dosiswechsel, Absetzen, Ende der Anlaufzeit), für Medikamente ohne Phase geschätzte Regime.
- Entscheidung: CMH-z gegen das 95. Perzentil des Maximums über Tages-Verschiebungen (nur über **beobachtete** Tage
  verschieben – sonst verschlucken Lücken Reaktionen und die Schwelle fällt). `verdächtig` = z > Schwelle, O ≥ 3, n ≥ 5.
- Null-Kalibrierung ist ein Test (`AnalysisTest`, auch mit Phasen): Änderungen an der Methode müssen ihn bestehen (≤ 10 % Fehlalarme).
- Vorher/Nachher (`BeforeAfter`): 4 Wochen je Seite auf Routinetagen, gepooltes t-Intervall mit Korrelations-Korrektur,
  laufende Fenster ohne Einordnung; Kalibrierung in `TherapyTest` (≤ 10 %). Wortwahl „nach“, nie „durch“.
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
- Ein kalter Gradle-Download (leerer `GRADLE_USER_HOME`) scheitert über den Proxy der Cloud-Session oft mit 404/429;
  mit dem vorhandenen Cache und `--offline` prüfen. Neue Abhängigkeits-Konfigurationen in `:server:resolveDependencies`
  aufnehmen, sonst lädt der Docker-Build sie bei jeder Quelländerung neu.
- E2E lokal: `./gradlew :server:installDist && cd web && npm run build && npx playwright test`
  (Screenshots mit `SCREENSHOT_DIR=<pfad>`).

## Stolpersteine

- Mantine 9: `Grid` nimmt `gap` (nicht `gutter`); `Select` hat die Rolle `combobox`; die Radios von `SegmentedControl`
  sind versteckt – im E2E das Label anklicken. Modale Dialoge erst nach `onExitTransitionEnd` leeren (`useModalItem`).
- TanStack Table bleibt auf v8 (v9 hat eine neue API). Playwright bleibt auf 1.63 (vorinstalliertes Chromium).
- ECharts: `visualMap` braucht `dimension`, wenn die Datenpunkte zusätzliche Spalten tragen; eine y-Achse pro Diagramm.
- Deutsche Prozentangaben aus `toLocaleString` enthalten ein geschütztes Leerzeichen (`18\u00a0%`).
- i18next: `count` als Platzhalter löst Pluralformen aus (`key_one`/`key_other`) – für reine Zahlen andere Namen nehmen.
- Analyse-Ergebnisse sind gecacht (Schlüssel: Parameter + höchste `rev` + Epoche, 10 min); Tests rufen Engines direkt.
- Kotlin-DTO-Felder mit Default werden im TS-Typ optional (`reasons?: string[]`) – im Web `?? []` nutzen.
- Backtick-Testnamen in Kotlin dürfen kein `:` enthalten (JVM).
- i18n-Schlüssel wiederholen sich in verschiedenen Bereichen (`profile.severe`, `card.severe`) – bei Skript-Änderungen
  den Bereich mitprüfen; `t()` ist untypisiert, ein gelöschter Schlüssel fällt erst in der Oberfläche auf.
- Seiten mit ECharts lazy laden (`lazyRouteComponent`), sonst landet ECharts im Haupt-Chunk.
- Ktor kann gesetzte Header nicht entfernen: Die CSP schreibt `SecurityHeaders` erst beim Senden; eine Route ersetzt
  sie über das Call-Attribut `CspOverride` (leer = keine CSP, z. B. für PDFs). `LocalPathContent` braucht den
  Content-Type ausdrücklich (gespeicherte Dateien haben keine Endung). `filename*` nur für Nicht-ASCII-Namen.
- Bilder dekodieren nur über `Thumbnails` (Pixelgrenzen, PNG-Chunk-Prüfung, `Semaphore(1)`, „pending“-Marker) –
  `-XX:+ExitOnOutOfMemoryError` beendet sonst bei einem präparierten Bild den Server.
- E2E-Dateien werden ohne Node-Typen geprüft: `Buffer` über `globalThis` holen (siehe `smoke.spec.ts`). Headless
  Chromium lädt PDFs herunter statt sie anzuzeigen; HEAD-Anfragen beantwortet der Server nicht (für Header-Checks GET).
- Geführter Stehtest: Zeit immer aus `Date.now()`-Differenzen (`lib/vitals.clockAt`), nie Ticks zählen – Browser
  drosseln Hintergrund-Tabs und gesperrte Bildschirme. Ton nur per Oszillator (CSP sperrt `data:`-Audio),
  `AudioContext` im Klick erzeugen; Wake Lock gibt es nur im sicheren Kontext. Im E2E die Zeit per
  `page.clock.install` + `fastForward` vorspulen (Uhr läuft danach normal weiter – Anzeigen mit Regex prüfen).
- Druckseiten (`/print/*`, außerhalb von `AppLayout`): eigene CSS-Klassen mit Präfix (`.mcas-paper`, `.mcas-ec-*`) –
  `.mcas-card` ist die Karten-Klasse der ganzen App (ein Konflikt ließ alle Karten auf 85,6 mm schrumpfen). `@page`
  je Druckseite als eigenes `<style>`; Papier immer schwarz auf weiß (Dunkelmodus egal); Diagramme mit
  `renderer="svg"`, fester Breite, ohne Animation; `data-ready` erst nach `document.fonts.ready` + `img.decode()`.
  Im E2E `page.pdf({ preferCSSPageSize: true })` (nur Chromium; A4 kommt als 594,96 × 841,92 pt). Mantine-`Switch`:
  das unsichtbare Input liegt über dem Label – im E2E `getByRole('switch', { name }).check()`.

## Roadmap / Status (Details und Spezifikationen: `docs/roadmap.md`)

- [x] Phase 0–1 – Fundament, Import/Export mit 3-Wege-Abgleich, Tagebuch, Tabelle, Trends, Kataloge (#1)
- [x] Phase 2a/2b – Symptome & Reaktionen, Analyse (Auslöser, Tage, Zusammenhänge), Übersicht (#2, #3)
- [x] Öffentlich unter AGPL-3.0 (#4); Import-Modus „Nur ergänzen“ (#5)
- [x] Checkpoint: Homelab-Deploy und echte Daten importiert (28.11.2026) – läuft, kein offenes Feedback
- [x] Phase 4a – Austesten & Therapiephasen (#7)
- [x] Phase 4b – Labor, Dokumente & Fotos (#8)
- [x] Phase 4c – Vitals & Stehtest (#9)
- [x] Phase 4d – Arztbericht & Notfallausweis (#10)
- [ ] **Nächster Schritt: Phase 3 – neuer mobiler Client** (native Android-App im Repo `mcas-app-android`,
  eigenständig oder mit Server; Spezifikation und offene Fragen in `docs/roadmap.md`)
- [ ] Phase 2c – KI-Auswertung, optional (`docs/ai.md`)
- [ ] Phase 5 – Health Connect, Erinnerungen, multivariate Modelle
