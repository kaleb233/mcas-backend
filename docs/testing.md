# Tests

Was wo getestet wird, mit welchen Daten, und welche Tests man bei welcher Änderung im Blick behalten muss.

## Befehle

```bash
./gradlew :core:check :server:test                       # Kern (Tests, Android-10-APIs) und Server (inkl. Drift von TS-Typen und OpenAPI)
UPDATE_GOLDEN=1 ./gradlew :server:test --tests '*GoldenTest*' --tests '*CoreContractTest*'   # die drei Golden-Dateien nach gewollter Änderung
UPDATE_TS_TYPES=1 ./gradlew :server:test --tests '*TsTypesTest*'   # TS-Typen nach DTO-Änderung neu erzeugen
UPDATE_OPENAPI=1 ./gradlew :server:test --tests '*OpenApiTest*'    # docs/openapi.json nach API-Änderung neu erzeugen
SYNC_RUNS=2000 SYNC_SEED=50000 ./gradlew :server:test --tests '*SyncContractTest*' -i   # viele Zufallsverläufe des Abgleichs
cd web && npm run typecheck && npm test                  # Web: Typecheck und Vitest
./gradlew :server:installDist && cd web && npm run build && npx playwright test   # Ende-zu-Ende
```

In der Cloud-Session braucht npm `NO_PROXY=localhost no_proxy=localhost npm --noproxy=localhost …`. Playwright ist auf
1.63 festgelegt, passend zum vorinstallierten Chromium; nicht `playwright install` ausführen. Gradle lädt in der
Cloud-Session über den Google-Spiegel von Maven Central (Init-Skript des Setup-Skripts, siehe Roadmap Phase 3b), weil
Maven Central über den Proxy oft mit 404/429 antwortet.

## Kern (`core`, JUnit 5)

`:core:check` prüft außerdem die Klassen von `core` und seinen Test-Fixtures gegen die Java-APIs von Android 10
(animal-sniffer, Signaturen von API 29): `-Xjdk-release=17` allein lässt z. B. `List.of` und `readAllBytes` durch.

| Test | Sichert ab |
|---|---|
| `MigrationsTest` | Zerleger des Schema-Ausführers: `;` in Kommentaren, Zeichenketten und Bezeichnern in Anführungszeichen trennt nicht, Trigger-Rümpfe bleiben eine Anweisung; jedes Skript der Liste ist da und zerfällt in Anweisungen |
| `IdsTest` | feste UUIDv5-Testvektoren (Profil, `symptom:flush`, `labtest:tryptase`, Tagesprotokoll 2026-11-20, geplante Einnahme, eingetragene übliche Mahlzeit – unabhängig mit Python berechnet), nur kanonische UUIDs als Client-ID, Seed-Katalog konsistent |
| `ThreeWayMergeTest` | feldweiser 3-Wege-Merge (einseitig gewinnt, beidseitig das Neuere, fehlende Basis, Mengen-Merge für Listen) |
| `SyncTablesTest` | die abgeglichenen Felder sind genau die der API-Eingaben; jedes Feld steht in genau einer Gruppe; Einträge kommen vor den Zeilen, die sie benutzen; gleiche Namen |
| `SharedRulesTest` | Regeln, die Server und App gleich anwenden: Kopplungs-Link (Hin und zurück, Code-Normalisierung wie der Server, andere Versionen und Adressen ohne http(s) abgelehnt), Nacht-Regel (23:15 gleicher Tag, 00:30 und 11:59 nächster Tag, 12:00 gleicher Tag), „mit Ärztin/Arzt besprechen“ (Grad 3/4, Atemwege, Kreislauf, sonst nicht) |

`UsualMealsTest` prüft, welcher Eintrag für welche übliche Mahlzeit steht: höchstens zwei Stunden daneben, der nächste zuerst, jeder nur
einmal, ein Snack nur für einen Snack.

## Server (JUnit 5 + Ktor `testApplication`)

