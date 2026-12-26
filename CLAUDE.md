# CLAUDE.md – Gemeinsames Gedächtnis für alle Claude Code Sessions

## Projekt

MCAS Tracker Server – selbst gehostetes Backend + Desktop-Web-App; der mobile Client (native Android-App, drei Modi:
Client / Standalone / Standalone + Sync) entsteht in Phase 3 im Repo `kaleb233/mcas-app-android` und teilt sich mit
dem Server das Gradle-Modul `core` (Git-Submodul im App-Repo).
Single-User. Ziel: Erfassen und Auswerten, um individuelle MCAS-Auslöser zu finden („was geht, was nicht“).
Deployment wie Actual Budget: **ein Container, ein `/data`-Volume, SQLite**.
**Öffentlich:** Repo und Image `ghcr.io/kaleb233/mcas-backend` sind public, Lizenz AGPL-3.0-only (`LICENSE`).

## Dokumentation (bei Bedarf lesen, beim Ändern mitpflegen)

| Datei | Inhalt |
|---|---|
| `docs/roadmap.md` | Produktplan, Nutzer-Entscheidungen, Stand, **Spezifikation des nächsten Schritts**, bekannte Grenzen |
| `docs/architecture.md` | Aufbau Server/Web, Datenfluss, Schreibpfad, Analyse-Pipeline, Auslieferung |
| `docs/adr/` | Grundsatzentscheidungen mit Begründung (neue Entscheidung = neue ADR-Datei) |
| `docs/analysis.md` | verbindliche Methodik der Analyse und des Vergleichs von Versuchen, Labor-Einheiten und Tryptase-Regel, Ruhewerte und Stehtest |
| `docs/ai.md` | Konzept KI-Auswertung (Phase 2c) |
| `docs/testing.md` | Tests, Fixture-Fakten, Null-Kalibrierung, E2E |
| `docs/deployment.md`, `README.md` | Betrieb und Funktionen für Nutzer |
| `docs/openapi.json` | die REST-API als OpenAPI 3.1, erzeugt aus den Endpunkt-Beschreibungen in `core` |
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

- **Server:** Kotlin 2.4, Ktor 3.6 (Netty), JVM 21, kotlinx.serialization, Gradle 9.9 (Kotlin DSL + Version Catalog);
  QR-Codes mit `io.nayuki:qrcodegen`
- **Kern (`core`):** reines Kotlin/JVM, `-Xjdk-release=17`, nur kotlinx.serialization – kein Ktor, kein JDBC, keine
  Systemuhr/-zeitzone (wird übergeben); geteilt mit der Android-App, die damit auch im Standalone-Modus speichert
  ([ADR 0021](docs/adr/0021-standalone-core.md)). Nur Java-APIs von Android 10: animal-sniffer prüft `main` und die
  Test-Fixtures gegen die Signaturen von API 29 (`./gradlew :core:check`; fällt z. B. bei `List.of`, `readAllBytes`,
  `HexFormat`, `URLEncoder.encode(s, Charset)` – den Charset-Namen nehmen)
- **DB:** SQLite über die SQL-Schnittstelle `core/store/Sql` + **Tabellen-Registry** (bewusst kein Exposed:
  Import/Merge/Sync laufen generisch über Tabellen-Metadaten); Server: xerial sqlite-jdbc (`JdbcSql`), Flyway;
  Handy: gebündeltes SQLite und der Ausführer `store/Migrations`. Die SQL-Migrationen liegen in `core`.
- **Auth:** Argon2id (password4j), Session-Cookie `mcas_session` (HttpOnly, SameSite=Strict) oder Geräte-Token
  (`Authorization: Bearer mcas_…`), CSRF-Header `X-Requested-With: mcas` Pflicht bei schreibenden `/api`-Aufrufen
  (auch für Geräte), Login-Rate-Limit (gilt auch für Kopplungscodes)
- **Web:** React 19, TypeScript 7, Vite 8, Mantine 9, TanStack Query 5 / Router 1 / Table **8** (v9 hat neue API), ECharts 6 (eigener Wrapper `components/EChart.tsx`), react-i18next, Figtree
- **Tests:** JUnit 5 + Ktor `testApplication`, Vitest, Playwright 1.63 (passt zum vorinstallierten Chromium der
  Cloud-Umgebung); `core` liefert Test-Fixtures mit kotlin.test (Vertrag für jede SQL-Umsetzung, läuft hier und in der App)
- **CI:** `.github/workflows/ci.yml` – `:core:check` (Tests + Android-API-Prüfung), Server-Tests + e2e, Docker-Smoke-Test; auf `main`: Multi-Arch-Image nach `ghcr.io/kaleb233/mcas-backend` (`latest` + `v0.0.N`), Tag + GitHub Release

## Struktur

