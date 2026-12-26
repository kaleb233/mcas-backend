# 0021 – Standalone: eigene Datenbank auf dem Handy, gemeinsame Logik in `core`

- **Status:** angenommen; die Auslöser-Analyse rechnet seit [ADR 0026](0026-analysis-in-core.md) auch das Handy
- **Datum:** 03.12.2026

## Kontext

Der Standalone-Modus aus [ADR 0016](0016-mobile-client.md) braucht auf dem Handy dieselbe Logik wie der Server:
Prüfregeln, sicheres Speichern mit `baseRev` und Merge ([ADR 0018](0018-client-writes.md)), `change_log` und
Tombstones ([ADR 0004](0004-tombstones-changelog-baserev.md)), Kataloge mit `in_use`, Tage, Reaktionen und Profil. Bis
3d lag all das im Server und hing an JDBC; der Treiber (xerial) hat keine Android-Bibliotheken. Ein zweiter Nachbau in
der App hätte die sicherheitsrelevanten Regeln (nie still archivieren, nie Verträglichkeit setzen, Verdacht als
Verwendung) doppelt – sie wären früher oder später auseinandergelaufen.

Dazu nutzt die Logik SQLite-Funktionen, die das System-SQLite von Android 10 (3.22) nicht kennt oder nicht
garantiert: UPSERT, `VACUUM INTO` (für Backups), `json_each` (Verdachtslisten). Flyway läuft auf Android nicht.

## Entscheidung

**SQLite kommt mit der App:** `androidx.sqlite:sqlite-bundled` statt des System-SQLite – dieselben Funktionen wie auf
dem Server, unabhängig von der Android-Version. Die APK wird dafür etwa 3,5 MB größer (drei ABIs).

**Logik in `core` hinter einer SQL-Schnittstelle:**
- `store/Sql`: Abfragen mit Positions-Parametern; Werte als Long, Double, String, ByteArray oder null (`Sql.bindable`
  wandelt den Rest); Spalten zählen ab 1 wie in JDBC, Zahlen-Getter liefern 0 für NULL und `wasNull()` sagt es.
- `SqlDatabase`: `read {}` und `write {}` mit genau einem Schreiber und `BEGIN IMMEDIATE`; ein Fehler im Block oder
  beim Commit rollt zurück. `ChangeRecorder` erfährt jede Zeile, die `RowStore` schreibt; die Datenbank meldet sie
  nach dem Commit weiter (Server: `ChangeBus` für die Live-Ereignisse).
- Nach `core` ziehen: Tabellen-Registry, `Values`, `RowStore`, `Seeds`, Merge-Regeln, `Validation`, `DtoMapping`,
  `WriteContext`, `EntryService`, `DayService`, `ProfileService`, `VitalService`, `Reactions` mit
  Nacht-Normalisierung, `RestingVitals`, `StandTestEvaluator`, `Safety`; `ApiException` trägt den HTTP-Status als Zahl.
- Uhr und Zeitzone werden übergeben; nichts in `core` liest die Systemuhr oder die Zeitzone des Systems.
- `core` nutzt nur Java-APIs, die es auf Android 10 gibt. `-Xjdk-release=17` reicht dafür nicht (`List.of`,
  `readAllBytes` …); die CI prüft die Klassen gegen die Signaturen von API 29 (animal-sniffer).

**Ein Endpunkt-Verzeichnis:** `service/Operations` ordnet jedem Endpunkt, den Server und Handy beide beantworten,
die Dienst-Funktion zu – samt Standard-Zeiträumen und Parameter-Prüfung: Einträge (CRUD und Tagesprotokoll-PATCH),
Kataloge, Tage, Reaktionen, Zeitleiste, Vitals-Einträge und -Bericht, Profil, Verlauf und die Liste der
Therapiephasen. Der Server registriert daraus seine Routen, die App ruft es lokal auf (`LocalApi`, 3d-3). Nur der
Server beantwortet: Konto, Geräte, Live-Ereignisse, Analyse, Austeste, Labor, Dateien, Stehtest, Berichte,
Import/Export, Backups und das Anlegen oder Ändern von Therapiephasen. Schreibquelle auf dem Handy ist `local`
(`WriteContext.LOCAL`).

**Migrationen in `core`:**
- Die SQL-Skripte liegen in `core/src/main/resources/db/migration/` (per `git mv` verschoben, Flyway-Prüfsummen
  unverändert). Der Server bleibt bei Flyway.