| Test | Sichert ab |
|---|---|
| `DatabaseTest` | Migration legt alle Tabellen an; parallele Schreibzugriffe werden serialisiert und bekommen eindeutige, steigende `rev`; Tagesprotokoll-IDs sind deterministisch (UUIDv5) |
| `CsvTest` | CSV-Quoting und -Parser wie im App-Export |
| `ImportTest` | App-Backup und CSV-ZIP vollständig importiert; Lebensmittel/Medikamente, die ein Austest bzw. eine Phase nutzt, kommen nach Handy-Löschung archiviert zurück, Ersetzen lässt beide Tabellen unberührt; erneuter Import ändert nichts; Web-Änderungen überleben, Handy-Änderungen und -Löschungen kommen an; Konflikte im Bericht; älteres Backup abgelehnt (außer `force`); Ersetzen behält Server-Felder; auf dem Handy gelöschter, noch benutzter Tag kommt archiviert zurück; „Nur ergänzen“ fügt nur hinzu, ordnet Kataloge per Name zu und übersteht spätere Handy-Importe; Server-Backups werden nicht als Handy-Import angenommen |
| `ApiTest` | Setup-, Session- und CSRF-Regeln; Login-Rate-Limit; CRUD mit `baseRev`-Konflikten (409 `stale`); Mahlzeiten behalten ihre Lebensmittel, benutzte Katalogeinträge sind nicht löschbar; PATCH setzt und löscht einzelne Felder; Upload-Import per HTTP |
| `BackupTest` | Backup ist eine lesbare SQLite-Kopie, Wiederherstellung bringt den alten Stand zurück, Aufbewahrung täglich/wöchentlich/monatlich, nur Server-Backups sind wiederherstellbar; vor einer Migration entsteht `pre-update` mit dem alten Schema, ohne dieses Backup ändert sich nichts, scheitert der Start immer wieder, bleibt eines je Stand; eine abgebrochene Kopie sieht nie wie ein Backup aus |
| `SymptomsTest` | Symptom-Seeds deterministisch und nicht wieder eingefügt, Symptomlast, Ersetzen-Import lässt Server-Tabellen unberührt, Reaktions-Cluster, Zeitfenster-Timeline mit Nacht-Korrektur |
| `AnalysisTest` | siehe unten |
| `DoctorHintTest` | „mit Arzt besprechen“ in der Analyse ([ADR 0008](adr/0008-safety-rules.md)): Eine Reaktion begann vor dem Essen mild und wurde danach schwer; sie begann im Fenster und wurde erst nach dessen Ende schwer; Tage bis zum Ende des nächsten, auch mit Tags ohne Uhrzeit. In 500 zufälligen Tagebüchern steht der Hinweis genau dort, wo er soll, auch bei allem, was unter den Vorkommen mit etwas Schwerem steht; ein Versuch fragt nach denselben Lebensmitteln, bis auf die Fälle, die `Safety` nennt |
| `PoissonLimitsTest` | die Grenzen eines Poisson-Mittels aus `core` gegen commons-math, bis 600 Reaktionen |
| `FindingsCacheTest` | Ergebnisse gelten, bis sich etwas ändert oder zehn Minuten um sind, und Veraltetes geht sofort; nach einem wiederhergestellten Backup; die Uhr zurückgestellt; der erste Eintrag liegt „morgen“ |
| `StandingMedicationTest` | Dauermedikation ([ADR 0023](adr/0023-standing-medication.md)): zählt ab dem Augenblick des Einrichtens, macht keinen Tag erfasst; Ausgelassenes und andere Dosis (`baseRev`, nie gemergt); aus, aus bis zu einem Tag, wieder an (geplantes Ende aus dem Verlauf, dazwischen Fälliges ausgelassen), beendet; wiederholte Aufrufe; ältere Clients lassen neue Felder stehen; Löschen nimmt Notizen mit; übliche Uhrzeiten in den Vorschlägen; Einnahmetreue; HTTP |
| `EveningTest` | Abendantwort und übliche Mahlzeiten ([ADR 0024](adr/0024-evening-answer-usual-meals.md)): „alles wie immer“ trägt nur ein, was fehlt, und ändert beim zweiten Mal nichts; eine andere Mahlzeit um diese Zeit steht für die übliche; aus dem Tag Gelöschtes bleibt draußen, bis die Person es wieder will; alles oder nichts; veraltetes Tagesprotokoll im Web abgelehnt, vom Gerät gemergt; Import und Löschschutz; HTTP |
| `TrialTest` | Versuche ([ADR 0025](adr/0025-trials.md)): alle fünf Arten starten, auslassen, berichtigen, früher beenden, löschen; der Plan der Dauermedikation bleibt unangetastet, auch heute begonnen, zwei hintereinander oder nachgetragen; nur einer zur Zeit; ab jetzt beginnen und beenden, auch am letzten Tag; Tage zwischen zwei Einnahmen; dieselben Tage auf zwei Geräten; ausgelassene Tage überstehen Kürzen und Verlängern; eine Dosis berichtigen, wenn der Plan längst ein anderer ist; Urteil erst nach dem Ende und je Versuch, in den Katalog nur auf Klick; wiederholte Aufrufe ändern nichts; HTTP |
| `TrialSafetyTest` | wann vorher eine Ärztin oder ein Arzt davon wissen muss ([ADR 0008](adr/0008-safety-rules.md), 0025): welcher geplante Versuch nicht beginnt, dass das am ersten Tag entschieden wird und keine spätere Berichtigung daran rührt (in beide Richtungen); Beschwerden zählen in ihrem Augenblick, auch in einer Reaktion, die vorher begann, schwere Reaktionen solange sie dauern, und nichts, was vor dem Beginn vorbei war; eine Bestätigung nur für eine Sache und das, was die Person dabei gesehen hat, auch wenn die Anfrage später ankommt oder das Formular lange offen stand; ein ergänzter Eintrag ändert daran nichts, ein schlimmerer schon; später beginnen lassen versteckt nichts; wer gefragt wird, bekommt die Gründe und kann antworten; zurückgehalten bleibt zurückgehalten, bis neu geplant wird; dieselbe Sache unter zweitem Eintrag; Berichtigungen umgehen nichts; Austeste fragen, sobald ein Versuch es täte |
| `TrialAnalysisTest` | Versuche in der übrigen Auswertung: Lebensmittel zählen als gegessen (in der Mahlzeit, für sich, ohne Uhrzeit nur am Tag), machen keinen Tag erfasst und sind keine Stufe eines Austests; keine Therapieumstellung, aber ein Störfaktor; was die Person beibehält, ist eine Änderung, auch noch während des Versuchs; Arztbericht nur mit Urteil, dazu anders genommene Mittel |
| `TherapyTest` | Therapiephasen: Validierung, keine Überlappung, atomarer Dosiswechsel, Löschschutz; Vorschläge aus den Fixture-Einnahmen; Adhärenz (nicht erfasste Tage zählen nicht); Phasen ersetzen geschätzte Regime als Blockgrenzen (`MEDICATION_CHANGE`, `MEDICATION_RAMPED`); Vorher/Nachher (Null-Fall, eingebauter Effekt, läuft noch, zu wenig Daten, Störfaktoren, Energie auch ohne Mahlzeiten, „nicht vergleichbar“ bei Energie und wenn die Abendantworten mitten im Vergleich beginnen, auf einer Seite häufiger sind oder auf beiden zu selten) und Kalibrierung der Entscheidungsregel (siehe unten) |
| `ChallengeTest` | Austeste auf Fixture plus synthetischen, vollständig erfassten Tagen ab 21.11.2026: verträglich, Reaktion in Stufe 1/2/spät, Störfaktoren und Maskierung, Sicherheit (Grad 3, Atemwege 20 h vs. 30 h, verknüpfte Episode, kritische Stufe, frische Bestätigung), fehlende Daten, laufende Fenster, Mahlzeit-Vorschläge und Ersatz nach Re-Import, jede Vorbedingung, ein aktiver Austest, Status erst nach „übernehmen“, Auswertung schreibt nie, 72 h über die Zeitumstellung, HTTP |
| `LabsTest` | Labor-Seeds (feste IDs, lokalisiert, nach Tombstone nicht neu, nach Wiederherstellen ergänzt); Validierung, Befund atomar, Katalog-Löschschutz; Einheiten tabellengetrieben (Schreibweisen, exakte Faktoren, `G/l` ≠ `g/l`, µg/mmol ≠ µg/g, nie über Arten); Reihen und Referenz-Markierung; Tryptase-Regel (Basis 5 → Schwelle 8,0, akut 8,0 erfüllt, 7,9 nicht; Grenzwerte als Intervalle; nächste saubere Basis, „abhängig vom Basiswert“; Zeitbänder und Hinweise; Basis 20 h nach Reaktionsende markiert); Reaktion löschen löst Verknüpfungen; Labor-Writes ändern den Analyse-Datenstand nicht; HTTP |
| `AttachmentsTest` | Typ am Inhalt erkannt, Name/Größe/Hash vom Server; SVG, HTML, ZIP, Text abgelehnt ohne Rückstände; 25-MB-Limit; gleicher Inhalt eine Datei, erst das Löschen des letzten Anhangs entfernt sie; EXIF-Aufnahmezeit und Drehung (Vorschau hochkant); Transparenz auf Weiß; riesige und manipulierte PNGs ohne Dekodieren; nach Absturz kein zweiter Versuch; Verknüpfungen geprüft und beim Löschen gelöst; fehlende Datei gemeldet; manipulierter Hash bleibt in der Ablage; Aufräumen behält Dateien aus Backups; Gesamtexport mit Dateien; Header je Typ (Content-Type, CSP, `filename*`, ETag/304) |
| `VitalsTest` | Einzelmessungen: Bereiche, Blutdruck nur als Paar, mindestens ein Wert, `baseRev`; Ruhewerte als Median je Lage ohne Messungen während Episode und Symptom ohne Dauer (1 h); Hauptlage mit Gleichstand → sitzend; Tage nur mit Vitals in Übersicht, Tagesdetail und Zeitleiste; Stehtest-Beschwerden sind keine Reaktionen; Cache: Messungen ändern nur die Version der Zusammenhänge, Stehtests keine; Ruhepuls als Ergebnis-Reihe („Trinkmenge am Vortag → Ruhepuls“ robust), zu seltene Reihen fallen nach dem Trend-Abzug weg; HTTP |
| `StandTestTest` | Auswertung tabellengetrieben: Basis aus zwei/einem/keinem Wert, instabil, kurze Ruhe, hoher Ruhe-Blutdruck; Puls-Befund (zwei Messungen, genau 30 zählt, 29,5 nicht, nur eine, bis Minute 9, abgebrochen nie „nicht erfüllt“, Minute 0 und > 10 zählen nicht); Blutdruck-Befund (Minute 3, Minute 1 bestätigt/unbestätigt, ohne Folgemessung, verzögert, nur bis/nur nach Minute 3, ohne Basis); alle 25 Kombinationen des Gesamtergebnisses; Gründe für „mit Ärztin/Arzt besprechen“; Validierung des Dokuments; Rahmenbedingungen aus dem Tagebuch inkl. Therapiephasen; Vorabprüfung 24 h/72 h; HTTP |
| `ProfileTest` | genau ein Profil mit fester ID: Anlegen mit `baseRev = 0`, zweites Anlegen und veraltete `rev` → 409 `stale`; Validierung (Längen, Listen-Grenzen, Daten nicht in der Zukunft, Blutgruppe, Status und Arten); ein später gelöschtes Medikament blockiert das Speichern nicht, der gespeicherte Name bleibt; Profil im Gesamtexport, Analyse-Datenstand unverändert; HTTP |
| `ReportTest` | Fixture plus synthetischer Tag 10.11.2026 (Grad-3-Episode mit Tomate als Verdacht, Bei-Bedarf- und Notfall-Medikament im Fenster, Dauermedikation und Einnahme 2 h 15 min nach dem Ende außerhalb, kritische Reaktion ohne Episode, Tryptase-Basis und Akutwert, Foto und PDF, Therapiephase, abgeschlossener Austest, Stehtest, Messungen): Bericht schreibt nie (`change_log` unverändert); Kennzahlen, Wochen ab Montag, Ruhewerte (Median sitzend); Symptome je Organsystem, Tags ohne Zuordnung unter „sonstige“; nur Episode und kritische Reaktion; Akut-Medikation mit Fenstergrenzen; Einnahmen auch ohne Phase, Bei-Bedarf je 30 Tage, Einnahmetreue im Zeitraum, laufende Phasen; Tryptase-Regel; Tomate und Käse „verdächtig“, „beobachten“ genau wie auf der Analyse-Seite; Austeste nur mit dem Urteil des Menschen; Lebensmittel nach Einstufung; nur Fotos (JPEG/PNG); Zeitraum-Prüfung und Standard (90 Tage), ohne Tagebuch keine Auslöser-Hinweise; Foto-Filter von `/api/attachments` |
| `TsTypesTest` | `web/src/api/types.gen.ts` passt zu den Kotlin-DTOs (CI schlägt sonst fehl) |
| `OpenApiTest` | `docs/openapi.json` ist aktuell; jede registrierte `/api`-Route hat eine Endpunkt-Beschreibung und umgekehrt; jeder geschützte Endpunkt antwortet ohne Login mit 401; das ausgelieferte Dokument ist das erzeugte; jeder Fehlercode, den Server und `core` werfen, steht in `ErrorCodes` (Quelltext-Scan). Das Dokument besteht außerdem `openapi-spec-validator` (von Hand geprüft) |
| `DevicesTest` | Kopplungscode: Format, QR-Link, 10 Minuten (TestClock), einmalig, neuer Code entwertet alte, Tippfehler O/0 und I/L/1, Rate-Limit; nur Hashes in der Datenbank; Geräte-Token auf Tagebuch-Endpunkten, 403 auf Admin-Endpunkten, CSRF weiter Pflicht, Session ist kein Gerät; Trennen sofort wirksam (`device_revoked`), selbst trennen; „zuletzt aktiv“ höchstens alle 5 Minuten; Wiederherstellen behält die aktuelle Geräteliste |
| `ClientWritesTest` | Client-ID bleibt, Wiederholen ohne Duplikat und neue `rev`, `id_conflict`, `deleted`, ungültige ID; `createdAt` zurückdatiert ja, mehr als 5 Minuten voraus nein; Merge einseitig, beidseitig (neuere Änderung gewinnt, korrigierte Handy-Uhr, Header), Web weiter strikt; `foodIds` und Verdachtslisten als Menge, Stehtest-Werte als Ganzes; ungültiges Merge-Ergebnis abgelehnt; Phasen mergen nie; Löschen idempotent, gewinnt, endgültig; unveränderte Writes ohne `rev` (auch PATCH); Profil-Merge; Upload, Befund und Dosiswechsel wiederholbar; Quelle `device:<id>`; SYMPTOM-Tag mit Client-`createdAt` live; Nacht einen Tag später nicht verschoben |
| `EventsTest` | `ready`, `change` mit Tabelle, Quelle und höherer `rev` nach einem Commit, kein Ereignis nach einem abgelehnten Write (nur `ping`), `reset` nach Wiederherstellen; ein Client, der einfach verschwindet, ist kein Fehler im Log; `/api/info` nennt `apiVersion` |
| `ReactionRulesTest` | Lebensmittel und Tags, die nur als Verdacht einer Reaktion vorkommen, sind nicht löschbar (409 `in_use`), nach dem Entfernen des Verdachts schon; schon verwaiste Verdachts-IDs blockieren das Speichern nicht, neu hinzugefügte gelöschte schon (400); der Import holt ein gelöschtes, verdächtigtes Lebensmittel archiviert zurück; `critical` je Reaktion nach dem Cluster (Grad 1 + Flush nein, Grad 1 + Atemnot ja, Grad 3 ja); `/api/info` nennt `apiRevision` |