```
core/src/main/kotlin/com/mcas/core/   (geteilt mit der Android-App)
├── api/                  alle DTOs (Dtos, VitalDtos, AnalysisDtos, ReportDtos, ProfileDtos, DeviceDtos, Errors mit
│                         ErrorCodes), Endpoint<I, O> + Endpoints (jede Operation: Methode, Pfad, Parameter, Body,
│                         Antwort, Access PUBLIC/USER/SESSION/DEVICE), API_VERSION + API_REVISION (ADR 0020),
│                         Protocol (Header, Token-Präfix, Ereignisse, Tagesprotokoll-Felder), McasJson
├── sync/                 Abgleich (ADR 0022): SyncTables (Umfang, Feldgruppen, Verweise, gleiche Namen), SyncService (Server:
│                         changes, push), PhoneSync + run (Handy: übernehmen, fragen, antworten, senden, startOver, Clash),
│                         GroupMerge, PhoneRepair (Namen, Verweise), PhoneRows, SyncMemory (sync_*-Tabellen), SyncIssues
├── Ids.kt, SeedCatalog.kt UUIDv5 (Tagesprotokoll, Seeds, Profil), Client-ID-Prüfung; Symptom- und Labortest-Seeds
├── Rules.kt              erlaubte Werte und Grenzen der Tagebuch-Eingaben und des Profils (`Rules.Profile`; Server
│                         prüft, Clients spiegeln), discussWithDoctor (Grad ≥ 3, Atemwege, Kreislauf)
├── PairingLink.kt, NightTime.kt  Kopplungs-Link mcas://pair (erzeugen, lesen, Code normalisieren); Nacht-Regel
├── merge/                ThreeWayMerge, FieldValues (Vergleich wie gespeichert)
├── store/                Sql/Cursor/SqlDatabase (Schnittstelle, Spalten ab 1 wie JDBC) + ChangeRecorder, Tables (Registry,
│                         ColType JSON_LIST/JSON, prepare-Hooks), Values (Typ-Konvertierung, JSON), RowStore (Writes +
│                         change_log, snapshotAt, Merge), References (wer einen Katalog-Eintrag benutzt), Seeds (ensure),
│                         Migrations (Ausführer fürs Handy, SchemaException)
├── service/              Operations (Endpunkt-Verzeichnis: Server-Routen und LocalApi der App), EntryService (CRUD,
│                         Kataloge, PATCH, Verwendung), DayService (Tagesdetail/-übersicht, Reaktionen, Zeitfenster-
│                         Timeline), ProfileService (Singleton, Upsert mit baseRev), VitalService (Messungen, Bericht),
│                         ScheduleService (Phasen, stop/resume/change, Notizen zu Einnahmen) auf SchedulePlan (reine
│                         Rechenregeln) und StandingIntakes (abgeleitete Einnahmen, ADR 0023), EveningService (Abendantwort,
│                         übliche Mahlzeiten) auf UsualMeals (welcher Eintrag für welche steht, ADR 0024), TrialService (Versuche)
│                         auf Trials (ihre Tage, abgeleitet; neben der Dauermedikation, ADR 0025),
│                         WriteContext (Quelle, Merge-Modus), Validation, DtoMapping + VitalDtoMapping (Stored → DTO)
└── analysis/             Reactions (Ereignisse → Reaktions-Cluster) + NightNormalization (Alt-Aufwachzeiten +24 h),
                          Safety (was eine Ärztin/ein Arzt wissen muss), RestingVitals (Ruhewerte je Tag/Lage, Hauptlage), StandTestEvaluator (Puls-/Blutdruck-Befund),
                          TrialEvaluator (Versuchstage gegen die Tage davor und danach) mit StudentT
core/src/main/resources/db/migration/V1__core.sql … V11__trials.sql   (Flyway und Migrations.SCRIPTS)
core/src/testFixtures/    contract/CoreContract (Fälle + Client-Szenario auf Operations), resources/contract/client-scenario.txt,
                          contract/SyncContract (Fälle des Abgleichs), SyncHistories (Zufallsverläufe), SyncWorld (Testwelt)
server/src/main/kotlin/com/mcas/server/
├── Application.kt        Services (Verdrahtung), main(), mcasModule() (Plugins, StatusPages, Routing)
├── config/AppConfig.kt   Umgebungsvariablen (MCAS_*, TZ, PUID/PGID nur im Entrypoint)
├── db/                   Database (SqlDatabase: 1 Writer IMMEDIATE + Reader-Pool, Flyway, meldet Commits), JdbcSql (Sql über
│                         JDBC), ChangeBus (ChangeRecorder → Live-Ereignisse), Ids (Tokens, Hashes; geteilte IDs aus core),
│                         SettingsStore
├── analysis/             AnalysisData (Laden je Zeitraum), Stretches (Zeiten mit gleich vielen erfassten Tagen), Blocks,
│                         Outcomes/ReactionShifter (Verschiebetest),
│                         TriggerAnalysis, DayAnalysis, Correlations, Stats, AnalysisService (Parameter, Cache, DTOs),
│                         Regimens + TherapyChanges (Medikamentenänderungen), Adherence (IntakeRecord: Einträge und geplante
│                         Einnahmen, Einnahmetreue, Extra-Dosen), Therapy + BeforeAfter (Vorher/Nachher, auch Energie),
│                         ChallengeEvaluator (Austest-Auswertung, „nur nach ärztlicher Rücksprache“, mit core-Safety),
│                         LabUnits (Einheiten-Arten, exakte Zehnerpotenzen) + LabReport (Reihen, Tryptase-Regel)
├── importexport/         ImportSources (App-.db + CSV-ZIP v1), ImportService (Abgleich/Ersetzen), ExportService, Csv
├── api/                  nur Server-Funktionen: ScheduleSuggestions (Vorschläge für die Dauermedikation),
│                         ChallengeService (Austeste: CRUD, Auswertung, Vorabprüfung, Status übernehmen),
│                         LabService (Labortests, Werte, Befund als Batch, Bericht),
│                         AttachmentService (Upload, Metadaten, Löschen, Ausliefern, Statistik, Aufräumen),
│                         StandTestService (Stehtest: CRUD, Auswertung, Vorabprüfung), ReportService (Arztbericht)
├── files/                FileStore (content-adressiert, Staging, Hash-Prüfung), FileTypes (Erkennung am Inhalt),
│                         Exif (JPEG-Kopf), Thumbnails (ImageIO, abgesichert)
├── auth/                 AuthService (Setup/Login/Sessions/Rate-Limit), DeviceService (Kopplungscodes, Geräte-Token,
│                         Widerruf, Erhalt beim Wiederherstellen), PairingQr (Link + QR-Matrix)
├── backup/               BackupService (VACUUM INTO, Aufbewahrung, Restore), BackupScheduler
├── web/                  Plugins (Security-Header, CSRF, authenticated{} mit Session oder Bearer → Caller), Serve
│                         (serve(endpoint), ApiCall.io setzt WriteContext), Routes (/api; Operations-Endpunkte in einer
│                         Schleife, dazu die Server-Routen), LiveEvents (/api/events), WebRoutes (SPA)
└── typegen/              TypeScriptGenerator → web/src/api/types.gen.ts, OpenApiGenerator → docs/openapi.json
web/src/{api, components, features/<bereich>, i18n/{de,en}.ts, lib, router.tsx, theme.ts}
fixtures/make_fixture.py  erzeugt app-backup-v1.db + app-export-v1.zip (Room-Schema v1, 120 Tage, eingebaute Trigger)
```

