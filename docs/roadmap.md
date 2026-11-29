# Roadmap und Produktplan

Stand: 29.11.2026. Lebendes Dokument – bei jeder Phase mit aktualisieren. Begründungen zu Grundsatzentscheidungen
stehen in den [ADRs](adr/README.md), Methodik der Analyse in [analysis.md](analysis.md), KI-Konzept in [ai.md](ai.md).

## Ziel

Ein selbst gehostetes Werkzeug für eine Person mit MCAS, um herauszufinden, **was geht und was nicht**. Der
Kernkreislauf:

**Erfassen → Verdacht (Analyse) → gezielt Austesten → Status im Lebensmittel-/Trigger-Katalog**

Korrelationen allein sind bei MCAS verrauscht (verzögerte Reaktionen, sich summierende Belastungen, gemeinsam
gegessene Lebensmittel). Die Analyse liefert deshalb Kandidaten mit ehrlicher Evidenz; bestätigt oder verworfen wird
über strukturierte Austests. Den Verträglichkeits-Status setzt immer der Mensch.

## Rahmen-Entscheidungen des Nutzers

| Thema | Entscheidung | Wann | Details |
|---|---|---|---|
| Betrieb | 1 Container + SQLite, ein `/data`-Volume | 26.11.2026 | [ADR 0001](adr/0001-single-container-sqlite.md) |
| Nutzer | Single-User, ein Konto | 26.11.2026 | [ADR 0001](adr/0001-single-container-sqlite.md) |
| Stack | Backend Kotlin/Ktor, Frontend React + TypeScript | 26.11.2026 | [ADR 0005](adr/0005-web-stack.md) |
| Module | **gewählt:** Labor, Dokumente & Fotos, Vitals/POTS · **bewusst nicht:** Wetter/Pollen, Zyklus | 26.11.2026 | – |
| Reihenfolge | Phase 2 vor dem Homelab-Checkpoint | 26.11.2026 | – |
| Mobiler Client | native Android-App im eigenen Repo `kaleb233/mcas-app-android`, neu entworfen allein aus Server, REST-API, Doku und Web-App; Betriebsart eigenständig (eigene SQLite-Datenbank) oder mit Server, gewählt bei der Einrichtung | 29.11.2026 | Phase 3 unten |
| KI | optional, eigener OpenAI-kompatibler Endpunkt (Cloud oder lokal) | 26.11.2026 | [ADR 0010](adr/0010-optional-ai.md) |
| Öffentlich | Repo und Image public, AGPL-3.0-only | 28.11.2026 | [ADR 0011](adr/0011-public-agpl.md) |
| Betrieb im Homelab | macht der Nutzer selbst, gehört nicht zum Projekt | 28.11.2026 | – |
| Histamin-Listen | keine gebündelte SIGHI-Liste (Lizenz); eigene Listen später per CSV-Import | 26.11.2026 | – |
| Austest-Sicherheit | Bestätigung statt Sperre: Starten nach schweren Reaktionen nur mit ausdrücklicher, frischer Bestätigung „mit Arzt besprochen, unter Aufsicht“ | 28.11.2026 | [ADR 0012](adr/0012-challenges-therapy-phases.md) |
| Austest-Vorlagen | feste Vorlagen als Startpunkt, Stufen pro Test frei änderbar, keine gespeicherten eigenen Vorlagen | 28.11.2026 | [ADR 0012](adr/0012-challenges-therapy-phases.md) |
| Therapiephasen | Vorschläge aus der Einnahme-Historie, Übernahme per Klick | 28.11.2026 | [ADR 0012](adr/0012-challenges-therapy-phases.md) |
| „Kritisch“ | bleibt: Grad ≥ 3 oder jedes Atemwegs-/Kreislauf-Symptom (Analyse und Austest) | 28.11.2026 | [ADR 0008](adr/0008-safety-rules.md) |
| Abbruch-Empfehlung | jede Reaktion ab Schwere 2 im Stufenfenster; Zufallsrate wird angezeigt | 28.11.2026 | [ADR 0012](adr/0012-challenges-therapy-phases.md) |
| Vorher/Nachher | 4 Wochen je Seite (geringe Trennschärfe bewusst in Kauf genommen) | 28.11.2026 | [analysis.md](analysis.md#therapiephasen-vorhernachher) |
| Labor-Einheiten | wie im Befund gespeichert; gleichbedeutende Schreibweisen und Vorsätze nur für Diagramm und Tryptase-Regel umgerechnet, molar nie | 29.11.2026 | [ADR 0013](adr/0013-labs-files.md) |
| Dateien & Backups | Backups bleiben Datenbank-Kopien; Dateien ungeschützt (Löschen entfernt sie sofort), Schutz über das Sichern von `/data` | 29.11.2026 | [ADR 0013](adr/0013-labs-files.md) |
| Dateigröße | 25 MB je Datei (`MCAS_MAX_FILE_MB`) | 29.11.2026 | [ADR 0013](adr/0013-labs-files.md) |
| Vorschaubilder | serverseitig (ImageIO), abgeleitete Daten ohne Backup | 29.11.2026 | [ADR 0013](adr/0013-labs-files.md) |
| Stehtest-Protokolle | beide: NASA-Lean (angelehnt) und Schellong (frei stehend), gleiche Auswertung | 29.11.2026 | [ADR 0014](adr/0014-vitals-stand-test.md) |
| Stehtest-Erfassung | geführt (Countdown, Ton, Werte je Minute) und nachtragen (gleiche Tabelle ohne Uhr) | 29.11.2026 | [ADR 0014](adr/0014-vitals-stand-test.md) |
| Messgeräte | Pulsoximeter + Blutdruckgerät → Messplan: liegend Puls 8–10, RR 8 und 10; stehend Puls jede Minute, RR 1/3/5/10 | 29.11.2026 | [analysis.md](analysis.md#vitals-ruhewerte-und-stehtest) |
| Vitals in der Analyse | Trends, Tabelle und Zusammenhänge; nicht in Auslöser- und Tage-Analyse | 29.11.2026 | [ADR 0014](adr/0014-vitals-stand-test.md) |
| Arztbericht | Druckseite im Browser („Drucken“ bzw. „Als PDF speichern“), kein PDF aus dem Server | 29.11.2026 | [ADR 0015](adr/0015-doctor-report-emergency-card.md) |
| Auslöser im Bericht | „verdächtig“ und „beobachten“ (eigene, nachrangige Tabelle mit Zufallsrate) | 29.11.2026 | [ADR 0015](adr/0015-doctor-report-emergency-card.md) |
| Notfallausweis | Scheckkarte + A6-Beiblatt auf einem A4-Blatt, Überschriften Deutsch/Englisch | 29.11.2026 | [ADR 0015](adr/0015-doctor-report-emergency-card.md) |

## Stand

| Phase | Inhalt | Status |
|---|---|---|
| 0 | Fundament: Container, Login, Backups, CI mit Multi-Arch-Image | ✓ [#1](https://github.com/kaleb233/mcas-backend/pull/1) |
| 1 | Import/Export mit 3-Wege-Abgleich, Tagebuch, Tabelle, Trends, Kataloge | ✓ [#1](https://github.com/kaleb233/mcas-backend/pull/1) |
| 2a | Symptome & Reaktionen, Vorgeschichte, Notfall-Labor-Checkliste | ✓ [#2](https://github.com/kaleb233/mcas-backend/pull/2) |
| 2b | Analyse (Auslöser, Tage, Zusammenhänge), Übersicht, Lebensmittel-Statistik | ✓ [#3](https://github.com/kaleb233/mcas-backend/pull/3) |
| – | Öffentlich unter AGPL-3.0, Installation ohne Login | ✓ [#4](https://github.com/kaleb233/mcas-backend/pull/4) |
| – | Import-Modus „Nur ergänzen“ für umgewandelte Altdaten | ✓ [#5](https://github.com/kaleb233/mcas-backend/pull/5) |
| Checkpoint | Homelab-Deploy und Import der echten Daten – läuft, kein offenes Feedback | ✓ 28.11.2026 |
| 4a | Austesten & Therapiephasen | ✓ [#7](https://github.com/kaleb233/mcas-backend/pull/7) |
| 4b | Labor, Dokumente & Fotos | ✓ [#8](https://github.com/kaleb233/mcas-backend/pull/8) |
| 4c | Vitals & Stehtest (POTS) | ✓ [#9](https://github.com/kaleb233/mcas-backend/pull/9) |
| 4d | Arztbericht & Notfallausweis | ✓ [#10](https://github.com/kaleb233/mcas-backend/pull/10) |
| **3** | **Neuer mobiler Client** (native Android-App) | **nächster Schritt** |
| 2c | KI-Auswertung (optional) | geplant, [ai.md](ai.md) |
| 5 | Ausbau | später |

## Erledigt: Phase 4a – Austesten und Therapiephasen ([#7](https://github.com/kaleb233/mcas-backend/pull/7))

Begründungen in [ADR 0012](adr/0012-challenges-therapy-phases.md), Methodik in
[analysis.md](analysis.md#therapiephasen-vorhernachher).

- **Austesten** (`/challenges`, Tabelle `food_challenges`): Assistent (Kandidaten der Analyse oder beliebiges
  Lebensmittel → Vorlage mit frei änderbaren Stufen → Vorbedingungen und Sicherheit), Stufen mit Mahlzeit-Verknüpfung
  (auch nach Re-Import), Vorschlag aus Reaktionen im Fenster, Zufallsrate, Störfaktoren, Abbruch-Empfehlung,
  Urteilsvorschlag; Urteil und Verträglichkeit setzt nur der Mensch („Als Status übernehmen“).
- **Therapiephasen** (Medikamente → „Therapiephasen“, Tabelle `medication_schedules`): Zeitleiste, Einnahmetreue,
  Dosiswechsel, Vorschläge aus den Einnahmen, Vorher/Nachher mit kalibriertem Bereich und ehrlichen Hinweisen;
  Phasen liefern die Blockgrenzen der Analyse.
- **Abweichungen von der Skizze:** t-Intervall mit Korrelations-Korrektur statt Perzentil-Bootstrap (14–25 %
  Fehlalarme), Routinetage statt beobachteter Tage, Urteil ohne „abgebrochen“ (ist ein Status), „im Austest“
  abgeleitet statt als Verträglichkeit gespeichert, zusätzliche Felder `rampUpDays`, `steps[].time`,
  `safetyConfirmedAt`, Sicherheitsfenster 72 h (Grad ≥ 3) bzw. 24 h (Atemwege/Kreislauf), Phasenwechsel in den
  Trends als Linien, höchstens ein aktiver Austest.
- **Ausblick:** ein echter N-of-1-Nachweis (An/Aus/An mit Ärztin/Arzt), eigene Austest-Vorlagen, Erinnerungen an
  Stufen (Phase 5).

## Erledigt: Phase 4b – Labor, Dokumente und Fotos ([#8](https://github.com/kaleb233/mcas-backend/pull/8))

Begründungen in [ADR 0013](adr/0013-labs-files.md), Rechenregeln in
[analysis.md](analysis.md#labor-einheiten-und-tryptase-regel).

- **Laborwerte** (`/labs`, Tabellen `lab_tests`, `lab_results`): Katalog mit 15 mitgelieferten Tests (Seeds wie bei
  den Symptomen), Werte genau wie im Befund (Zahl mit „<“/„>“ oder Text, Einheit, Referenz, Kontext Basis/akut/
  Routine), ganzer Befund in einem Rutsch, Verlauf je Test mit Referenzband, Verknüpfung mit Reaktion und Befund-Datei.
- **Tryptase-20 %+2-Regel**: Formel mit Zahlen, nächster Basiswert ohne Reaktion in den 24 h davor, Grenzwerte als
  Intervalle, Abnahmezeitpunkt zur Reaktion; sichtbar auf der Labor-Seite und bei der Reaktion.
- **Dokumente & Fotos** (Tabelle `attachments`, Dateien in `/data/files`): Hochladen per Ziehen, Galerie mit
  Vorschaubildern, Foto-Ansicht, PDFs im neuen Tab, verknüpft mit Tag, Reaktion oder Austest; Speicher-Karte mit
  „Aufräumen“ in den Einstellungen; Gesamtexport mit Dateien.
- **Abweichungen von der Skizze:** `lab_results.attachmentId` statt `attachments.labResultId` (ein Befund, viele
  Werte), keine Referenzbereiche im Katalog (laborabhängig, je Wert), Tryptase-Regel mit „≥“ wie im Konsens, Upload in
  einem Schritt, „Aufräumen“ nur von Hand und mit Rücksicht auf aufbewahrte Backups, `/api/info` nennt das
  Upload-Limit, Reaktionen per Link (`/reactions?episode=`) aufrufbar.
- **Ausblick:** Volltextsuche in PDFs (Phase 5), Laborwerte und ausgewählte Fotos im Arztbericht (4d), Erfassen per
  Foto im mobilen Client (Phase 3).

## Erledigt: Phase 4c – Vitals und Stehtest ([#9](https://github.com/kaleb233/mcas-backend/pull/9))

Begründungen in [ADR 0014](adr/0014-vitals-stand-test.md), Rechenregeln in
[analysis.md](analysis.md#vitals-ruhewerte-und-stehtest).

- **Einzelmessungen** (Tabelle `vital_entries`, Tagebuch-Taste 8): Puls, Blutdruck und SpO2 mit Körperlage; in der
  Zeitleiste („Puls 72 · RR 118/76 · SpO₂ 98 % (sitzend)“) und in der Vorgeschichte einer Reaktion.
- **Ruhewerte:** Median je Tag und Lage ohne Messungen während einer Reaktion; Seite `/vitals` mit Verlauf je Lage
  und Einzelmessungen (während Reaktion rot), Trends „Ruhepuls“ und „Blutdruck“, Tabellen-Spalten, Zusammenhänge
  (Ruhepuls als Ergebnis, systolischer Blutdruck als Merkmal).
- **Stehtest** (Tabelle `stand_tests`): geführt mit Sicherheits-Checkliste, Vorabprüfung, Countdown, Ton je Minute,
  Wake Lock, Beschwerden je Minute, „Abbrechen & hinlegen“ und Entwurf, der ein Neuladen übersteht; oder nachtragen.
  Auswertung als Puls- und Blutdruck-Befund mit Zahlen, Gesamtergebnis in fester Wortwahl („entspricht dem
  Puls-Kriterium“, nie Diagnose), Hinweise, Rahmenbedingungen aus dem Tagebuch, Diagramme über die Minuten.
- **Abweichungen von der Skizze:** Messwerte des Stehtests als JSON-Dokument statt `vital_entries.standTestId`;
  Beschwerden als feste Codes statt Symptom-Einträge (sonst wären sie Reaktionen); zwei Befunde statt eines Urteils,
  „entspricht“ nur mit gemessenem Blutdruck und erst ab zwei Messungen ≥ 30 (CMAJ 2022), abgebrochene Tests nie
  „nicht erfüllt“; zusätzlich das Gesamtergebnis „nicht eindeutig“ und der Hinweis auf eine kurze Ruhephase;
  Zusammenhänge zählen Reihen erst nach dem Trend-Abzug; die zwei geplanten Server-Commits sind einer, weil Migration,
  DTOs und Lese-Sichten beide Tabellen gemeinsam betreffen.
- **Ausblick:** Stehtests im Arztbericht (4d), Puls aus Health Connect (Phase 5), Messerinnerungen (Phase 5).

## Erledigt: Phase 4d – Arztbericht und Notfallausweis ([#10](https://github.com/kaleb233/mcas-backend/pull/10))

Begründungen in [ADR 0015](adr/0015-doctor-report-emergency-card.md).

- **Arztbericht** (Berichte → Arztbericht, `GET /api/reports/doctor`): Zeitraum (1/3/6/12 Monate oder frei),
  Abschnitte per Häkchen, ausgewählte Fotos, „Anliegen und Fragen für den Termin“. Die Druckseite zeigt Kopf mit
  Profil, Kennzahlen mit Wochen-Diagramm und Ruhewerten, Symptome je Organsystem, Episoden und kritische Reaktionen
  mit Akut-Medikation und Tryptase-Regel, Medikamente und Therapiephasen mit Einnahmetreue, Labor, Auslöser-Hinweise
  („verdächtig“ und nachrangig „beobachten“) mit Austesten, Lebensmittel nach eigener Einstufung, Stehtests und Fotos
  – in der Wortwahl der App, als A4 zum Drucken oder „Als PDF speichern“.
- **Notfallausweis** (Berichte → Notfallausweis, Tabelle `profile`): Profil mit Diagnosen (gesichert/Verdacht),
  Notfallmedikation, Notfallplan, Unverträglichkeiten, Narkose-Hinweisen, Kontakten und Ärztinnen/Ärzten, alles selbst
  eingetragen; Live-Vorschau. Druck auf einem A4-Blatt: Scheckkarte 85,6 × 54 mm (vorne/hinten, nur ganze Einträge,
  sonst „+N → Beiblatt“) und A6-Beiblatt mit allem, Überschriften Deutsch/Englisch, 50-mm-Prüflinie.
- **Abweichungen vom Plan:**
  - Das Profil liegt unter Berichte → Notfallausweis statt unter Einstellungen (es dient vor allem dem Ausweis, die
    Vorschau steht daneben).
  - Kein Vorher/Nachher im Bericht.
  - Listen-Grenzen je Art statt „je Liste ≤ 20“: Unverträglichkeiten bis 50 (Hilfsstoff-Listen sind lang), Diagnosen
    bis 20, Notfallmedikation, Kontakte und Ärztinnen/Ärzte je bis 10.
  - Die ComingSoon-Seite entfällt, weil nichts mehr „bald“ kommt.
  - Der Abschnitt „Stehtests“ zeigt nur Stehtests; die Ruhewerte stehen im Überblick.
  - Die Karte zeigt auch für Kontakte und Ärztinnen/Ärzte „+N“, nicht nur für Diagnosen, Medikamente und
    Unverträglichkeiten.
  - Tags aus der App stehen in der Symptom-Tabelle ohne Schwere („–“), weil sie keine tragen.
- **Ausblick:** Bericht aus der KI-Auswertung erklären lassen (2c), Notfallausweis offline im mobilen Client (3),
  Vorlagen je Anlass (Allergologie, Hausarzt, Notaufnahme), falls Häkchen nicht reichen.

## Nächster Schritt: Phase 3 – Neuer mobiler Client

**Warum jetzt:** Alle Module aus Phase 4 sind fertig. Einziger Client dieses Servers ist bisher die Web-App, und die
ist für den Desktop gebaut. Symptome, Reaktionen und Messungen entstehen aber unterwegs; dafür fehlt ein mobiler
Client – eigenständig oder direkt mit diesem Server verbunden.

**Entschieden (29.11.2026):**
- Eine **native Android-App** im eigenen Repo `kaleb233/mcas-app-android`.
- **Zwei Betriebsarten, gewählt bei der Einrichtung:**
  - *Eigenständig:* eigene SQLite-Datenbank auf dem Handy, kein Server nötig.
  - *Mit Server:* Client dieses Servers mit Abgleich.
- Sie wird neu entworfen, allein aus diesem Server, seiner REST-API und Doku sowie der Web-App. Die Web-App ist die
  fachliche Referenz fürs Erfassen: Eintragsarten, Formulare, Validierung, API-Hooks.
- Im Modus mit Server ist der Vertrag die REST-API (DTOs), nicht das Datenbankschema des Servers.
- Gearbeitet wird nur in `mcas-backend` und `mcas-app-android`; keine weiteren Repos einbinden.

**Server-Teil** (Mindestumfang, für den Modus mit Server):
- Geräte-Token: gehasht, widerrufbar, Koppeln per QR-Code
- OpenAPI-Dokumentation
- Writes, die eine Offline-Warteschlange vertragen: vom Client erzeugte UUIDs, idempotente Wiederholungen, `baseRev`
  und feldweiser Merge mit dem vorhandenen `ThreeWayMerge`. Tagesprotokolle tragen die deterministische ID aus
  `Ids.dailyLogId`; gelöscht wird nur per Tombstone ([ADR 0004](adr/0004-tombstones-changelog-baserev.md)).
- optional Live-Aktualisierung per SSE

**Vorgehen:**
1. Planen.
2. Offene Entscheidungen mit dem Nutzer klären, jeweils mit Empfehlung zuerst.
3. Plan zur Freigabe vorlegen.
4. Umsetzen mit Tests.

Phase 3 ist groß: Schneide sie in Teilphasen, z. B. 3a Server-Grundlagen für Clients in `mcas-backend` und 3b Client
in `mcas-app-android`, je Teilphase ein PR. In der Cloud-Session ist kein Android-SDK vorinstalliert: Die APK baut die
CI des Client-Repos, und der Nutzer testet sie auf dem Handy.

### Offene Entscheidungen für die Planung

Jeweils mit Empfehlung und Aufwand:
- **Betriebsarten:**
  - Eine lokale Datenbank in beiden Modi und der Abgleich als zuschaltbare Schicht?
  - Später wechseln (eigenständig → mit Server, eventuell zurück)? Damit ein Wechsel ein Abgleich bleibt und keine
    Umwandlung wird, gelten die Identitätsregeln des Servers von Anfang an auch eigenständig: vom Client erzeugte
    UUIDs, Tagesprotokolle per `Ids.dailyLogId`, Seeds mit denselben UUIDv5.
  - Was kann der eigenständige Modus? Die Auswertung (Auslöser, Tage, Zusammenhänge, Bericht) läuft heute nur auf dem
    Server. Sie auf dem Handy nachzubauen hieße, Methodik und Null-Kalibrierung doppelt zu pflegen.
  - Datensicherung im eigenständigen Modus (Export, Backup-Datei), damit ein verlorenes Handy keine Daten kostet.
- **Umfang der ersten Version:** welche Eintragsarten, nur Erfassen oder auch Ansehen, Notfallausweis offline?
- **Geräte koppeln:** Ablauf, Gültigkeit, Widerruf.
- **Verbindung:** Die Server-Adresse ist frei einzutragen. Android blockiert Klartext-HTTP standardmäßig: HTTPS
  voraussetzen oder HTTP (z. B. im VPN) ausdrücklich erlauben?
- **App-ID (Paketname):** legt der Nutzer fest.
- **Build und Release:** Signier-Schlüssel nur als CI-Secret, Vorschau-APK je Branch, Release erst nach Test durch
  den Nutzer?
- **Technik im Client:** Architektur, lokale Datenhaltung, Hintergrund-Sync und Gestaltung, jeweils mit Begründung.

### Verbindlich (Server und Client)

- Sicherheitsregeln aus [ADR 0008](adr/0008-safety-rules.md) und 0012–0015:
  - nie automatisch einen Verträglichkeits-Status setzen
  - keine Diagnosen oder Dosen vorschlagen
  - nach schweren Reaktionen „mit Arzt besprechen“
  - keine Wörter wie „positiv“, „negativ“, „normal“, „unauffällig“ oder „durch“
- Die Null-Kalibrierung in `AnalysisTest` muss weiter bestehen.
- Texte immer auf Deutsch und Englisch; nach DTO-Änderungen die TS-Typen neu erzeugen.
- Keine echten Daten, Schlüssel oder Tokens in Tests, Screenshots oder Commits (`mcas-backend` ist öffentlich).
- Abweichungen vom freigegebenen Plan in PR und Doku benennen.

## Danach

### Phase 2c – KI-Auswertung (optional)

Eigener OpenAI-kompatibler Endpunkt; Stufe 1 erklären, Stufe 2 Vorschläge, Stufe 3 Chat und Entwürfe (zusammen mit
Phase 4). Opt-in, datensparsam, die KI rechnet und schreibt nie selbst. Vollständig in [ai.md](ai.md).

### Phase 5 – Ausbau

Health Connect (Puls, Schlaf, Schritte, Gewicht), Erinnerungen (Medikamente, Austest-Stufen), Duplikate im
Lebensmittel-Katalog zusammenführen, multivariates Modell („Fass-Modell“, experimentell), Volltextsuche in PDFs,
Notfallausweis offline im mobilen Client (falls nicht schon in Phase 3).

## Geplante Tabellen (Gesamtbild)

| Tabelle | Phase | Inhalt |
|---|---|---|
| `food_challenges`, `medication_schedules` | 4a ✓ | siehe oben, [ADR 0012](adr/0012-challenges-therapy-phases.md) |
| `lab_tests` / `lab_results` | 4b ✓ | Katalog (seedKey, Art, Material, Vorbelegung der Einheit) / Wert, Vergleichszeichen oder Text, Einheit und Referenz wie im Befund, Kontext BASELINE/ACUTE/ROUTINE, episodeId?, attachmentId? |
| `attachments` | 4b ✓ | kind PHOTO/DOCUMENT, mime, sizeBytes, sha256, fileName, title?, docType?, date, timestamp?, episodeId?, challengeId?, comment – Inhalt in `/data/files` |
| `vital_entries` / `stand_tests` | 4c ✓ | date, timestamp, position SUPINE/SITTING/STANDING, heartRate?, systolic?, diastolic?, spo2?, comment / date, startTime, protocol NASA_LEAN/SCHELLONG, mode GUIDED/MANUAL, status COMPLETED/ABORTED, abortedAtMinute?, abortReason?, readings (JSON), comment |
| `profile` | 4d ✓ | genau eine Zeile (feste ID): name?, birthDate?, bloodType?, diagnoses, intolerances, emergencyMeds, contacts, doctors (JSON-Dokumente), emergencyPlan?, emergencyPlanAuthor?, emergencyPlanDate?, anesthesiaNotes?, notes? |
| `devices`, `pairing_codes`, `api_tokens` | 3 | nur Server |
| KI-Profile | 2c | nur Server, API-Key verschlüsselt |

## Navigation (Ist und geplant)

- **Erfassen:** Tagebuch ✓ · Tabelle ✓ · Reaktionen ✓
- **Auswerten:** Übersicht ✓ · Trends ✓ · Analyse ✓ · Austesten ✓ · Berichte ✓ (Arztbericht, Notfallausweis mit Profil)
- **Daten:** Lebensmittel ✓ · Medikamente ✓ (mit Therapiephasen ✓) · Labor & Dokumente ✓ · Vitals ✓
- **Einstellungen** ✓ (+ Geräte 3, KI-Profile 2c)

## Bekannte Grenzen und Tech-Debt

- **Nacht-Normalisierung:** Der alte Datumsfehler der App wird nur erkannt, wenn der Eintrag bis etwa 2 h nach dem
  Aufwachen erfasst wurde (Abstand 22–26 h zwischen gespeicherter Aufwachzeit und `createdAt`).
- **Symptom-Tags der App** tragen nur die Erfassungszeit; Latenzen auf ihrer Basis sind ungenau, nachgetragene Tags
  zählen nur pro Tag.
- **Wenig Daten:** Expositionen in kleinen Zellen (vor allem „kurz nach einer Reaktion“, Abendessen) bleiben
  „nicht beurteilbar“, bis genug Vergleichsmahlzeiten vorhanden sind.
- **„beobachten“** ist nicht familienweise abgesichert; die Oberfläche zeigt deshalb, wie viele Kandidaten zufällig
  dort landen würden.
- **Bundle-Größe:** ECharts-Chunk ~640 kB, Haupt-Chunk ~1,2 MB – Code-Splitting bei Gelegenheit.
- **Analyse-Cache:** pro Parameter und Datenstand, 10 Minuten; die erste Rechnung nach einer Änderung dauert bei langen
  Zeiträumen spürbar.
- **Client-Writes:** `merge/ThreeWayMerge` dient heute nur dem Import; feldweiser Merge für Client-Writes kommt mit
  Phase 3.
- **Fixture-Nächte** liegen auf dem Datum des Morgens (anders als die echte App, die das Abend-Datum speichert).
- **Vorher/Nachher** mit 4 Wochen je Seite erkennt nur große Änderungen (Halbierung der Reaktionen in ~9–17 %);
  längere Fenster wären trennschärfer, aber anfälliger für andere Änderungen.
- **Austest-Fenster** von 72 h enthalten bei häufigen Reaktionen fast immer zufällig eine Reaktion (Testdaten ~78 %);
  die Zufallsrate steht deshalb an jeder Stufe.
- **Therapie-Bericht** ist wie die Analyse 10 Minuten gecacht; ein neuer Austest erscheint dort als Störfaktor erst
  danach.
- **Phasen-Vorschläge** erkennen nur regelmäßige Einnahmen (≥ 14 Tage, Lücken ≤ 7 Tage); Dosiswechsel innerhalb
  eines Regimes werden nicht vorgeschlagen.
- **Dateien** sind nicht in den Backups: Wer nur die Backups aufhebt, verliert Fotos und Dokumente bei einem
  Plattenausfall; ein älteres Backup zeigt inzwischen gelöschte Dateien als „nicht mehr vorhanden“.
- **Vorschaubilder** gibt es nur für JPEG und PNG (WebP zeigt der Browser verkleinert, HEIC lässt sich nur
  herunterladen, PDFs zeigen ein Symbol). Ob ein PDF im Browser-Betrachter öffnet, prüft die CI nicht.
- **Tryptase-Regel** nur für den mitgelieferten Test „Tryptase“ und für Einheiten der Art Masse/Volumen; ohne
  Abnahmezeit und verknüpfte Reaktion bleibt der Zeitpunkt unbewertet.
- **Stehtest** mit Schwellen für Erwachsene (Jugendliche nur als Hinweis); ersetzt keine Kipptisch-Untersuchung.
  Ohne Wake Lock (HTTP) kann der Bildschirm sperren – die Uhr stimmt danach wieder, der Ton kommt aber erst beim
  Zurückkehren (Browser drosseln Hintergrund-Tabs). Der Entwurf eines geführten Tests liegt nur im Browser, in dem er
  lief.
- **Ruhewerte** erkennen Messungen während einer Reaktion nur über die Zeit; ein Symptom ohne Dauer gilt 1 h. Trends,
  Tabelle und Zusammenhänge zeigen nur die Hauptlage; wer selten misst (unter etwa 7 Messtagen in 4 Wochen), bekommt
  keine Zusammenhänge zum Ruhepuls.

- **Druck** hängt vom Browser ab: Kopf- und Fußzeilen und „An Seite anpassen“ stellt man im Druckdialog ab;
  Seitenumbrüche und wiederholte Tabellenköpfe können je Browser abweichen. Die CI prüft nur Chromium.
- **Kartenmaß** stimmt nur bei 100 % Druckgröße; die 50-mm-Linie auf dem Blatt dient zum Nachmessen. Sehr lange
  Einträge passen trotz „+N“ nicht auf die Karte – die Seite warnt dann.
- **Auslöser-Hinweise im Bericht** stammen aus dem Analysezeitraum (bis 2 Jahre), nicht aus dem Berichtszeitraum, und
  können sich für einen vergangenen Bericht mit neuen Daten ändern.
- **Fotos im Bericht** nur als JPEG/PNG (die Vorschaubilder); WebP und HEIC fehlen in der Auswahl.

## Bewusst nicht geplant

- Wetter/Pollen und Zyklus (Entscheidung des Nutzers).
- Diagnosen, Dosis- oder Therapieempfehlungen, automatisch gesetzter Verträglichkeits-Status, „schützend“-Listen.
- Mehrbenutzerbetrieb oder ein vom Projekt betriebener Cloud-Dienst.