| `SyncTest` | der Abgleich über HTTP mit einem echten `PhoneSync`: nur für gekoppelte Geräte, falsche Parameter; laden, senden, zusammenführen, fragen; verlorene Antwort ohne Duplikat; Backup vor dem ersten Senden je Gerät, ohne Backup wird nichts angenommen; `epoch_changed` nach einer Wiederherstellung und Zusammenführen; Live-Ereignis nach dem Senden |
| `SyncContractTest` | der Vertrag des Abgleichs (siehe unten) auf vier Server-Datenbanken; 60 Zufallsverläufe je Art auf Datenbanken im Speicher (`SYNC_RUNS`, `SYNC_SEED`) |
| `GoldenTest` | das Client-Szenario über HTTP (gekoppeltes Gerät mit Merge und Web-App ohne, feste Uhr und IDs): Anlegen und Wiederholen, Merge mit und ohne Konflikt, Check-in, Kataloge mit `in_use`, Verdacht, Löschen, Profil, Tage, Zeitleiste; die Golden-Datei `server/src/test/resources/golden/client-scenario.txt` hält jede Antwort mit Konflikt-Header, dann `change_log` und alle Zeilen fest |
| `CoreContractTest` | der Vertrag von `core` (siehe unten) auf der Server-Datenbank: JDBC und Flyway-Schema, je Fall eine frische Datenbank; das Transkript des Client-Szenarios auf `Operations` |
| `SchemaRunnerTest` | der Schema-Ausführer des Handys baut genau das Schema, das Flyway baut; jede ältere Version steigt mit ihren Zeilen auf die neueste; neue Datei bekommt Kennung und Version, Fremdschlüssel-Einstellung wie vorher; neuere Version, Server-Datenbank, fremde Kennung und unmarkierte Datei mit Tabellen abgelehnt; Fremdschlüssel-Verstoß rollt das Skript zurück und lässt die Version |