## Datenmodell & Regeln (wichtig!)

- Spiegeltabellen = Room-Schema v1 der App, **gleiche Tabellen- und Spaltennamen (camelCase)**, plus `rev`, `deleted`, `updatedBy`, `origin`.
  Server-Erweiterungen: food_items (isActive, histamineLevel, isLiberator, isDaoBlocker, tolerance, notes), tags (isActive,
  symptomDefId), meal_entries.preparation, medication_defs (kind, asNeeded, brand, excipients), daily_logs (symptomFree – nur noch
  Altbestand –, thirst, nightRating, complaints).
- Server-eigene Tabellen (gleiche Konventionen, sync-fähig): V2 `symptom_defs`, `symptom_entries`, `episodes`;
  V3 `medication_schedules` (Therapiephasen), `food_challenges` (Austeste); V4 `lab_tests` (Katalog), `lab_results`,
  `attachments`; V5 `vital_entries`, `stand_tests`; V6 `profile` (genau eine Zeile); V9 `intake_exceptions` (was an einer
  geplanten Einnahme anders war); V10 `usual_meals`; V11 `trials` (Versuche).
  Listen-Spalten (`suspectedFoodIds`, `suspectedTagIds`, `usual_meals.foodIds`, `trials.skippedDates`) sind `ColType.JSON_LIST` (JSON-Array, sortiert, als Menge verglichen);
  geordnete Dokumente (`food_challenges.steps`, `stand_tests.readings`, die Listen in `profile`) sind `ColType.JSON`
  (ein Feld, Reihenfolge zählt).
- `TableSpec.appCsvHeader` ≠ null ⇔ Tabelle kommt aus der App (`Tables.app`). **Import und App-CSV-Export nur über
  `Tables.app`** – sonst tombstonet ein Ersetzen-Import die Server-Tabellen. Gesamtexport/Backup nutzen `Tables.all`.
- Symptom-Seeds: ID = UUIDv5(Namespace `4f6a2c1e-8b3d-4a7f-9e5c-1d2b3c4d5e6f`, `"symptom:<seedKey>"`), `name = null` →
  lokalisierter Name (`symptoms.<seedKey>` in i18n). Eingefügt nur, wenn die ID fehlt (auch nicht als Tombstone).
  Labortest-Seeds genauso mit `"labtest:<seedKey>"` und `labTests.<seedKey>`; `Seeds.ensure` läuft beim Start und
  nach jedem Wiederherstellen.
- **Nie hart löschen** – immer `RowStore.tombstone`. Kataloge: archivieren (`isActive=false`); Löschen nur wenn unbenutzt
  (neue Verweise in `References` eintragen – auch Listen wie den Verdacht der Reaktionen –, sonst ist ein benutzter Eintrag
  löschbar; beim Ändern einer Reaktion prüft der Server nur neu hinzugekommene Verdachts-IDs). `EntryService.delete` setzt optionale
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
- Neue Migration = neue Datei `core/src/main/resources/db/migration/V<n>__name.sql` **und** Eintrag in
  `Migrations.SCRIPTS` (sonst scheitert `SchemaRunnerTest`); bestehende nie ändern. Nur SQL, keine Java-Migrationen
  (das Handy hat kein Flyway). Tabellen-Umbau nach dem SQLite-Verfahren (neue Tabelle, kopieren, alte löschen,
  umbenennen); beide Ausführer schalten die Fremdschlüssel dabei ab und prüfen sie vor dem Commit (ADR 0021).
  Vor der Migration sichert der Server selbst (`Services.start` → `BackupService.beforeUpdate`, Art `pre-update`); ohne
  dieses Backup startet er nicht. Neue Backup-Arten auch in `namePattern` und `backups.kinds` (i18n).
