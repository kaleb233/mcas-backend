# Architektur

Überblick, wie der MCAS Tracker Server aufgebaut ist und wie die Teile zusammenspielen. Die Verzeichnisstruktur steht
kompakt in [CLAUDE.md](../CLAUDE.md#struktur), die Gründe hinter den Entscheidungen in den [ADRs](adr/README.md).

## Überblick

```mermaid
flowchart LR
    App["Alte Android-App<br/>(Room-Schema v1)"] -- "Backup .db / CSV-ZIP" --> Import
    Browser["Web-App<br/>React + Mantine"] -- "JSON, Session-Cookie,<br/>X-Requested-With: mcas" --> Api
    Mobile["Neuer mobiler Client<br/>(mcas-app-android)"] -- "JSON, Geräte-Token,<br/>X-Mcas-Merge: fields" --> Api
    Own["Handy mit eigener Datenbank<br/>PhoneSync (core)"] -- "/api/sync/changes, /push" --> Api
    Api -- "Server-Sent Events" --> Browser
    Api -- "Server-Sent Events" --> Mobile
    subgraph Server["Ktor-Server – ein Container"]
        Import["ImportService<br/>3-Wege-Abgleich"] --> Store["RowStore (core)<br/>change_log / rev"]
        Api["REST /api"] --> Ops["Operations (core)<br/>Einträge · Tage · Profil"]
        Api --> Sync["SyncService (core)<br/>Abgleich"]
        Sync --> Ops
        Ops --> Store
        Ops --> Read["DayService (core)<br/>Lese-Sichten"]
        Ops --> Findings["FindingsService (core)<br/>Auslöser · Tage"]
        Api --> Analysis["AnalysisService<br/>Therapie · Zusammenhänge · Übersicht"]
        Analysis --> Findings
        Api --> Report["ReportService<br/>Arztbericht"]
        Report --> Findings
        Report --> Db
        Store --> Db[("SQLite<br/>/data/mcas.db")]
        Read --> Db
        Analysis --> Db
        Findings --> Db
        Api --> FileStore["FileStore + Thumbnails<br/>content-adressiert"]
        FileStore --> Blobs[("/data/files<br/>/data/cache")]
        Backup["BackupService<br/>VACUUM INTO"] --> Files[("/data/backups")]
    end
```

Ein Prozess, eine SQLite-Datei plus Dateiablage, ein Volume. Die Web-App wird vom selben Server ausgeliefert; es gibt keine externen
Anfragen zur Laufzeit.

## Module

| Modul | Inhalt |
|---|---|
| `core/` | geteilt mit dem mobilen Client ([ADR 0016](adr/0016-mobile-client.md), [ADR 0021](adr/0021-standalone-core.md)): API-DTOs (`com.mcas.core.api`), Endpunkt-Beschreibungen (`Endpoints`, `Endpoint<I, O>`), Fehlercodes (`ErrorCodes`, `ApiException`), Protokoll-Regeln (`Protocol`: Header, Token-Präfix, Ereignisnamen, Tagesprotokoll-Felder; `McasJson`; `API_VERSION`/`API_REVISION`, [ADR 0020](adr/0020-api-revisions.md)), erlaubte Werte und Grenzen (`Rules`, mit `discussWithDoctor`), Kopplungs-Link (`PairingLink`), Nacht-Regel (`NightTime`), IDs (`Ids`: UUIDv5 für Tagesprotokolle, Seeds, Profil), Seed-Katalog, 3-Wege-Merge (`merge/ThreeWayMerge`). Dazu die Logik, die Server und Handy teilen: SQL-Schnittstelle und Speicher (`store/`: `Sql`, `SqlDatabase`, Tabellen-Registry, `Values`, `RowStore`, `Seeds`, `Migrations` mit den SQL-Migrationen), Dienste (`service/`: `EntryService`, `DayService`, `ProfileService`, `VitalService`, `ScheduleService`, `EveningService`, `TrialService`, `FindingsService`, `Validation`, `DtoMapping`, `WriteContext`, Endpunkt-Verzeichnis `Operations`), die Reaktions-Logik (`analysis/`: `Reactions` mit Nacht-Normalisierung, `RestingVitals`, `StandTestEvaluator`, `TrialEvaluator`, `Safety`), die Auslöser-Analyse ([ADR 0026](adr/0026-analysis-in-core.md)) und beide Hälften des Abgleichs (`sync/`, [ADR 0022](adr/0022-sync.md)). Reines Kotlin/JVM, nur kotlinx.serialization; die CI prüft gegen die Java-APIs von Android 10 (animal-sniffer). Test-Fixtures: der Vertrag jeder SQL-Umsetzung (`contract/CoreContract`) und der des Abgleichs (`contract/SyncContract`) |
| `server/` | Ktor-Server: Dienste, Datenbank, Analyse, Routen, Auslieferung der Web-App |
| `web/` | React-Web-App |

Der Vertrag zwischen Server und Clients ist die REST-API: Der Server registriert jede Route aus ihrer
Endpunkt-Beschreibung (`web/Serve.kt`, `serve(endpoint) { input -> … }`), der mobile Client baut seine Aufrufe aus
denselben Beschreibungen, und `typegen/OpenApiGenerator` erzeugt daraus das OpenAPI-Dokument
(`/api/openapi.json`, `docs/openapi.json`). Die TypeScript-Typen der Web-App kommen wie bisher aus den DTOs.

Was das Handy im Standalone-Modus selbst beantwortet ([ADR 0021](adr/0021-standalone-core.md)) – Einträge, Kataloge,
Tage, Reaktionen, Zeitleiste, Vitals-Einträge, Profil, Verlauf, Dauermedikation, Abendantwort, übliche Mahlzeiten, Versuche und
Auslöser –, ordnet
`Operations` in `core` den Dienst-Funktionen zu, samt Standard-Zeiträumen und Parameter-Prüfung. Der Server registriert für jeden
dieser Endpunkte eine Route (`web/Routes.kt`), das Handy ruft `Operations.handle` direkt auf. Die Dienste sehen die
Datenbank nur über `Sql`/`SqlDatabase`: auf dem Server JDBC (`db/Jdbc.kt`, `Database`), auf dem Handy das gebündelte
SQLite. Uhr und Zeitzone werden übergeben; nichts in `core` liest die Systemuhr.

## Server

`server/src/main/kotlin/com/mcas/server/`

| Paket | Aufgabe |
|---|---|
| `Application.kt` | `Services` verdrahtet alle Dienste; `mcasModule()` installiert Plugins, Fehlerbehandlung und Routen |
| `config/` | Umgebungsvariablen (`MCAS_*`, `TZ`); `PUID`/`PGID` wertet nur das Entrypoint-Skript aus |
| `db/` | Datenbankzugriff (`Database` als `SqlDatabase` über JDBC, `JdbcSql`), `ChangeBus` (Live-Ereignisse), Einstellungen; Tabellen-Registry, Schreibpfad und Seeds kommen aus `core` |
| `importexport/` | Import von App-Backup und CSV-ZIP, Export im App-Format und als Gesamtexport |
| `api/` | Dienste nur des Servers: Vorschläge für die Dauermedikation (`ScheduleSuggestions`), Austeste (`ChallengeService`), Labor (`LabService`), Dateien (`AttachmentService`), Stehtest (`StandTestService`), Arztbericht (`ReportService`); Einträge, Tage, Vitals, Profil und Therapiephasen kommen aus `core` |
| `analysis/` | nur, was das Web allein zeigt: Vorher/Nachher, Austest-Auswertung, Zusammenhänge, Übersicht; Labor-Einheiten und Tryptase-Regel (Auslöser und Tage, Reaktionen, Ruhewerte, Stehtest-Auswertung und Sicherheitsprüfung liegen in `core`, [ADR 0026](adr/0026-analysis-in-core.md)) |
| `files/` | content-adressierte Dateiablage, Typ-Erkennung am Inhalt, EXIF, Vorschaubilder |
| `auth/` | Setup, Login, Sessions, Rate-Limit; gekoppelte Geräte (`DeviceService`, `PairingQr`) |
| `backup/` | Backups, Aufbewahrung, Wiederherstellung, nächtlicher Zeitplan |
| `web/` | Sicherheits-Header, CSRF, `authenticated {}`-Routen (Session oder Geräte-Token), `serve(endpoint)` (auch für jeden Endpunkt aus `Operations`), Live-Ereignisse, Auslieferung der SPA |
| `typegen/` | erzeugt `web/src/api/types.gen.ts` und `docs/openapi.json` |

### Datenhaltung

- **`Database`:** genau eine Schreibverbindung (Transaktionen mit `BEGIN IMMEDIATE`, also kein `SQLITE_BUSY` bei
  Lesen-dann-Schreiben) und ein Lese-Pool mit vier `query_only`-Verbindungen. Ein Read/Write-Gate erlaubt der
  Wiederherstellung, die Datei auszutauschen, während keine Anweisung läuft. Blockierendes JDBC läuft in Routen immer
  in `withContext(Dispatchers.IO)`.
- **Migrationen:** SQL-Dateien in `core` (`core/src/main/resources/db/migration/`: `V1__core.sql` bis
  `V10__evening.sql`). Der Server wendet sie mit Flyway an (aus dem `core.jar`, Prüfsummen unverändert), WAL und
  Fremdschlüssel an. Das Handy nutzt `core`s `Migrations` mit derselben Skriptliste: Stand in `PRAGMA user_version`,
  Kennung `PRAGMA application_id` „MCAS“, Fremdschlüssel je Skript aus und vor dessen Commit geprüft. Ein Test belegt,
  dass beide dasselbe Schema bauen. Neue Migrationen nur als SQL ([ADR 0021](adr/0021-standalone-core.md)).
- **Tabellen-Registry** (`store/Tables.kt` in `core`): Spalten, Typen (`JSON_LIST` = Menge von IDs, `JSON` = geordnetes Dokument
  wie die Austest-Stufen, als ein Feld verglichen), Nullbarkeit, Fremdschlüssel und für App-Tabellen der CSV-Header. `Tables.app` = Tabellen aus der App (Import, App-CSV-Export), `Tables.all` = alle (in
  Fremdschlüssel-Reihenfolge).
- **Schreibpfad:** `RowStore.put` innerhalb `db.write { }` schreibt die Zeile und einen `change_log`-Eintrag mit dem
  kompletten Stand; der AUTOINCREMENT-Schlüssel des `change_log` ist die neue `rev`. Löschen ist immer ein Tombstone
  (`RowStore.tombstone`). Siehe [ADR 0004](adr/0004-tombstones-changelog-baserev.md). Quelle jedes Writes ist `web`,
  `device:<id>`, `import` oder `seed` (`change_log.source`, `updatedBy`, `origin`); auf dem Handy `local`.
- **Konflikte im Web:** PUT/DELETE senden `baseRev`; weicht die gespeicherte `rev` ab, antwortet der Server mit 409
  `stale` und die Web-App lädt neu.
- **Writes für Clients** ([ADR 0018](adr/0018-client-writes.md)): Die Route setzt je Anfrage einen `WriteContext`
  (Quelle, Merge-Modus, Zeitpunkt der Änderung), den die Dienste lesen.
  - Create-Eingaben mit `id`: gleiche ID und gleicher Inhalt → die gespeicherte Zeile, keine neue `rev`; sonst 409
    `id_conflict` bzw. `deleted`. `createdAt` aus dem Client, höchstens 5 Minuten vor der Serveruhr.
  - Mit `X-Mcas-Merge: fields` wird ein veraltetes `baseRev` gegen `RowStore.snapshotAt` (den `change_log`-Stand
    dieser `rev`) feldweise gemergt (`EntryService.update`): ID-Listen als Menge, Regeln zwischen Feldern geprüft,
    beidseitig geänderte Felder in `X-Mcas-Conflicts`. Tabellen mit `prepare`-Hook (Phasen, Austeste) mergen nie.
  - Unveränderte Writes schreiben im Merge-Modus nichts; Löschen ist endgültig (`EntryService.startDelete`).
- **Live-Ereignisse:** `RowStore.put` meldet jede geschriebene Zeile an seinen `ChangeRecorder` (auf dem Server der `ChangeBus`), `Database.write` gibt sie erst
  nach dem Commit frei (Rollback verwirft sie). `GET /api/events` (`web/LiveEvents.kt`) streamt `ready`, `change`
  (300 ms gebündelt), `reset` (nach Wiederherstellen) und `ping`; der Stream ist von der Kompression ausgenommen und
  prüft vor jedem Ereignis, ob Session bzw. Gerät noch gelten (`Caller.stillValid`, verlängert die Session nicht).
- **Seeds** (`store/Seeds.kt` in `core`): Symptom- und Labortest-Katalog mit festen UUIDv5-IDs, beim Start und nach jedem
  Wiederherstellen nur eingefügt, wenn die ID fehlt.
- **Löschen durch den Nutzer** (`EntryService.delete`): optionale Verweise lebender Zeilen auf die gelöschte Zeile
  werden auf `null` gesetzt (Symptome, Laborwerte und Dateien einer Reaktion, Dateien eines Austests, Laborwerte eines
  Befunds); Kataloge sind nur löschbar, solange sie unbenutzt sind – ein Verdacht in einer Reaktion zählt als
  Verwendung. Der Import tombstonet ohne dieses Lösen.

### Abgleich mit dem Handy

Für Handys mit eigener Datenbank; Regeln und Gründe in [ADR 0022](adr/0022-sync.md). Beide Hälften liegen in
`core/sync`, der Server steuert nur Routen, Backup und Geräteliste bei.

| Teil | Aufgabe |
|---|---|
| `SyncTables` | die abgeglichenen Tabellen mit ihren Feldern (Namen der API), zusammengehörigen Feldgruppen, Feldern, die an anderen hängen (`Attached`), Verweisen und dem, was zwei Katalog-Einträge zum selben macht |
| `SyncService` (Server) | `changes`: Zeilen ab einer `rev` samt den Zeilen, auf die sie verweisen; `push`: jede Änderung einzeln über `Operations`, nur auf der aktuellen `rev`; `mark` kennzeichnet den Datenstand |
| `PhoneSync` (Handy) | übernehmen, zusammenführen (`GroupMerge`), Fragen (`SyncIssue`, `SyncAnswer`), senden, Neuanfang nach einer Wiederherstellung; `run` setzt daraus einen Durchgang zusammen |
| `PhoneRepair` | gleiche Namen und Verweise auf Gelöschtes, sobald alles geladen ist |
| `SyncMemory`, `PhoneRows` | die Notizen des Handys (`sync_rows`, `sync_issues`, `sync_state`) und seine Zeilen |
| `Clash` (`WriteContext`) | Änderungen aus einem Formular, das offen war, als etwas vom Server kam |

- Ein Durchgang: Seiten holen, bis nichts mehr kommt → Änderungen senden → wieder holen, bis nichts mehr wartet. Jeder
  Schritt ist auf dem Handy eine Transaktion; bricht die Verbindung ab, macht der nächste Durchgang weiter.
- Jeder Push läuft als `device:<id>` durch dieselben Prüfregeln wie ein einzelner Aufruf und löst dieselben
  Live-Ereignisse aus. `Database.steady` hält den Datenstand fest: Während ein Push läuft, wird kein Backup eingespielt.
- Vor dem ersten Push eines Geräts entsteht das Backup `pre-sync` (`devices.firstPushAt`); nach jedem vollständigen
  Laden merkt sich der Server `devices.lastSyncAt`.
- `store/References` zählt an einer Stelle, wodurch ein Katalog-Eintrag benutzt wird – für `in_use` beim Löschen und für
  Einträge, die beim Import oder Abgleich archiviert zurückkommen.

### Import und Export

- `ImportSources` liest eine App-`.db` (read-only, Schema geprüft) oder ein CSV-ZIP v1 (`metadata.json` Version 1).
- `ImportService` gleicht über `merge/ThreeWayMerge` gegen `import_base` ab; Modi Abgleich, Ersetzen und „Nur ergänzen“.
  Vor jedem Import entsteht ein Backup; der Bericht zählt neu, geändert, gelöscht und Konflikte je Tabelle.
- `ExportService`: CSV-ZIP im App-Format (nur `Tables.app`) und Gesamtexport (Datenbank-Kopie, CSV aller Tabellen und
  die Dateien lebender Anhänge unter `files/<aa>/<sha256>`, direkt gestreamt; fehlende Dateien stehen in
  `metadata.json`).

### Lese-Sichten

`service/DayService` (in `core`):

| Sicht | Inhalt |
|---|---|
| `detail(date)` | alle Einträge eines Tages, auch Laborwerte und Dateien |
| `summaries(from, to)` | eine Zeile pro Tag mit Daten (Kalender, Tabelle, Trends): Trinkmenge Tag/Nacht, Mahlzeiten, Medikamente, Tags, Symptomlast, Reaktionen, höchster Grad |
| `episodes(from, to)` | Reaktionen mit zugehörigen Symptomen und Medikamenten; `critical` = Arzt-Hinweis des Reaktions-Clusters (`Safety.critical`) |
| `timeline(fromTs, toTs)` | alle Ereignisse eines Zeitfensters (max. 15 Tage), z. B. für die Vorgeschichte einer Reaktion; korrigiert Aufwachzeiten mit dem alten Datumsfehler |

`reactionInputs()` ist die gemeinsame Quelle der Reaktions-Ereignisse für Tagesübersicht und Analyse.

### Abendantwort und übliche Mahlzeiten

Regeln und Gründe in [ADR 0024](adr/0024-evening-answer-usual-meals.md).

| Teil | Aufgabe |
|---|---|
| `daily_logs.thirst`, `.nightRating`, `.complaints` | wie der Tag gegen die üblichen war: −1 weniger/besser, 0 wie immer, 1 mehr/schlechter, NULL nicht beantwortet |
| `store/Tables.usualMeals` | übliche Mahlzeit: Name, Uhrzeit, Lebensmittel, Größe, Zubereitung; nichts verweist auf sie |
| `service/UsualMeals` (in `core`) | welche davon an einem Tag schon im Tagebuch stehen: der daraus gemachte Eintrag (`Ids.usualMealEntryId`) oder eine andere Mahlzeit um diese Zeit – reine Zuordnung |
| `service/EveningService` (in `core`) | speichert die Antwort und trägt die genannten Mahlzeiten ein, alles oder nichts; einzelne Mahlzeiten; Verwaltung der üblichen |
| `analysis/AnalysisData` (in `core`, `EveningObs`) | welche Tage dadurch beobachtet und welche schlecht sind, bei welchen die Symptomlast geschätzt ist |
| `analysis/Stretches` (in `core`) | Abschnitte, in denen etwa gleich viele Tage beobachtet sind; nur Tage aus solchen Abschnitten werden verglichen |

### Versuche

Regeln und Gründe in [ADR 0025](adr/0025-trials.md), der Vergleich in [analysis.md](analysis.md#versuche-anders-als-sonst).

| Teil | Aufgabe |
|---|---|
| `store/Tables.trials` | was (Lebensmittel, Medikament mit Dosis, Uhrzeiten und Rhythmus, oder ein Name), von wann bis wann, Menge und Uhrzeit, der Augenblick, in dem er heute begann oder endete, ausgelassene Tage, Urteil, Bestätigung und was sie deckt, und ob er nach etwas Schwerem nicht begonnen hat (`held`) |
| `service/Trials` (in `core`) | die Tage eines Versuchs, abgeleitet und nie gespeichert: der wievielte, gemacht oder nicht, und was dabei als gegessen gilt |
| `service/Challenges` (in `core`) | Austeste, soweit andere davon wissen müssen (Lebensmittel, Tage, Stufen, Ergebnis): aus der Tabelle des Servers, am Handy aus der letzten Antwort des Abgleichs |
| `analysis/Safety` (in `core`) | was damit an schweren Reaktionen und Beschwerden an Atemwegen oder Kreislauf bekannt ist, für Versuche und Austeste gleich; ob das gegen einen geplanten Versuch spricht. Liest die Reaktionen einmal je Transaktion |
| `service/StandingIntakes` (in `core`) | die Einnahmen eines Tages aus Phasen, Versuchen und Notizen: Ein Versuch steht neben dem Plan und ändert ihn nie |
| `service/TrialService` (in `core`) | starten, berichtigen, beenden, Tag auslassen, urteilen, übernehmen, löschen; prüft jeden Tag, der dazukommt; hält nach jedem Eintrag, der dafür zählt, zurück, was nach etwas Schwerem nicht von selbst beginnen darf (`holdBack`, über `EntryService.follow` in derselben Transaktion; im Abgleich, sobald alles da ist: auf dem Server nach allen Änderungen eines Handys, am Handy nach der letzten Seite und nach jeder Antwort); liest Gruppen (gleiche Sache) mit Ergebnis und Sicherheit |
| `analysis/TrialEvaluator` (in `core`) | vergleicht die Tage mit denen davor und danach – reine Funktion über den Kalender der Person |

### Dauermedikation und Austeste

| Teil | Aufgabe |
|---|---|
| `store/Tables.medicationSchedules` | Phase eines Medikaments: Start, Ende (offen), Dosis, Einnahmen pro Tag, Anlaufzeit; Uhrzeiten, Rhythmus und ab bzw. bis wann es ohne Eintrag zählt |
| `store/Tables.intakeExceptions` | eine geplante Einnahme, die anders war: ausgelassen oder andere Dosis (feste ID aus Medikament, Tag, Uhrzeit) |
| `store/Tables.foodChallenges` | Austest: Lebensmittel, Start, Status, Beobachtungszeit, Stufen (`JSON`), Urteil, Sicherheitsbestätigung |
| `service/SchedulePlan` (in `core`) | was Aus- und Einschalten, eine andere Dosis und überlappende Phasen aus den Phasen eines Medikaments machen – reine Funktionen |
| `service/StandingIntakes` (in `core`) | die geplanten Einnahmen aus Phasen, Versuchen und Notizen, nie gespeichert ([ADR 0023](adr/0023-standing-medication.md)); in Tag, Zeitleiste und Auswertung |
| `service/ScheduleService` (in `core`) | Phasen ohne Überlappung je Medikament, Änderungen als Ganzes (`stop`, `resume`, `change`), Notizen zu Einnahmen |
| `api/ScheduleSuggestions` | Vorschläge aus früheren Einnahmen mit den üblichen Uhrzeiten (`analysis/Regimens` in `core`) |
| `api/ChallengeService` | CRUD (ein aktiver Austest, frische Sicherheitsbestätigung zum Starten, Mahlzeit-Links geprüft), Auswertung, Vorabprüfung, Status übernehmen, Übersichtskarte |
| `analysis/TherapyChanges` (in `core`) | gemeinsame Quelle der Medikamentenänderungen (Phasen, sonst geschätzte Regime) für Blöcke, Vorher/Nachher und Austest-Prüfungen |
| `analysis/Adherence` (in `core`) | was genommen wurde (`IntakeRecord`: Einträge und geplante Einnahmen), Einnahmetreue, Extra-Dosen |
| `analysis/Therapy`, `BeforeAfter` | Vorher/Nachher je Änderung mit Reaktionen, Symptomlast und Energie – Entscheidungsregel als reine Funktion über Tages-Arrays |
| `analysis/ChallengeEvaluator`, `Safety` (in `core`) | Exposition, Fenster, Vorschlag, Zufallsrate, Störfaktoren, Vorbedingungen je Stufe; „nur nach ärztlicher Rücksprache“ ohne Permutations-Engine |

Alle drei Tabellen sind keine der alten App (kein `appCsvHeader`): Import und App-Export fassen sie nie an, Gesamtexport und
Backups enthalten sie. Ein auf dem Handy gelöschtes Lebensmittel bzw. Medikament, das ein Austest bzw. eine Phase noch
nutzt, kommt beim Import archiviert zurück; solange es genutzt wird, ist es nicht löschbar.

### Labor und Dateien

Begründungen in [ADR 0013](adr/0013-labs-files.md), Rechenregeln in [analysis.md](analysis.md#labor-einheiten-und-tryptase-regel).

| Teil | Aufgabe |
|---|---|
| `store/Tables.labTests`, `labResults` | Katalog (Seeds, Art, Material, Vorbelegung der Einheit) und Werte wie im Befund: Zahl mit Vergleichszeichen oder Text, Einheit, Referenz, Kontext Basis/akut/Routine, Reaktion, Befund-Datei |
| `store/Tables.attachments` | Foto oder Dokument: Art, mime, Größe, SHA-256, Dateiname, Titel, Dokumenttyp, Tag und Uhrzeit, Reaktion, Austest |
| `api/LabService` | CRUD, ganzer Befund in einer Transaktion (`/batch`), Bericht |
| `analysis/LabUnits`, `LabReport` | Einheiten-Arten mit exakten Zehnerpotenz-Faktoren; Reihen je Test, Referenz-Markierung, Tryptase-Regel |
| `api/AttachmentService` | Upload, Metadaten, Löschen, Ausliefern, Statistik und Aufräumen |
| `files/FileStore` | `/data/files/<aa>/<sha256>`, Staging in `/data/files/.incoming`, Pfade nur aus geprüften Hashes |
| `files/FileTypes`, `Exif` | Erkennung am Inhalt (JPEG, PNG, WebP, HEIC/HEIF, PDF); JPEG-Kopf: Größe, progressiv, Drehung, Aufnahmezeit |
| `files/Thumbnails` | 400-px-JPEG mit ImageIO in `/data/cache/thumbs`, abgesichert gegen Speicherspitzen und Absturzschleifen |

- **Upload** (`POST /api/attachments?fileName&date&timestamp&episodeId&challengeId`, Datei als Body): Kontext prüfen,
  in die Staging-Ablage streamen und dabei hashen (Limit `MCAS_MAX_FILE_MB`), Typ erkennen, in **einem** `db.write`
  die Zeile einfügen und die Datei atomar ablegen (gleicher Inhalt: vorhandene Datei bleibt). Datum und Uhrzeit kommen
  aus der EXIF-Aufnahmezeit, sonst aus dem Kontext.
- **Löschen:** Tombstone und Lösen der Laborwerte committen, danach in einem zweiten `db.write` prüfen, ob noch ein
  lebender Anhang denselben Hash nutzt, und sonst Datei und Vorschau löschen.
- **Ausliefern** (`/content`, `/thumbnail`): `LocalPathContent` mit dem gespeicherten Typ, ETag = Hash,
  `private, no-cache`, `Cross-Origin-Resource-Policy: same-origin`, `Content-Disposition` mit ASCII-`filename` und
  bei Bedarf UTF-8-`filename*`. Die CSP setzt `SecurityHeaders` erst beim Senden; die Route übersteuert sie per
  Call-Attribut (PDF: keine, Bilder und Downloads: `sandbox`).
- **Statistik und Aufräumen** (`/api/files/stats`, `/api/files/cleanup`): vergleicht die Ablage mit lebenden Anhängen
  und den Anhängen aller aufbewahrten Backups (read-only gelesen).
- Laborwerte und Dateien sind server-eigen (kein `appCsvHeader`) und keine Eingabe der Analyse.

### Vitals und Stehtest

Begründungen in [ADR 0014](adr/0014-vitals-stand-test.md), Rechenregeln in
[analysis.md](analysis.md#vitals-ruhewerte-und-stehtest).

| Teil | Aufgabe |
|---|---|
| `store/Tables.vitalEntries` | eine Messung: Datum, Zeit, Lage, Puls, Blutdruck (nur als Paar), SpO2, Notiz |
| `store/Tables.standTests` | Protokoll, Modus, Status mit Abbruchminute und Grund, Messwerte als JSON-Dokument (`readings`), Notiz |
| `service/VitalService` (`core`) | CRUD (Eintragsart `vital`), `/api/vitals/report` (Messungen, „während Reaktion“, Ruhewerte je Tag und Lage, Hauptlage) |
| `api/StandTestService` | CRUD mit Prüfung des Dokuments, Liste mit Kurzergebnis, `/{id}/evaluation` mit Rahmenbedingungen aus dem Tagebuch, `/precheck` |
| `analysis/RestingVitals` (`core`) | Median je Tag und Lage ohne Messungen während Reaktionen, Hauptlage; genutzt von `DayService` und `AnalysisData` |
| `analysis/StandTestEvaluator` (`core`) | Basis, Puls- und Blutdruck-Befund, Gesamtergebnis, Hinweise, Gründe für „mit Ärztin/Arzt besprechen“ |
| `analysis/Reactions.windows` (`core`) | Reaktionsfenster (Episode bis Ende, Ereignis plus Dauer) für Labor-Basis, Ruhewerte und Rahmenbedingungen |

- Der geführte Test läuft ganz im Browser (Uhr aus `Date.now()`, Ton per Web Audio, Wake Lock, Entwurf in
  `localStorage`); der Server bekommt das fertige Dokument und wertet es bei jedem Lesen aus.
- Tagesdetail (`DayDetailDto`) enthält Messungen und Stehtests mit Kurzergebnis, die Tagesübersicht
  (`DaySummaryDto.vitals`) die Ruhewerte je Lage, die Vorgeschichte einer Reaktion (`TimelineDto`) die Messungen.
- Beide Tabellen sind server-eigen (kein `appCsvHeader`). Stehtest-Beschwerden sind keine Symptom-Einträge und damit
  nie Reaktionen.

### Profil, Arztbericht und Notfallausweis

Begründungen in [ADR 0015](adr/0015-doctor-report-emergency-card.md).

| Teil | Aufgabe |
|---|---|
| `store/Tables.profile` | genau eine Zeile mit fester ID (`UUIDv5(Seeds.NAMESPACE, "profile:singleton")`): Person, Diagnosen, Unverträglichkeiten, Notfallmedikation, Kontakte, Ärztinnen/Ärzte (JSON-Dokumente), Notfallplan mit „von“ und „Stand“, Narkose-Hinweise, Notizen |
| `service/ProfileService` (`core`) | `GET /api/profile` (ohne Zeile ein leeres Profil mit `rev = 0`), `PUT /api/profile` als Upsert mit `baseRev` – eigener Schreibweg wie `patchDailyLog`, weil `create()` zufällige IDs vergibt |
| `api/ReportService` | `GET /api/reports/doctor?from&to` → `DoctorReportDto`; liest, schreibt nie. Nutzt `AnalysisData`, `Reactions.cluster`, `Safety.critical`, `Adherence`, `RestingVitals`, `LabService`, `StandTestEvaluator` und die Auslöser-Analyse des Standard-Zeitraums |

- Dienste mit eigenem Lesezugriff (Profil, Auslöser-Analyse, Labor, Stehtests, Fotos) laufen vor dem gemeinsamen
  `db.read`, alles Übrige in einer Lesetransaktion.
- `GET /api/attachments` filtert zusätzlich nach `from`, `to` und `kind` (Foto-Auswahl des Berichts).
- `profile` ist server-eigen (kein `appCsvHeader`): in Gesamtexport und Backup, nicht im App-Import, nicht in der
  Cache-Version der Analyse.
- **Druckseiten** (`/print/report`, `/print/card`) sind Routen außerhalb von `AppLayout` mit eigener Anmelde-Prüfung
  (`PrintLayout`). Der Bericht liest den Druckauftrag aus `localStorage` (`mcas.report.job`, beim Abmelden gelöscht),
  der Ausweis das gespeicherte Profil. Druck-CSS in `styles.css` (`.mcas-paper` für den Bericht, `.mcas-ec-*` für den
  Ausweis), `@page` je Seite in einem eigenen `<style>`; `data-ready` erst nach `document.fonts.ready` und
  `img.decode()`. Das Wochen-Diagramm rendert als SVG (`EChart` mit `renderer="svg"`, `light`, fester Breite).

### Analyse

Die Methodik steht in [analysis.md](analysis.md). Der Ablauf:

1. `FindingsService.params()` (`core`) löst den Zeitraum auf: bis zum letzten Tag mit Daten, höchstens zwei Jahre zurück;
   `days` zählt vom Ende zurück, nie vor den ersten Tag mit Daten.
2. `AnalysisData.load()` (`core`) lädt den Zeitraum in den Speicher: Mahlzeiten mit Lebensmitteln, Tags, Medikamente,
   Tagesprotokolle, Trinkmengen, Nächte, Reaktions-Ereignisse, beobachtete Tage, Symptomlast und die Ruhewerte der
   Hauptlage (nur für die Zusammenhänge).
3. Engines rechnen darauf. `TriggerEngine` und `DayEngine` liegen in `core`, laufen auch am Handy und rechnen, wenn die Datenbank wieder frei ist:
   - `TriggerEngine` mit `Blocks` (Grenzen aus `TherapyChanges`), `Outcomes` und `ReactionShifter`
   - `DayEngine`
   - `Correlations`
   - `TherapyEngine` (Vorher/Nachher) und `ChallengeEvaluator` (eigener, kurzer Zeitraum um den Austest), beide beim Lesen
4. Ergebnisse werden je Parameter zwischengespeichert, solange der Datenstand derselbe ist. Ihn sagt die neueste Änderung im
   `change_log` mit ihrer Uhrzeit, ohne Austest-, Labor-, Datei- und Stehtest-Einträge – Einzelmessungen zählen nur
   für die Zusammenhänge mit (`version(withVitals = true)`); die Einträge gelten 10 Minuten, weil Fenster mit der Zeit
   vollständig werden. Für Austest-Prüfungen gibt es mit `watchList()` einen billigen Einzel-Durchlauf ohne
   Verschiebetest, damit die Austest-Seite nie auf den Permutationsbericht wartet.
5. Endpunkte:
   - `/api/analysis/triggers` und `/triggers/{key}`
   - `/days`, `/correlations`, `/foods`, `/medications` (Therapiephasen)
   - `/api/overview` (mit aktivem Austest)
   - `/api/challenges` (CRUD), `/{id}/evaluation`, `/precheck`, `/{id}/apply-verdict`
   - `/api/medication-schedules` (CRUD), `/{id}/change`, `/suggestions`
   - `/api/lab-tests`, `/api/lab-results` (CRUD, `/batch`), `/api/labs/report`
   - `/api/attachments` (Upload, PUT, DELETE, `/{id}/content`, `/{id}/thumbnail`), `/api/files/stats`, `/cleanup`
   - `/api/vitals` (CRUD), `/api/vitals/report`, `/api/stand-tests` (CRUD), `/{id}/evaluation`, `/precheck`
   - `/api/profile` (GET, PUT), `/api/reports/doctor`
   - Geräte und Live-Ereignisse: `/api/devices/pairing`, `/pair`, `/api/devices`, `/me`, `/api/events`;
     vollständig in `docs/openapi.json`

### Authentifizierung und Sicherheit

- **Konto:** `POST /api/setup` funktioniert nur, solange kein Konto existiert. Passwörter werden mit Argon2id gehasht
  (password4j).
- **Session-Cookie** `mcas_session`: HttpOnly, SameSite=Strict, optional Secure. Alle `/api`-Routen außer Info,
  OpenAPI, Setup, Login, Logout und Koppeln verlangen eine Session oder einen Geräte-Token.
- **Geräte** ([ADR 0017](adr/0017-device-pairing.md)): `POST /api/devices/pairing` (Session) erzeugt einen Einmal-Code
  (10 Minuten, einmalig) samt QR-Matrix (`io.nayuki:qrcodegen`); `POST /api/devices/pair` tauscht ihn gegen einen
  Token, der als `Authorization: Bearer mcas_…` gilt, bis das Gerät getrennt wird. Code und Token liegen nur als
  SHA-256 in `pairing_codes` bzw. `devices`. Nur `Bearer mcas_…` gilt als Geräte-Token, andere Bearer-Header (vom
  Reverse Proxy) fallen auf das Cookie zurück. Endpunkte mit `Access.SESSION` (Import, Backups, Gesamtexport, Passwort,
  Geräteverwaltung, Dateien aufräumen) antworten Geräten mit 403 `device_forbidden`. Ein Wiederherstellen übernimmt die
  aktuelle Geräteliste (`BackupService.preserve`) – innerhalb der Schreibsperre von `Database.replaceWith`.
- **CSRF:** Schreibende Aufrufe müssen den Header `X-Requested-With: mcas` tragen – auch mit Geräte-Token.
- **Login-Rate-Limit:** höchstens 10 Fehlversuche je Client in 15 Minuten; falsche Kopplungscodes zählen genauso.
- **Sicherheits-Header:** Content-Security-Policy (je Antwort übersteuerbar, siehe Dateien), `X-Frame-Options: DENY`,
  `Referrer-Policy: no-referrer`, `X-Content-Type-Options: nosniff`.
- **Uploads:** nur Bilder und PDFs, erkannt am Inhalt; SVG, HTML, XML und Text werden abgelehnt.
- **Fehler** sind `ApiException(status, code)`; die Web-App übersetzt `code` unter `errors.<code>`.

### Backups

- `BackupScheduler`: nächtlich zur Uhrzeit `MCAS_BACKUP_TIME` (Standard 03:30).
- `BackupService`: `VACUUM INTO` nach `/data/backups/mcas-<zeit>-<art>.db`; den Namen bekommt die Datei erst, wenn sie
  vollständig ist (`.partial`).
  - Aufbewahrung: 14 Tage, 8 Wochen, 12 Monate.
  - Manuelle und Sicherheits-Backups: jeweils die neuesten 20.
- Vor einer Migration (`Services.start`, `Database.needsUpdate`): `BackupService.beforeUpdate` legt `pre-update` an, erst
  danach ändert Flyway das Schema. Scheitert das Backup, startet der Server nicht und die Datenbank bleibt, wie sie ist. Ein
  Container, der immer wieder neu startet, lässt von demselben Stand nur ein Backup liegen.
- Wiederherstellung: Sicherheits-Backup, Datei tauschen, neue Server-Epoche, fehlende Seeds ergänzen.
- Backups enthalten nur die Datenbank. Dateien unter `/data/files` sichert der Betrieb mit dem ganzen Volume;
  `/data/cache` ist abgeleitet und darf fehlen.

## Web-App

`web/src/`

| Bereich | Inhalt |
|---|---|
| `router.tsx` | TanStack Router; Seiten werden teils lazy geladen (Trends, Analyse, Labor, Vitals, Berichte, Druckseiten); Druckseiten hängen direkt an der Wurzel, nicht an `AppLayout` |
| `components/` | `AppLayout` (Navigation, Befehlspalette Strg+K), `EChart`-Wrapper (Canvas oder SVG), `PageHeader`, Picker |
| `features/<bereich>/` | Tagebuch, Tabelle, Reaktionen, Trends, Analyse, Übersicht, Austesten, Kataloge (inkl. Therapiephasen), Labor & Dokumente, Vitals & Stehtest, Berichte (Arztbericht, Notfallausweis, Druckseiten), Einstellungen (inkl. Geräte mit QR-Code), Auth |
| `api/` | `client.ts` (fetch mit CSRF-Header), `hooks.ts` (TanStack Query), `types.gen.ts` (generiert) |
| `i18n/` | `de.ts` (Referenz) und `en.ts` (gegen `de` typisiert) |
| `lib/` | Farben (Energie-Skala und Urin-SG wie in der App), Datumsfunktionen, Statistik-Helfer, Symptome, Analyse-Formatierung, Austest-Vorlagen und -Regeln, Laborwerte (Eingabe wie im Befund, Referenz, Formel), Dateien (Vorschau-Strategie, Upload per XHR mit Fortschritt), Vitals (Formatierung, Hauptlage, Messplan, Uhr des geführten Tests, Entwurf), Berichte (Zeitraum, Druckauftrag, ganze Einträge mit „+N“), Profil (Bereinigen, Sortierung der Unverträglichkeiten, Übernahme aus dem Katalog ohne Dosis) |

- **Live-Aktualisierung:** `useLiveUpdates` (in `AppLayout`, nur angemeldet) hört auf `/api/events` und lädt die
  Queries der geschriebenen Tabellen neu (`lib/live.ts`); unbekannte Tabellen laden alles neu, `reset` ebenso.
- **Datenaktualität:** Schreib-Hooks invalidieren nach jedem Eintrag `day`, `days`, `episodes`, `timeline`, `analysis`,
  `overview` und `challenges`; Katalogänderungen invalidieren `catalog` und `analysis`; Phasen zusätzlich `schedules`
  und `challenges`; Laborwerte `labs` und `day`; Dateien `attachments`, `files`, `day` und `labs`; Einträge auch
  `vitals` (Reaktionen bestimmen die Ruhewerte, Mahlzeiten und Trinken die Stehtest-Rahmenbedingungen); Stehtests
  `vitals` und `day`; das Profil `profile` und `reports`. Die Druckseite des Berichts lädt nicht bei Fokus neu.
- **Code-Splitting:** Trends, Analyse, Medikamente, Labor, Vitals, Berichte und Druckseiten laden lazy, damit ECharts nicht im Haupt-Chunk landet.
- **Gestaltung:** Mantine-Theme mit Teal der App, Hell/Dunkel; Diagramme mit ECharts, eine y-Achse pro Diagramm,
  Status-Farben nur mit Icon und Text.

## Auslieferung

- **Dockerfile:**
  - Mehrstufig: Web-Build (Node) und Server-Build (Gradle 9) laufen auf der Build-Plattform, damit arm64 nicht unter
    QEMU kompiliert wird; das Laufzeit-Image ist `eclipse-temurin:21-jre`.
  - Eine eigene Schicht lädt vorab alle externen JARs (`:server:resolveDependencies`, nur Build-Dateien von `core` und
    `server` kopiert; `core` selbst wird erst mit den Quellen gebaut). Sie bleibt im
    CI-Cache, solange sich die Build-Dateien nicht ändern; sonst würde jeder Build alles von Maven Central holen, das
    bei vielen Downloads mit 429 antwortet. `gradle.properties` lässt Gradle 429 außerdem länger wiederholen.
  - Das Entrypoint-Skript setzt den Besitz von `/data` auf `PUID`/`PGID` und startet den Server ohne Root.
  - `HEALTHCHECK` auf `/healthz`.
- **CI** (`.github/workflows/ci.yml`):
  - Job „Tests“: `core`- und Server-Tests (inkl. Drift von TS-Typen und OpenAPI), Web-Typecheck, Unit-Tests, Build und
    Playwright-E2E gegen das echte Server-Paket.
  - Job „Docker image“: Smoke-Test des Containers, inklusive Upload eines synthetischen PNG und Abruf des
    Vorschaubilds (prüft ImageIO im echten Laufzeit-Image).
  - Auf `main` zusätzlich: Multi-Arch-Image nach `ghcr.io/kaleb233/mcas-backend` mit `latest` und `v0.0.N`, Git-Tag
    und GitHub-Release.
- **Konfiguration:** Umgebungsvariablen siehe [README](../README.md#konfiguration); Betrieb hinter VPN oder Reverse Proxy
  siehe [deployment.md](deployment.md).