`TestEnv.kt` stellt `withServices` (Dienste mit temporärem Datenverzeichnis) und `apiTest` (echter HTTP-Stack mit
eingeloggtem Client) bereit. Die `TestClock` startet bei `1_796_000_000_000` ms (30.11.2026), also nach den
Testdaten, und läuft nur weiter, wenn ein Test es verlangt.

## Vertrag von `core` (Test-Fixtures)

`core/src/testFixtures/…/contract/CoreContract` ([ADR 0021](adr/0021-standalone-core.md)) prüft, was die gemeinsame
Logik von einer SQLite-Umsetzung hinter `Sql`/`SqlDatabase` braucht. Jeder Fall bekommt eine migrierte Datenbank
ohne Zeilen; geschrieben mit kotlin.test, damit JUnit 4 (App) und JUnit 5 (Server) sie melden.

- `CoreContract.cases`: Werte und Umwandlungen wie in JDBC (Long-Grenzen, Double, Unicode, BLOB, NULL mit
  `wasNull`, Spaltennamen), nummerierte Parameter und `json_each`, Rollback bei Fehlern im Block, Fremdschlüssel
  beim Commit (danach nimmt die Datenbank wieder Writes an).
- `CoreContract.scenario`: das Client-Szenario des `GoldenTest` direkt auf `Operations`, dazu jeder Endpunkt, den der
  Golden-Test auslässt – das Szenario scheitert, wenn `Operations` einen Endpunkt bekommt, den es nicht aufruft. Das
  Transkript liegt in `core/src/testFixtures/resources/contract/client-scenario.txt`; für die Schritte des Golden-Tests
  sind die Antworten byte-gleich mit denen über HTTP.