- Austeste ([ADR 0012](docs/adr/0012-challenges-therapy-phases.md)): Urteil und Verträglichkeit setzt **nur** der Mensch
  (`apply-verdict`), „im Austest“ wird abgeleitet; `status` ≠ `verdict` (UNCLEAR übernimmt nichts); höchstens ein ACTIVE;
  Starten im Sicherheitsfall nur mit frischer Bestätigung (`safetyConfirmedAt`, Server erzwingt 409). Die Auswertung
  (`GET …/evaluation`) schreibt nie; geänderte Mahlzeit-Links müssen lebend sein und das Lebensmittel enthalten.
- Therapiephasen: keine Überlappung je Medikament (409 `schedule_overlap`), Dosiswechsel über `POST …/change` (atomar).
  Lebensmittel/Medikamente mit Austest bzw. Phase sind „in use“ und kommen nach Handy-Löschung archiviert zurück.
- **Dauermedikation** ([ADR 0023](docs/adr/0023-standing-medication.md)): Einnahmen werden aus Phasen und Notizen abgeleitet
  (`StandingIntakes`), **nie gespeichert**, und machen keinen Tag „erfasst“ oder „beobachtet“. `countsFrom`/`countsUntil` sind
  Zeitpunkte (0 = zählt nur mit Eintrag bzw. nicht ausgeschaltet); `paused` heißt „bis auf Weiteres aus“, nicht beendet.
  - Phasen als Ganzes ändert nur `SchedulePlan` (Grundlage: höchste `rev` der Phasen des Medikaments). Dieselbe Anfrage noch
    einmal ändert nichts, weil dasselbe herauskommt; `SchedulePlanTest` prüft das mit Zufallsfolgen.
  - Notiz = `intake_exceptions` mit `Ids.intakeId(medicationDefId, date, time)`; hängt am Medikament, nicht an der Phase. Beim
    Ändern immer `StandingIntakeDto.notedTime` und `rev` schicken. Zurücksetzen heißt `taken = true` ohne Dosis, nie löschen;
    gelöscht wird sie nur mit der Phase (`ScheduleService.delete`) oder dem Medikament. `taken` und `dose` werden nie gemergt.
  - `countsFrom` auf 0 setzen nimmt auch, was die Phase bisher gezählt hat, und lässt sich nicht zurücknehmen: Formulare sagen das
    vorher. Zusammenfassungen über mehrere Tage nennen jede geplante Dosis einzeln, sonst verschwindet eine Dosisänderung.
  - Wer Einnahmen zählt oder zeigt, nimmt `IntakeRecord` bzw. `standing` dazu, nicht nur `medication_entries`. Ein Eintrag an
    einem Tag, der von selbst zählt, ist eine Extra-Dosis.
  - Nie eine Dosis oder Änderung vorschlagen; Ändern, Pausieren und Beenden zeigen „Änderungen mit Ärztin/Arzt besprechen“.
- **Alles wie immer** ([ADR 0024](docs/adr/0024-evening-answer-usual-meals.md)): Abendantwort = `daily_logs.thirst`/`nightRating`/
  `complaints` (−1, 0 wie immer, +1; **NULL = nicht beantwortet, nie „wie immer“**), gesetzt über `EveningService.answer`.
  - Übliche Mahlzeiten werden **echte Einträge** mit `Ids.usualMealEntryId(id, date)`, nie abgeleitet. Eine andere Mahlzeit ±2 h steht
    für die übliche (Snack nur für Snack); ein gelöschter Eintrag heißt „nicht gegessen“ und kommt nur mit `newId` wieder.
  - Eine Antwort nennt übliche Mahlzeiten mit der `rev`, die die Person sah (`SeenUsualMealInput`), und wird nie gemischt: Hat jemand
    anders geantwortet, 409 `stale`, auch mit Merge-Header.
  - `complaints != null` macht den Tag beobachtet und zum Routinetag; „mehr Beschwerden“, die keine Reaktion mit Uhrzeit erklärt, ist ein
    schlechter Tag ohne Uhrzeit (`AnalysisData.untimedFrom`). Symptomlast ohne Angabe, welche: geschätzt (`GUESSED_BURDEN`), nie weglassen.
