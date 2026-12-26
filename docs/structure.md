# Aufbau im Einzelnen

Was in welcher Datei liegt. Die Kurzfassung steht in `CLAUDE.md`, Datenfluss und Schreibpfad in [architecture.md](architecture.md).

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
│                         FindingsService (was auffällt: Parameter, Cache, DTOs), WriteContext (Quelle, Merge-Modus), Validation, DtoMapping + VitalDtoMapping (Stored → DTO)
└── analysis/             Reactions (Ereignisse → Reaktions-Cluster) + NightNormalization (Alt-Aufwachzeiten +24 h),
                          Safety (was eine Ärztin/ein Arzt wissen muss), RestingVitals (Ruhewerte je Tag/Lage, Hauptlage), StandTestEvaluator (Puls-/Blutdruck-Befund),
                          TrialEvaluator (Versuchstage gegen die Tage davor und danach) mit StudentT; die Auslöser-Analyse (ADR 0026):
                          AnalysisData (Laden je Zeitraum), Stretches (Zeiten mit gleich vielen erfassten Tagen), Blocks,
                          Outcomes/ReactionShifter (Verschiebetest), TriggerAnalysis, DayAnalysis, Stats, Regimens + TherapyChanges
                          (Medikamentenänderungen), Adherence (IntakeRecord: Einträge und geplante Einnahmen, Einnahmetreue, Extra-Dosen)
core/src/main/resources/db/migration/V1__core.sql … V11__trials.sql   (Flyway und Migrations.SCRIPTS)
core/src/testFixtures/    contract/CoreContract (Fälle + Client-Szenario auf Operations), resources/contract/client-scenario.txt,
                          contract/FindingsContract (was in einem erfundenen Tagebuch auffällt), resources/contract/findings.txt,
                          contract/SyncContract (Fälle des Abgleichs), SyncHistories (Zufallsverläufe), SyncWorld (Testwelt)
server/src/main/kotlin/com/mcas/server/
├── Application.kt        Services (Verdrahtung), main(), mcasModule() (Plugins, StatusPages, Routing)
├── config/AppConfig.kt   Umgebungsvariablen (MCAS_*, TZ, PUID/PGID nur im Entrypoint)
├── db/                   Database (SqlDatabase: 1 Writer IMMEDIATE + Reader-Pool, Flyway, meldet Commits), JdbcSql (Sql über
│                         JDBC), ChangeBus (ChangeRecorder → Live-Ereignisse), Ids (Tokens, Hashes; geteilte IDs aus core),
│                         SettingsStore
├── analysis/             AnalysisService (Zusammenhänge, Lebensmittel, Therapie, Übersicht), Correlations + CorrelationStats,
│                         Therapy + BeforeAfter (Vorher/Nachher, auch Energie),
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