- `FindingsContract`: ein nach fester Regel erfundenes Tagebuch über 160 Tage (Rötung oft nach Tomate, wenig Energie nach einem Tag mit Stress, sonst
  Zufall). Was darin auffällt, muss bis auf die letzte Ziffer dem Protokoll `findings.txt` entsprechen
  ([ADR 0026](adr/0026-analysis-in-core.md)).
- Server: `CoreContractTest` (JDBC). App: `:local` mit dem gebündelten SQLite (`CoreContract.all`, Phase 3d-3).

`contract/SyncContract` ([ADR 0022](adr/0022-sync.md)) prüft beide Hälften des Abgleichs zusammen: ein Server und bis zu
drei Handys auf echten Datenbanken, verbunden über ein Netz, das der Test steuert; jede Nachricht reist als JSON.

- `SyncContract.cases`: jeder Fall aus dem Plan einzeln – einseitige Änderungen, Listen, Fragen und Antworten,
  Löschungen, `in_use`, archivierte Rückkehr, gleiche Namen, Reihenfolge, verlorene und verspätete Nachrichten, offene Formulare, erster
  Kontakt, Wiederherstellung (auch einer Datei von außen), ein am Handy zurückgeholter Stand, neue App-Version, falsche Handy-Uhr, Ablehnungen, Seiten,
  Dauermedikation (Phasen, die sich gegenseitig Platz machen, überlappende Pläne, Notizen zu Einnahmen, die mit ihrem Medikament
  umziehen, mit ihm gelöscht werden oder mit der Phase gehen), dieselbe übliche Mahlzeit auf beiden Seiten eingetragen, Versuche (auf
  einer Seite zurückgehalten, auf der anderen neu geplant, abgesagt, von Hand begonnen oder etwas anderes geworden; Bestätigungen von beiden
  Seiten und nur für das, was dort stand; schwere Stufen eines Austests; ein Handy in einer anderen Zeitzone) – und jedes Feld jeder Tabelle
  in beide Richtungen.
- `SyncContract.histories`: Zufallsverläufe. Im Web und auf den Handys wird angelegt, geändert, gelöscht und geantwortet,
  Formulare bleiben offen, Nachrichten gehen verloren oder kommen zu spät, der Server wird wiederhergestellt. Zwei Prüfer
  laufen mit: Nach jeder Nachricht muss jede Zeile dem entsprechen, was aus dem letzten wirklich gemeinsamen Stand folgt –
  den kennt der Test auch dann, wenn die Antwort verloren ging. Am Ende sind alle Seiten gleich, und kein Wert ist
  verschwunden, den niemand ersetzt, gelöscht oder abgewählt hat. Auf keiner Seite steht dann ein geplanter Versuch, der von selbst
  beginnen würde, obwohl etwas Schweres dagegen spricht. Geht keine Nachricht verloren, darf es auch keine unnötige Frage geben.
- Ein Fehler nennt Art und Startwert (`seed`) und erzählt, was mit der Zeile geschah; mit `SYNC_SEED=<seed> SYNC_RUNS=1`
  läuft der Verlauf noch einmal.
- Dass der Test kaputte Regeln bemerkt, wurde mit absichtlich falschem Code geprüft (58 Regeln einzeln abgeschaltet, 29 davon zu
  Versuchen).

## Testdaten (`fixtures/`)

`python3 fixtures/make_fixture.py` erzeugt deterministisch (Seed `20261120`) ein App-Backup im Room-Schema v1
(`app-backup-v1.db`) und dieselben Daten als CSV-Export (`app-export-v1.zip`). Alles ist synthetisch.

- **Zeitraum:** 120 Tage vom 24.07. bis 20.11.2026, Zeitzone Europe/Berlin.
- **Mengen:**
  - 970 Getränke, 409 Mahlzeiten (1112 Lebensmittel-Zuordnungen), 105 Tages-Tags, 113 Tagesprotokolle
  - 600 Medikamenten-Einnahmen, 91 Nacht-Einträge
  - 20 Lebensmittel, 13 Tags, 5 Medikamente, 4 Behälter
- **Eingebaute Muster:**
  - Tomate (in ~15 % der Mittag-/Abendessen) → Symptom-Tag „Flush“ 2–4 h später in ~70 % der Fälle
  - Käse (~18 %) → „Juckreiz“ 3–6 h später in ~40 %
  - Stress-Tage (~20 %) → „Bauchkrämpfe“ (14–20 Uhr) in ~50 %; Energie sinkt an Stress- und Reaktionstagen
  - zufälliges Rauschen: Kopfschmerz, Herzrasen, Schlafmangel, Spaziergänge
- **Medikamente:**
  - Cetirizin 2×, Famotidin 1× täglich.
  - **Cromoglicinsäure ab Tag 60** (4× täglich), ohne eingebauten Effekt. Das ist ein Null-Fall für künftige
    Vorher/Nachher-Auswertungen.
- **Randfälle:**
  - jeder 17. Tag ohne Tagesprotokoll
  - Notiz mit Anführungszeichen, Zeilenumbruch und Emoji
  - Getränk ohne Behälter, Tag ohne Uhrzeit („Arzttermin“), Mahlzeit ohne Lebensmittel
- Alle Symptom-Tags sind „live“ erfasst (Zeit = Erfassungszeit).
- Nacht-Einträge liegen auf dem Datum des Morgens, anders als die echte App, die das Abend-Datum speichert.

## Analyse-Tests (`AnalysisTest`)