- **Versuche** ([ADR 0025](docs/adr/0025-trials.md)): etwas (Lebensmittel, neues Mittel, andere Dosis, Weglassen, Alltag) von einem Tag bis
  zu einem anderen, höchstens einer zur Zeit (409 `trial_overlap`). Die Tage sind abgeleitet (`Trials`), gespeichert wird nur, was anders
  war (`skippedDates`); ein Versuchs-Lebensmittel zählt als gegessen, ohne Mahlzeit und ohne einen Tag erfasst zu machen.
  - Mit einem Mittel steht der Versuch **neben** der Dauermedikation und ändert nie eine Phase: Dosis, Uhrzeiten und Rhythmus stehen in ihm,
    die Einnahmen eines Tages leitet `StandingIntakes` aus Phasen, Versuchen und Notizen ab. Wer Phasen liest, um zu sagen, was genommen
    wird, muss Versuche dazunehmen (Dauermedikation, Beiblatt zum Ausweis, Arztbericht).
  - Er gilt von `Trial.begins` bis `Trial.ends`: Heute begonnen oder beendet heißt **ab jetzt** (`beginsAt`, `endsAt`), sonst zählen ganze
    Tage. Vorbei ist er, wenn `isOver` es sagt, nicht erst, wenn der letzte Tag um ist.
  - Geprüft (`checkDays`, `confirmed`) wird, was dazukommt: beim Start alles, beim Berichtigen neue Tage, eine andere Sache und ein neuer
    Beginn, im Abgleich nichts (`WriteContext.pushed`), sonst käme eine Zeile nicht an. Was aus einer Berichtigung folgt (`corrected`),
    rechnet `EntryService.change(…, follows)` an der Zeile aus, wie sie nach dem Mergen ist. Dabei auch nichts weglassen: `skippedDates`
    behält jeden Tag, und erst beim Lesen zählen nur die des Versuchs. Ohne `TrialInput.start` ist es nur eine Zeile.
  - Was eine Ärztin oder ein Arzt wissen muss, sagt nur `Safety`, für Versuche **und** Austeste. Es zählt, wann etwas war (`Moment`), nicht
    der Beginn der Reaktion: ein Symptom in seinem Augenblick, Grad ≥ 3 solange die Reaktion dauert. Gleicher Name im Katalog = dieselbe Sache.
  - Eine Bestätigung kommt als `safetyConfirmed` und nur, wenn die Person es **jetzt** sagt: Wer etwas anderes speichert, schickt keine mit
    (die alte bleibt). Sie gilt für genau diese Sache und für das, was die Person gesehen hat: Formulare schicken `ChallengeSafetyDto.known`
    als `safetyConfirmedFor` zurück; gibt es inzwischen mehr, kommt 409 `safety_confirmation_required` mit allem in `details`, und sie fragen
    noch einmal (`useConfirmation`: ein Haken gilt nur für die Gründe daneben). Gedeckt ist nie etwas Späteres (`Safety.Confirmation`) und
    nie etwas, das nicht dastand. Nicht an Uhren oder `updatedAt` hängen: Beides hat Lücken gerissen (ADR 0025).
  - Was gegen einen Versuch spricht, müssen Handy und Server beide wissen, sonst fragt eine Seite nicht oder das Falsche. Austeste kommen
    deshalb als Liste zum Handy (`Challenges`, `SyncPageDto.challenges`), nur zum Lesen, und beide rechnen dafür in der Zone des Servers
    (`SyncZone`; auf Reisen hat das Handy eine andere). Hinweise und Fragen am Handy gehen nach beiden Uhren (`Safety.clocks`), sonst fehlt
    einer. Wer in `Safety` etwas dazunimmt, das nicht abgeglichen wird, muss es auch dorthin bringen.
  - Vorausgeplant und davor etwas Schweres mit derselben Sache, das niemand besprochen hat = `held`: zählt nirgends, die Person sagt ihn ab
    oder plant ihn neu. Wer Versuche auswertet oder zeichnet, lässt solche weg. Das wird **gespeichert, nie beim Lesen ausgerechnet**:
    `TrialService.holdBack` folgt jedem Schreiben in eine der Tabellen `HELD_BY` (`EntryService.follow`), bis der erste Tag vorbei ist, und
    **setzt es nur, hebt es nie auf** – Handy und Server wissen nicht dasselbe und überstimmten sich sonst. Es gilt für einen Beginn, nicht
    für die Zeile: Im Abgleich hängt es an Sache und Beginn (kommen die von verschiedenen Seiten, zählt die mit der Sache), die Bestätigung
    an der Sache (`SyncTable.attached`, nie eine Frage). Wer an
    `EntryService` vorbei in diese Tabellen schreibt, ruft es selbst auf (Import, `PhoneSync`); was ein Handy schickt, wird erst beurteilt,
    wenn alles da ist (`EntryService.settle`).
  - Eine Gruppe (gleiche Sache) kann mehrere Zustände haben: `trialId` sagt, um welchen es geht (läuft vor wartet vor geplant vor dem
    neuesten). Auf zwei Geräten gestartet, zählen gemeinsame Tage einmal (`together`).
  - Eingeordnet wird erst, wenn die Tage danach vorbei sind; „wartend“ und „läuft“ gibt es deshalb nie zugleich. Ändert sich der
    Vergleich, muss `TrialEvaluatorTest` halten (≤ 10 % Fehlalarme), und `docs/analysis.md` nennt die neuen Zahlen. Welche Tage zählen,
    sagt `TrialSpan.days(sign)`: Eine Nacht gehört zum Abend davor. Nur mit der Energie verglichen (`signs`) sagt es die Oberfläche.
  - Das Ergebnis sagt „anders als sonst“, nie warum. „Kein klarer Unterschied“ steht nie ohne „heißt noch nicht, dass du es verträgst“.
    Nach einer Reaktion ab Grad 3 oder mit Atemwegen/Kreislauf lädt nichts zum Wiederholen ein.
  - Ein Versuch mit einem Mittel ist keine Therapieumstellung (`TherapyChange.trial`): kein Vorher/Nachher, eine Blockgrenze erst ab 7 Tagen,
    und führt er direkt in eine Änderung oder läuft da noch, sind seine Tage weder „Vorher“ noch „Nachher“ (`leadingTo`).