- Das Handy nutzt `store/Migrations`: feste Skriptliste, ein Zerleger für Anweisungen (Kommentare, Zeichenketten,
  Bezeichner in Anführungszeichen, Trigger-Rümpfe), Stand in `PRAGMA user_version`, Kennung `PRAGMA application_id`
  = „MCAS“. Jedes Skript läuft in einer eigenen Transaktion, die auch seine Version schreibt. Fremdschlüssel sind dabei
  aus und werden vor dem Commit geprüft, wie SQLite es für Schema-Änderungen vorschreibt: ein Verstoß rollt das Skript
  zurück. Eine neuere Version oder eine Datei ohne Kennung, die schon Tabellen hat (etwa eine Server-Datenbank), lehnt
  er ab.
- Auch die Tabellen, die nur der Server füllt (Nutzer, Sitzungen, Geräte, Kopplungscodes, Einstellungen,
  Import-Basis), entstehen auf dem Handy und bleiben leer. So haben Backup-Prüfung und Abgleich (3e) überall dasselbe
  Schema.
- Neue Migrationen nur als SQL-Datei, eingetragen in `Migrations.SCRIPTS`. Ein Tabellen-Umbau geht als SQL nach dem
  Verfahren von SQLite (neue Tabelle, kopieren, alte löschen, umbenennen): Beide Ausführer schalten die Fremdschlüssel
  dafür ab und prüfen sie danach. Die frühere Regel „Tabellen-Umbau nur als Java-Migration“
  ([ADR 0002](0002-jdbc-table-registry.md)) gilt nicht mehr.

**Ein Vertrag für jede SQL-Umsetzung:** `core` liefert als Test-Fixtures `contract/CoreContract`, geschrieben mit
kotlin.test (JUnit 4 und 5): Fälle zu Werten und Umwandlungen, nummerierten Parametern und `json_each`, Rollback und
Fremdschlüsseln beim Commit, dazu das Client-Szenario des Golden-Tests direkt auf `Operations`. Dessen Transkript
(Antworten, Konflikte, `change_log`, alle Zeilen) liegt in den Fixtures; der Server prüft es mit JDBC und Flyway, die
App mit dem gebündelten SQLite. Das Szenario scheitert, wenn `Operations` einen Endpunkt bekommt, den es nicht aufruft.

**Backups auf dem Handy** (Entscheidungen des Nutzers, umgesetzt in 3d-3): eine normale SQLite-Datei aus
`VACUUM INTO`, ohne Passwort; von Hand an einen frei wählbaren Ort und täglich automatisch in einen gewählten Ordner,
Aufbewahrung 7, 14 oder 30 Tage (Vorgabe 14), die drei neuesten bleiben. Eingespielt wird nur nach Prüfung von Kennung,
Version, `integrity_check`, `foreign_key_check` und Schema (gleich einer frisch angelegten Datenbank derselben Version);
vorher sichert die App den aktuellen Stand. Kein Android-Cloud-Backup.

## Konsequenzen

- Eine Regel ändert sich an genau einer Stelle. Ändert sich Verhalten, zeigen es zwei Golden-Dateien als Diff: das
  HTTP-Szenario des Servers und das Transkript in `core`; `UPDATE_GOLDEN=1` schreibt beide neu.
- Der Server verhält sich unverändert: Für alle Schritte des HTTP-Szenarios sind die Antworten auf `Operations`
  byte-gleich mit denen über HTTP. Seine Migrationen kommen aus dem `core.jar`.
- `core` bleibt frei von JDBC, Ktor und Systemuhr; neue Java-APIs fallen in der CI auf, nicht erst auf dem Handy.
- Ein neuer Endpunkt, den auch das Handy beantworten soll, gehört in `Operations` und damit ins Szenario.
- Analyse, Austeste, Labor, Dateien und Berichte bleiben Server-Funktionen; im Standalone-Modus gibt es sie vorerst
  nicht, Therapiephasen entstehen nur im Web.
- Backups sind unverschlüsselt und enthalten den ganzen Änderungsverlauf, auch gelöschte Werte.
- Das animal-sniffer-Plugin nutzt Gradle-APIs, die Gradle 10 und 11 entfernen; vor dem Wechsel aktualisieren oder durch
  eine eigene Prüfung ersetzen.