- **Eingebaute Auslöser werden gefunden:**
  - Tomate und Käse sind „verdächtig“, **kein anderes Lebensmittel**. Haferflocken sind die bekannte Falle: Ihre
    Frühstücke gingen zufällig vielen Reaktionen voraus.
  - Tomate reagiert im Fenster 2–8 h.
  - „Histaminreich“ ist ohne Tomate schwächer.
- **Null-Kalibrierung:**
  - 100 Läufe, in denen alle Reaktionen auf zufällige beobachtete Tage verteilt werden, über einen Zeitraum von einem
    Jahr mit 245 leeren Tagen.
  - Höchstens 10 % der Läufe dürfen einen „verdächtigen“ Kandidaten liefern, bei Auslösern wie bei Tagen.
  - Gemessen mit 300 Läufen: 3,7 % bzw. 3,3 %.
  - **Jede Änderung an der Methode muss diesen Test bestehen.**
- **Null-Kalibrierung mit Therapiephasen:** derselbe Lauf mit Phasen (Cromoglicinsäure mit 28 Tagen Anlaufzeit,
  Famotidin-Dosiswechsel) als Blockgrenzen, ebenfalls ≤ 10 %.
- **Null-Kalibrierung mit unterschiedlich vielen erfassten Tagen:** Schlechte Tage stehen immer im Tagebuch, von den ruhigen erst ab
  einem Tag alle, nur bis dahin oder nach und nach weniger; sechs Lebensmittel gibt es nur in der Zeit mit weniger ruhigen Tagen.
  Ebenfalls ≤ 10 %; gemessen mit je 240 Läufen 3–5 % bei Auslösern und 5–6 % bei Tagen, ohne die Trennung (`Stretches`) 9–23 % und
  10–19 %.
- **Tage:** Stress ist das stärkste Tag-Merkmal bei Reaktionstagen und auffällig bei Energie-Tiefs.
- **Ausschlüsse:** Mahlzeiten während einer aktiven Reaktion sind ausgeschlossen; Mahlzeiten in den 24 h danach werden
  bewertet, aber nur mit derselben Phase verglichen.
- **Nicht beurteilbar:** Ein Kandidat ohne Vergleichsmahlzeiten landet in dieser Kategorie.
- **Nächte:** Aufwachen gehört zum Folgetag, auch mit dem alten Datumsfehler.
- **HTTP:** alle Analyse-Endpunkte inklusive Validierung, `days`-Parameter, Drilldown und Übersicht.

**Probe-Läufe:** Um die Analyse auf den Testdaten zu untersuchen (z. B. alle Kandidaten mit O, E und z ausgeben),
eignet sich ein temporärer Test, der nur mit einer Umgebungsvariable läuft
(`if (System.getenv("PROBE") != "1") return`), Aufruf mit
`PROBE=1 ./gradlew :server:test --tests '*Probe*' -i`. Vor dem Commit wieder löschen.

## Regeln der Dauermedikation (`core`)

`SchedulePlanTest` prüft jede Aktion auf den Phasen eines Medikaments einzeln und danach 3000 Zufallsfolgen aus Ausschalten,
Einschalten und Ändern. Danach dürfen sich Phasen nie überlappen, dieselbe Aktion noch einmal darf nichts ändern, und was vor
diesem Augenblick gezählt hat, muss genau so bleiben. Dass der Test Fehler bemerkt, ist mit absichtlich falschem Code geprüft.
`StandingIntakesTest` prüft die abgeleiteten Einnahmen: Zeitpunkte des Ein- und Ausschaltens, Rhythmus, Zeitumstellung, Notizen
und ihre Zuordnung nach berichtigten Uhrzeiten.

## Versuche (`core`)

`TrialIntakesTest` prüft, welche Einnahmen ein Tag hat, wenn ein Versuch neben dem Plan steht: jede Art, Rhythmus, ausgelassene Tage, der
erste Tag ab mittags, der letzte bis mittags, Notizen, zwei hintereinander. Danach 3000 zufällige Pläne aus bis zu vier Phasen mit je einem Versuch: Außerhalb
seiner Tage muss Tag für Tag dasselbe herauskommen wie ohne ihn.

`TrialEvaluatorTest` prüft den Vergleich an einem Kalender von Hand (besser, schlechter, nur Energie, Warten, Lücken, andere Versuche in
der Nähe, ausgelassene Tage, zu welchem Tag eine Nacht gehört) und **kalibriert** ihn: 13 Fälle mit je 200 simulierten Tagebüchern ohne Effekt, höchstens 10 % Fehlalarme
(gemessen mit je 2000: 2–7 %). Ein mittlerer Unterschied muss mit jeder Wiederholung öfter gefunden werden. `TRIAL_RUNS=2000` rechnet
genauer. Änderungen am Vergleich müssen das bestehen.

## Vorher/Nachher-Kalibrierung (`TherapyTest`)

- **Reiner Kern** (`BeforeAfter`, ohne Datenbank): je 1000 simulierte Paare von 4-Wochen-Fenstern ohne Effekt mit
  latentem AR(1)-Schubprozess (φ = 0 und 0,8; 0,07 und 0,45 Reaktionen pro Tag; 10 % fehlende Tage) – Bereich schließt
  0 in höchstens 10 % aus. Der Test rechnet ohne Vorgeschichte (strenger als im Betrieb); mit Vorgeschichte wie in
  der Auswertung gemessen: 3,7–7,6 %. Zusätzlich 500 Läufe mit gemischten Tagen der Fixture.
- **Energie:** je 800 simulierte Reihen ohne Effekt, in denen vorher unterschiedlich viele und bevorzugt gute Tage fehlen – mit der
  Grenze „nicht vergleichbar“ höchstens 10 % Fehlalarme. Der Test verlangt auch, dass es ohne die Grenze über 30 % wären: Fällt das
  weg, ist sie nicht mehr nötig.