- **Nur Zeiten vergleichen, in denen etwa gleich viele Tage erfasst sind** (`Stretches`): Fehlende Tage sind die ruhigen, und was in einer
  Zeit ohne sie gegessen wurde, sähe wie ein Auslöser aus (9–23 % Fehlalarme statt 3–6 %). Gilt für jede neue Auswertung, die Tage über
  die Zeit vergleicht; Mittelwerte zweier Zeiträume nur, wenn beide etwa gleich gut gefüllt sind (`BeforeAfter.equallyFilled`).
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
  dem Katalog nur per Knopf und **nie mit Dosis**. Nicht im App-Import, aber in Gesamtexport und Backup. Grenzen
  und erlaubte Werte nur aus `Rules.Profile` (auch die App bearbeitet das Profil).
- **API-Vertrag** ([ADR 0016](docs/adr/0016-mobile-client.md)): DTOs und Endpunkt-Beschreibungen nur in `core`; jede Route
  über `serve(Endpoints.x) { input -> … }` (rohe Ktor-Routen unter `/api` lässt `OpenApiTest` durchfallen). Neue
  Fehlercodes in `ErrorCodes`. Datenbank-Schema und interne Tabellen sind nie Vertrag.
- **Gemeinsamer Kern** ([ADR 0021](docs/adr/0021-standalone-core.md)): Endpunkte, die auch das Handy beantwortet
  (Tagebuch, Tage, Reaktionen, Kataloge, Profil, Vitals, Dauermedikation, Versuche), gehören in `service/Operations`
  – der Server registriert sie von dort, die App ruft sie lokal; das Client-Szenario in den Test-Fixtures muss jeden
  aufrufen. Regeln, die beide brauchen, nur in `core`; `core` bekommt Uhr und Zeitzone übergeben. Nur der Server:
  Konto, Geräte, Live-Ereignisse, Analyse (samt Vorschlägen für die Dauermedikation), Austeste, Labor, Dateien, Stehtest,
  Berichte, Import/Export, Backups.
- **Versionen** ([ADR 0020](docs/adr/0020-api-revisions.md)): `API_VERSION` nur bei Bruch erhöhen, `API_REVISION` bei jeder
  Ergänzung, die ein Client merken kann (mit Zeile im Kommentar). Neue Eingabefelder optional, fehlend = gespeicherten
  Wert behalten; neue Prüfregeln lehnen nichts ab, was vorher galt. Header, Token-Präfix, Ereignisnamen und
  JSON-Einstellungen nur aus `core` (`Protocol`, `McasJson`), nie als eigene Konstanten.
- **Geräte** ([ADR 0017](docs/adr/0017-device-pairing.md)): `devices`/`pairing_codes` wie `users`/`sessions` außerhalb der
  Tabellen-Registry (kein `change_log`, kein CSV); Code 10 min/einmalig, Token bis zum Widerruf, nur SHA-256 gespeichert;
  `Access.SESSION` sperrt Geräte (403 `device_forbidden`; auch Gesamtexport – enthält den Passwort-Hash); nur
  `Bearer mcas_…` ist ein Geräte-Token; Wiederherstellen behält die aktuelle Geräteliste (atomar in `replaceWith`).
- **Writes für Clients** ([ADR 0018](docs/adr/0018-client-writes.md)): Create-Inputs mit optionaler `id`/`createdAt`
  (gleiche ID + gleicher Inhalt = gespeicherte Zeile ohne neue `rev`, sonst `id_conflict`/`deleted`).
  `X-Mcas-Merge: fields` → veraltetes `baseRev` wird gegen `RowStore.snapshotAt` feldweise gemergt (Listen als Menge,
  JSON als Ganzes, `checkMergedRow` für Regeln zwischen Feldern, Konflikte in `X-Mcas-Conflicts`); Tabellen mit
  `prepare`-Hook (Phasen, Austeste) mergen nie; Löschen endgültig. Schreibquelle immer `WriteContext.current.source`
  (`web`, `device:<id>`, auf dem Handy im Standalone-Modus `WriteContext.LOCAL`), nie eine Konstante. Die Web-App sendet keinen Merge-Header und bleibt bei 409 `stale`.
- **Abgleich** ([ADR 0022](docs/adr/0022-sync.md)): Der Server mergt nie, ein Push gilt nur auf der aktuellen `rev`; über
  Widersprüche entscheidet die Person am Handy, nie Uhr oder `updatedAt`. Zeilen reisen mit den Feldern der Eingabe-DTOs
  (`SyncTablesTest`), fehlend = unverändert. Zeilen mit berechneter ID (`SyncTable.sharedId`) können beide Seiten anlegen, ohne
  voneinander zu wissen; Listen darin werden vereint. Neue Tabelle oder neues Feld, das die App zeigt → `SyncTables`
  (Feldgruppe? Verweis?), `SyncContract.allFields` und die verlangte API-Revision der App. Das Handy merkt sich vom Server
  (`sync_rows.base`) nur Felder, die es auch behält: Ein gemerktes ohne Spalte sähe nach dem Update wie geleert aus. Regeln nur ändern, wenn
  `SyncContractTest` mit vielen Verläufen besteht (`SYNC_RUNS=2000`). Auf dem Server kommt eine gelöschte Zeile nur über
  `WriteContext.revive` zurück. `mark` (Epoche + höchste `rev`) erkennt auch von außen zurückgesetzte Dateien. Ein Push schreibt
  oder löscht genau seine Zeilen, nie weitere: Was am Handy mitging, schickt es selbst (sonst verschwindet eine Notiz, die schon
  zur neu angelegten Phase gehört). Abgelehntes versucht `SyncRun` noch einmal, wenn danach etwas anderes durchging.
  Ein Stand, den die Person am Handy ohne Server zurückholt, kennt keinen Server mehr (`PhoneSync.forget`): Sonst machte der nächste
  Abgleich ihn still wieder rückgängig.