- **Null-Fall der Fixture:** Cromoglicinsäure ab 22.09.2026 ohne eingebauten Effekt – mit 0 und 28 Tagen Anlaufzeit
  „kein klarer Unterschied“, der Regression-zur-Mitte-Hinweis greift. 14 Tage Anlaufzeit werden bewusst nicht
  geprüft: Das Nachher-Fenster sind zufällig die besten 4 Wochen der Testdaten.
- **Eingebauter Effekt:** 80 % der Symptom-Tags ab dem Start (per ID-Hash) entfernt → „weniger“.
- **Regression zur Mitte:** Startet die Therapie direkt nach dem schlechtesten Monat, erkennt der Hinweis mindestens
  70 % der Schein-Besserungen.

Hinweis zur Laufzeit: Die Kalibrierungen laufen in wenigen Sekunden; beide Null-Kalibrierungen der Auslöser-Analyse
zusammen in etwa 13 Sekunden.

## Web

- **Vitest** (`web/src/lib/lib.test.ts`, `challenges.test.ts`, `labs.test.ts`, `attachments.test.ts`, `vitals.test.ts`,
  `reports.test.ts`, `profile.test.ts`, `qr.test.ts`, `live.test.ts`, `standing.test.ts`, `evening.test.ts`, `trials.test.ts`):
  Statistik-Helfer, Datumslogik (Nacht nach Mitternacht), Farbskalen, Symptom-Schwere-Zyklus, Symptomlast,
  Analyse-Formatierung; Austest-Vorlagen, Stufen-Validierung wie auf dem Server, Urteil → Verträglichkeit (nie bei
  „unklar“), Aktualisierungs-Body; Laborwerte wie getippt („< 1,0“, „negativ“), Referenz als Text plus Grenzen,
  Markierung wie auf dem Server, Formel der Tryptase-Regel; Vorschau-Strategie je Dateityp, Upload-Pfad, Fehler eines
  Proxys (413) als `file_too_large`; Vitals-Formatierung, Hauptlage, Messplan, Uhr des geführten Tests (Sprünge nach
  Bildschirmsperre, ein Ton, kein Ton beim Phasenwechsel), Entwurf (Version, kaputte Daten, werfender Speicher,
  Fortsetzen nur in der Zeit), Wake Lock nur im sicheren Kontext; Zeitraum-Voreinstellungen, Druckauftrag (unbekannte
  Abschnitte, kaputte Daten, werfender Speicher), ganze Einträge mit „+N“; Profil bereinigen, ungespeicherte
  Änderungen, Reihenfolge der Unverträglichkeiten (schwere Arzneimittel/Hilfsstoffe zuerst, Lebensmittel zuletzt, auf
  der Karte nur Arzneimittel/Hilfsstoffe), Übernahme aus dem Katalog ohne Dosis; QR-Code als SVG-Pfad (Läufe dunkler
  Module, Ruhezone), Countdown des Kopplungscodes; Dauermedikation (läuft, aus, geplant, beendet; Plan in Worten; Eintrag für etwas,
  das schon zählt); Abendfrage (wann gefragt wird, was „Ja“ einträgt, wann eine Mahlzeit mit einem Klick gegessen wurde); Versuche (Name,
  Dauer, Ergebnis in Worten, Texte für jede Art);
  Live-Aktualisierung (Tabelle → Queries, unbekannte Tabelle lädt alles neu); **Wortwahl-Test** über die Texte von
  Bericht, Profil, Ausweis und Versuchen (kein „positiv“, „negativ“, „normal“, „unauffällig“, „durch“ bzw. englische
  Entsprechungen). Deutsche Prozentangaben enthalten ein geschütztes
  Leerzeichen (`18 %`).
- **E2E** (`web/e2e/smoke.spec.ts`, Playwright gegen das echte Server-Paket mit Wegwerf-Datenverzeichnis):
  1. Setup, Fixture-Import, Tagebuch (Trinken, Energie, Symptom, Reaktion mit Grad 3)
  2. Reaktionen mit Vorgeschichte, Tabelle, Trends, Lebensmittel
  3. Analyse: Tomate verdächtig, Arzt-Hinweis bei Lachs, Drilldown, Tage, Zusammenhänge
  4. Übersicht, Dunkelmodus
  5. Zweiter Test: Lebensmittel „Hirse“ anlegen → Austest aus dem Katalog-Dialog starten (Vorlage Standard) →
     Stufe 1 per „Mahlzeit erfassen“, „keine Reaktion“ bestätigen → Übersicht zeigt den aktiven Austest →
     „verträglich“ abschließen → Status übernehmen → Lebensmittel-Tabelle zeigt „verträglich“; Sicherheitshinweis
     bei Lachs (Grad-3-Reaktion aus dem ersten Test), Starten erst mit Häkchen; Therapiephase für Cromoglicinsäure
     aus den Vorschlägen übernehmen → Zeitleiste und Vorher/Nachher; Trends mit Phasen und Austest
  6. Dritter Test: Was nur mit Eintrag zählt, steht heute im Tagesverlauf und zählt nach einem Klick von selbst; an der Einnahme pausieren und
     zurücknehmen. Dann die Dauermedikation im Ganzen: einrichten (ohne Uhrzeit geht es nicht; heute steht es sofort da), aus, aus bis zu einem Tag, wieder an, andere Dosis für eine
     Weile, Hinweis auf Geplantes vor dem Ausschalten; im Tagebuch „ausgelassen“ per Klick, Hinweis beim Eintragen von etwas, das
     schon zählt; beenden; eine längst beendete berichtigen, ohne dass sie ihre Einnahmen verliert
  7. Vierter und fünfter Test (Abendfrage): Eine offen gelassene Seite fragt ab 17 Uhr. Dann für gestern: übliche Mahlzeit anlegen (ohne
     Lebensmittel geht es nicht), eine zweite aus einer eingetragenen; „Ja“ trägt nur die fehlende ein; nachträglich „mehr
     Beschwerden“; Eintrag löschen und mit einem Klick wieder eintragen; Spalten in der Tabelle; an alten Tagen fragt nichts; Antwort
     löschen, die Mahlzeiten bleiben
  8. Sechster Test (Versuche): ein neues Lebensmittel im Formular anlegen und heute starten; im Tagebuch „Heute nicht“ und doch, jetzt
     beenden; der nächste geht erst danach, bei Lachs nur mit Bestätigung; ein archiviertes Lebensmittel mit schwerer Reaktion wird gefunden
     statt neu angelegt; ein Mittel weglassen planen und absagen ändert die Dauermedikation nicht; nachgetragener Versuch mit Ergebnis,
     Urteil und Übernahme in den Katalog
  9. Siebter Test: eine andere Dosis im Versuch steht auf der Karte des Medikaments und auf dem Beiblatt zum Notfallausweis, lässt sich
     berichtigen, löschen und ab jetzt beenden; ein regelmäßig genommenes Mittel ist kein neues; ein geplanter Versuch beginnt nach einer
     schweren Reaktion nicht, sagt warum, auch neben einem früheren, und wird abgesagt
  10. Achter Test: Basis-Tryptase per „Befund erfassen“, Akutwert über die Grad-3-Reaktion (Regel erfüllt, 45 min
     nach Beginn), synthetische Fotos (im Browser gemalt) und ein Mini-PDF hochladen, benennen, verknüpfen, ansehen,
     löschen; Tagebuch, Austest, Katalog und Speicher-Karte zeigen die neuen Daten
  11. Neunter Test (Browser-Uhr per `page.clock.install` auf 20.11.2026, 09:00): Messung per Taste 8 → Zeitleiste;
     Stehtest nachtragen (zwei Stehwerte ≥ 30 über dem Ruhewert, kein Abfall) → „entspricht dem Puls-Kriterium“ mit
     Zahlen; geführter Test mit `clock.fastForward` durch die Minuten, Neuladen mitten im Liegen → „Fortsetzen“,
     aufstehen, speichern → „nicht erfüllt … schließt POTS nicht aus“; Liste, Vitals-Seite, Trends, Tabelle. Ton und
     Wake Lock werden nicht geprüft.
  12. Zehnter Test (Browser-Uhr auf 21.11.2026, damit „1 Monat“ die Testdaten trifft): Profil ausfüllen (Diagnose als
     Verdacht, Notfall-Medikament aus dem Katalog ohne Dosis, Plan, schwere Unverträglichkeit, Kontakt) →
     Ausweis-Druckseite: Texte zweisprachig, Kartenbox 85,6 × 54 mm (≈ 323,5 × 204,1 px), `page.pdf` mit
     `preferCSSPageSize` = genau eine A4-Seite; Arztbericht mit „1 Monat“, einem Foto und einem Anliegen →
     Druckseite (wartet auf `data-ready`) mit Verdachtsdiagnose, Grad-3-Reaktion, Tomate „verdächtig“, Tryptase-Regel,
     Stehtest und dekodiertem Foto, PDF mit mehreren A4-Seiten; im Dunkelmodus bleibt das Papier schwarz auf weiß;
     Abmelden löscht den Druckauftrag. Mit `SCREENSHOT_DIR` landen auch beide PDFs dort.
  13. Elfter Test: Einstellungen → Geräte → „Gerät koppeln“: QR-Code und Code sichtbar, Koppeln als „Handy“ (eigener
     Request-Kontext ohne Cookie) → Dialog schließt sich, Gerät in der Liste; Bearer-Abruf 200, Backups 403; ein vom
     Handy gesendetes Getränk erscheint ohne Neuladen im offenen Tagebuch (Server-Sent Events), Wiederholen erzeugt
     keinen zweiten Eintrag; „Trennen“ → 401 `device_revoked`
  14. Zwölfter Test: Session übersteht ein Neuladen

  Screenshots mit `SCREENSHOT_DIR=<pfad>`; die Bilder in `docs/screenshots/` stammen aus diesem Lauf, also nur
  synthetische Daten.

## CI

`.github/workflows/ci.yml`:
- **„Tests (server, web, e2e)“:** alle oben genannten, `core` eingeschlossen.
- **„Docker image“:** Container-Smoke-Test (`/healthz`, `/api/info`, SPA, Besitz von `/data`, Upload eines
  synthetischen PNG und Abruf des Vorschaubilds). Auf `main` zusätzlich Multi-Arch-Push, Tag und Release.
- Nicht automatisch prüfbar: ob ein PDF im PDF-Betrachter des Browsers öffnet (headless Chromium lädt es herunter),
  und wie Firefox, Safari oder ein echter Drucker Bericht und Karte ausgeben (`page.pdf` gibt es nur in Chromium);
  das Kartenmaß auf Papier prüft man mit der 50-mm-Linie.

## Regeln

- Neue Funktion → Server-Test (fachlich) und, wenn sie sichtbar ist, ein Schritt im E2E-Test.
- DTO oder Endpunkt geändert → TS-Typen und OpenAPI neu erzeugen.
- Neuer Endpunkt → Beschreibung in `core/…/Endpoints.kt`, Route über `serve(endpoint)` (sonst schlägt `OpenApiTest` fehl).
- Analyse-Methode geändert → Null-Kalibrierung und Fixture-Erwartungen müssen weiter halten; Abweichungen in
  [analysis.md](analysis.md) und ADR dokumentieren.
- Keine echten Daten in Tests, Fixtures oder Screenshots.
- Ein Test, der einen Wert zurückgibt, würde von JUnit stillschweigend übersprungen; `core` und `server` brechen in dem
  Fall ab (`junit.platform.discovery.issue.severity.critical=WARNING`). So fiel ein Austest-Test auf, der nie lief.