- **Live-Ereignisse:** `RowStore.put` → `ChangeRecorder.record` (Server: `ChangeBus`), `Database.write` meldet nach COMMIT; `/api/events` streamt
  `ready`/`change`/`reset`/`ping`, von der Kompression ausgenommen, prüft vor jedem Ereignis Session/Gerät
  (`Caller.stillValid`); die Web-App lädt per `useLiveUpdates` neu und schließt den Stream in versteckten Tabs.
- Nacht-Normalisierung (+24 h) nur für Zeilen mit `origin = import` (Alt-Fehler der App).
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
- `EpisodeSummaryDto.critical` = `Safety.critical` des Clusters der Episode (`Rules.discussWithDoctor`); Clients zeigen
  den Arzt-Hinweis, wenn `critical` oder ihre eigene Rechnung zutrifft (ältere Server senden das Feld nicht).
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
  laufende Fenster ohne Einordnung; Kalibrierung in `TherapyTest` (≤ 10 %). Wortwahl „nach“, nie „durch“. Energie zählt an allen
  Tagen mit Wert, wird aber nur eingeordnet, wenn beide Fenster etwa gleich oft gefüllt sind (`equallyFilled`): Ob sie eingetragen
  wird, kann vom Befinden abhängen, und dann täuscht der Vergleich (ohne die Grenze bis 43 % Fehlalarme).
- Nie den Verträglichkeits-Status automatisch setzen; keine „schützend“-Listen; Grad ≥ 3 / Atemwege / Kreislauf im
  Fenster → „mit Arzt besprechen“ (unabhängig von den gewählten Quellen).

## Konventionen

- **Öffentliches Repo:** niemals echte Gesundheitsdaten, Backups, Exporte, `data/`-Inhalte, Tokens oder Passwörter
  committen. Fixtures, Testdaten und Screenshots nur synthetisch (`fixtures/make_fixture.py`).
- Sprache im Code: Englisch. UI-Texte nur über `web/src/i18n/de.ts` **und** `en.ts` (en ist gegen de typisiert).
- Commits: Englisch, conventional commits (feat/fix/ci/docs/test/chore).
- Kommentare nur für nicht-offensichtliches „Warum“.
- DTO geändert → `UPDATE_TS_TYPES=1 ./gradlew :server:test --tests '*TsTypesTest*'`; DTO oder Endpunkt geändert →
  `UPDATE_OPENAPI=1 ./gradlew :server:test --tests '*OpenApiTest*'` (CI schlägt sonst fehl).
- Verhalten der Client-Endpunkte geändert (gewollt) → `UPDATE_GOLDEN=1 ./gradlew :server:test --tests '*GoldenTest*'
  --tests '*CoreContractTest*'` schreibt beide Golden-Dateien neu (HTTP-Szenario des Servers und das Transkript in
  `core/src/testFixtures/resources/contract/`); den Diff im PR erklären.
- Blockierendes JDBC in Routen immer in `withContext(Dispatchers.IO)`.
- Fehler als `ApiException(status, code)` (Status als Zahl, Helfer `badRequest`/`conflict`/… in `core`); Codes werden im
  Web unter `errors.<code>` übersetzt.

## Arbeiten in der Cloud-Session

- npm braucht: `NO_PROXY=localhost no_proxy=localhost npm --noproxy=localhost install` (globale npmrc nimmt die Registry vom Proxy aus).
- Kein Docker-Daemon → Image-Build/Smoke-Test nur in CI.
- Maven Central antwortet über den Proxy der Cloud-Session oft mit 404/429; Googles Spiegel
  `https://maven-central.storage-download.googleapis.com/maven2/` ist zuverlässig. Das Setup-Skript der Umgebung legt
  dafür `~/.gradle/init.d/maven-central-mirror.init.gradle.kts` an (nur Session, nicht im Repo; Text in der Roadmap,
  Phase 3b). Neue Abhängigkeits-Konfigurationen in `:server:resolveDependencies` aufnehmen, sonst lädt der Docker-Build
  sie bei jeder Quelländerung neu; das Task löst nur externe Module auf (`core` wird aus den Quellen gebaut).
- Für das App-Repo installiert das Setup-Skript das Android-SDK nach `/opt/android-sdk` (Phase 3b).
- E2E lokal: `./gradlew :server:installDist && cd web && npm run build && npx playwright test`
  (Screenshots mit `SCREENSHOT_DIR=<pfad>`).

## Stolpersteine

- Mantine 9: `Grid` nimmt `gap` (nicht `gutter`); `Select` hat die Rolle `combobox`; die Radios von `SegmentedControl`
  sind versteckt – im E2E das Label anklicken. Modale Dialoge erst nach `onExitTransitionEnd` leeren (`useModalItem`).
- TanStack Table bleibt auf v8 (v9 hat eine neue API). Playwright bleibt auf 1.63 (vorinstalliertes Chromium).
- ECharts: `visualMap` braucht `dimension`, wenn die Datenpunkte zusätzliche Spalten tragen; eine y-Achse pro Diagramm. Bänder
  (`markArea`) in Balkendiagrammen beginnen und enden an Achsenstrichen: ohne `axisTick.interval: 0` verschwindet, was zwischen zwei
  Beschriftungen liegt.
- Deutsche Prozentangaben aus `toLocaleString` enthalten ein geschütztes Leerzeichen (`18\u00a0%`).
- i18next: `count` als Platzhalter löst Pluralformen aus (`key_one`/`key_other`) – für reine Zahlen andere Namen nehmen.
- Analyse-Ergebnisse sind gecacht (Schlüssel: Parameter + höchste `rev` + Epoche, 10 min); Tests rufen Engines direkt.
- Kotlin-DTO-Felder mit Default werden im TS-Typ optional (`reasons?: string[]`) – im Web `?? []` nutzen.
- Backtick-Testnamen in Kotlin dürfen kein `:` enthalten (JVM).
- Ein `@Test` mit Ausdruck-Rumpf (`= withServices { … }`) darf keinen Wert liefern – JUnit überspringt ihn sonst; der
  Build bricht dann ab (`junit.platform.discovery.issue.severity.critical=WARNING`). Abhilfe: `(): Unit = …`.
- DTO-Felder aus `core` sind im Server modulfremd: Kotlin castet sie nicht smart (`if (x.value != null) f(x.value)`
  scheitert) – erst in eine lokale `val` holen. `import` ist ein hartes Schlüsselwort (Endpunkt heißt `importFile`).
- `Cursor.getString` liefert `String?` (anders als der Java-Typ in JDBC): für Pflichtspalten `string(i)`, Zahlen mit
  NULL über `longOrNull`/`intOrNull`/`doubleOrNull`. Spalten zählen ab 1. Eine Fremdschlüssel-Verletzung fällt erst
  beim COMMIT auf (`DEFERRABLE`); `SqlDatabase.write` rollt dann zurück.
- animal-sniffer hängt nur `main` an `check`; die Test-Fixtures stehen per `dependsOn` in `core/build.gradle.kts`.
  Seine Deprecation-Warnungen (Gradle 10/11) sind bekannt.
- Regex in `core`: `{` und `}` immer escapen (außer in Quantoren wie `{4}`) – Android kompiliert Muster mit ICU und
  lehnt ein einzelnes `}` ab, die JVM nicht; fiel erst im Emulator-Test der App auf (`AndroidRegexTest` prüft es).
- Server-Sent Events: neue Streams in `Compression` ausnehmen (`excludeContentType`), sonst puffert gzip den Stream.
- `apiTest`-Anfragen mit Geräte-Token brauchen weiter `X-Requested-With: mcas`; der Merge-Header ist `X-Mcas-Merge: fields`.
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
- [x] Phase 3a – Server-Grundlagen für Clients: `core`, OpenAPI, Geräte koppeln, wiederholungsfeste Writes,
  Live-Aktualisierung (#12)
- [x] Phase 3b – App-Gerüst, CI, Design-System im Repo `mcas-app-android` (kaleb233/mcas-app-android#1, Design
  freigegeben)
- [x] Phase 3c – Client-Modus v1: 3c-0 Server-Vorbereitung (#13), 3c-1 Verbinden und Erfassen
  (kaleb233/mcas-app-android#2), 3c-2 Ansehen und Kataloge (kaleb233/mcas-app-android#3)
- [x] Phase 3d – Standalone: 3d-0 Profilregeln in `core` (#15), 3d-1 Profil in der App (kaleb233/mcas-app-android#4),
  3d-2 Kern für Standalone (#16, ADR 0021), 3d-3 Standalone mit Backups (kaleb233/mcas-app-android#5)
- [x] Phase 3e – Abgleich (ADR 0022): 3e-1 Server und `core` (#18), 3e-2 App (kaleb233/mcas-app-android#8), 3e-3
  Standalone-Daten mitnehmen (#23, kaleb233/mcas-app-android#13)
- [x] Phase 3f – Einfacher erfassen (ADR 0023–0025): 3f-1 App: Energie jeden Tag (kaleb233/mcas-app-android#9), 3f-2 Dauermedikation in
  Server und Web (#19), 3f-3 in der App (kaleb233/mcas-app-android#10), 3f-4 „Alles wie immer“ in Server und Web (#21), 3f-5 in der App
  (kaleb233/mcas-app-android#11), 3f-6 Versuche in Server und Web (#22), 3f-7 in der App (kaleb233/mcas-app-android#12)
- [ ] **Phase 3g ff. – weitere Funktionen in der App:** als Nächstes mit dem Nutzer zu planen, Skizze in `docs/roadmap.md`
- [ ] Phase 2c – KI-Auswertung, optional (`docs/ai.md`)
- [ ] Phase 5 – Health Connect, Erinnerungen, multivariate Modelle
