# Roadmap und Produktplan

Stand: 25.12.2026 (Phase 3f). Lebendes Dokument – bei jeder Phase mit aktualisieren. Begründungen zu Grundsatzentscheidungen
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
| Mobiler Client | native Android-App (Kotlin, Compose) im eigenen, öffentlichen Repo `kaleb233/mcas-app-android`, App-ID `io.github.kaleb233.mcas`, AGPL-3.0-only | 29.11.2026 | [ADR 0016](adr/0016-mobile-client.md) |
| Modi des Clients | Client (nur API) · Standalone (eigene SQLite) · Standalone + Sync; Wahl bei der Einrichtung, Wechsel in beide Richtungen; zuerst nur Client-Modus, danach Server-Funktionen schrittweise in die App (Standalone v1: Erfassen + Ansehen) | 29.11.2026 | [ADR 0016](adr/0016-mobile-client.md) |
| Logik teilen | Gradle-Modul `core` im Backend, App bindet es per Git-Submodul ein | 29.11.2026 | [ADR 0016](adr/0016-mobile-client.md) |
| Geräte | Koppeln per QR-Code (Einmal-Code, 10 min), Token bis zum Widerruf, keine Admin-Rechte | 29.11.2026 | [ADR 0017](adr/0017-device-pairing.md) |
| Verbindung der App | HTTP und HTTPS frei wählbar, Schalter „Zertifikat nicht prüfen“ für selbst signierte Zertifikate | 29.11.2026 | [ADR 0017](adr/0017-device-pairing.md) |
| Build & Release der App | Vorschau-APK je PR (eigener Schlüssel), signiertes Release bei Merge; Schlüssel nur als CI-Secrets | 29.11.2026 | Phase 3b |
| Gestaltung der App | Design-System aus der Web-App, Freigabe per Screenshots vor allen Funktionen | 29.11.2026 | [ADR 0019](adr/0019-mobile-design.md) |
| Abgleich | Bei Widersprüchen fragt die App immer; abgeglichen wird nur bei geöffneter App; aufs Handy kommt nur, was die App zeigt (kein Labor, keine Austeste, Stehtests, Fotos und Dokumente). Abweichung seit 3f-6: Es hört, wie Austeste ausgingen, denn eine schwere Stufe spricht gegen einen Versuch | 24.12.2026 | [ADR 0022](adr/0022-sync.md) |
| Erfassen | Energie ist die eine tägliche Pflichtangabe, die App erinnert daran; Dauermedikation wie ein Dauerauftrag, eingetragen wird nur, was anders war | 25.12.2026 | [ADR 0023](adr/0023-standing-medication.md), Phase 3f |
| Alles wie immer | Abends eine zweite Frage nach Durst, Nacht und Beschwerden, verglichen mit üblichen Tagen; „Ja“ trägt übliche Mahlzeiten ein; ohne Antwort wird nichts angenommen; ersetzt „heute symptomfrei“ | 25.12.2026 | [ADR 0024](adr/0024-evening-answer-usual-meals.md), Phase 3f |
| Versuche | ein Weg für Lebensmittel, neue Mittel, andere Dosis, Weglassen und Alltag, mehrere Tage am Stück; verglichen mit den Wochen davor und danach, das Urteil setzt der Mensch; der Austest in Stufen bleibt im Web | 25.12.2026 | [ADR 0025](adr/0025-trials.md), Phase 3f |
| App nach 3f | Kurven, Reaktion mit einem Tipp, Auslöser-Hinweise; alles in allen drei Modi, auch ohne Server. Labor, Dokumente, Fotos, Stehtest und Arztbericht bleiben im Web; keine Anbindung von Uhren | 26.12.2026 | Phase 3g |
| KI | optional, eigener OpenAI-kompatibler Endpunkt (Cloud oder lokal) | 26.11.2026 | [ADR 0010](adr/0010-optional-ai.md) |
| Öffentlich | Repo und Image public, AGPL-3.0-only | 28.11.2026 | [ADR 0011](adr/0011-public-agpl.md) |
| Betrieb im Homelab | macht der Nutzer selbst, gehört nicht zum Projekt | 28.11.2026 | – |
| Histamin-Listen | keine gebündelte SIGHI-Liste (Lizenz); eigene Listen später per CSV-Import | 26.11.2026 | – |
| Austest-Sicherheit | Bestätigung statt Sperre: Starten nach schweren Reaktionen nur mit ausdrücklicher, frischer Bestätigung „mit Arzt besprochen, unter Aufsicht“ | 28.11.2026 | [ADR 0012](adr/0012-challenges-therapy-phases.md) |
| Austest-Vorlagen | feste Vorlagen als Startpunkt, Stufen pro Test frei änderbar, keine gespeicherten eigenen Vorlagen | 28.11.2026 | [ADR 0012](adr/0012-challenges-therapy-phases.md) |
| Therapiephasen | Vorschläge aus der Einnahme-Historie, Übernahme per Klick | 28.11.2026 | [ADR 0012](adr/0012-challenges-therapy-phases.md) |
| „Kritisch“ | bleibt: Grad ≥ 3 oder jedes Atemwegs-/Kreislauf-Symptom (Analyse und Austest) | 28.11.2026 | [ADR 0008](adr/0008-safety-rules.md) |
| Abbruch-Empfehlung | jede Reaktion ab Schwere 2 im Stufenfenster; Zufallsrate wird angezeigt | 28.11.2026 | [ADR 0012](adr/0012-challenges-therapy-phases.md) |
| Vorher/Nachher | 4 Wochen je Seite (geringe Trennschärfe bewusst in Kauf genommen) | 28.11.2026 | [analysis.md](analysis.md#dauermedikation-vorhernachher) |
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
| 3a | Server-Grundlagen für Clients: `core`, OpenAPI, Geräte, wiederholungsfeste Writes, Live-Aktualisierung | ✓ [#12](https://github.com/kaleb233/mcas-backend/pull/12) |
| 3b | App: Gerüst, CI, Design-System (Freigabe per Screenshots) | ✓ [kaleb233/mcas-app-android#1](https://github.com/kaleb233/mcas-app-android/pull/1) |
| 3c-0 | Server-Vorbereitung für den Client-Modus: Protokoll in `core`, API-Revision, Verdacht als Verwendung, Arzt-Hinweis je Reaktion | ✓ [#13](https://github.com/kaleb233/mcas-backend/pull/13) |
| 3c | App: Client-Modus v1 – 3c-1 Verbinden und Erfassen, 3c-2 Ansehen und Kataloge | ✓ [kaleb233/mcas-app-android#2](https://github.com/kaleb233/mcas-app-android/pull/2), [#3](https://github.com/kaleb233/mcas-app-android/pull/3) |
| 3d | Standalone – 3d-0 Profilregeln in `core`, 3d-1 Profil in der App, 3d-2 Kern für Standalone ([ADR 0021](adr/0021-standalone-core.md)), 3d-3 Standalone mit Backups | ✓ [#15](https://github.com/kaleb233/mcas-backend/pull/15), [#16](https://github.com/kaleb233/mcas-backend/pull/16), [kaleb233/mcas-app-android#4](https://github.com/kaleb233/mcas-app-android/pull/4), [#5](https://github.com/kaleb233/mcas-app-android/pull/5) |
| **3e** | **Abgleich** ([ADR 0022](adr/0022-sync.md)) – 3e-1 Server und `core`, 3e-2 App: Abgleich mit Daten vom Server, 3e-3 App: Standalone-Daten mitnehmen | ✓ 3e-1 [#18](https://github.com/kaleb233/mcas-backend/pull/18), 3e-2 [kaleb233/mcas-app-android#8](https://github.com/kaleb233/mcas-app-android/pull/8), 3e-3 [#23](https://github.com/kaleb233/mcas-backend/pull/23) und [kaleb233/mcas-app-android#13](https://github.com/kaleb233/mcas-app-android/pull/13) |
| **3f** | **Einfacher erfassen** ([ADR 0023](adr/0023-standing-medication.md)) – 3f-1 App: Energie jeden Tag, 3f-2 Dauermedikation in Server und Web, 3f-3 Dauermedikation in der App, 3f-4 „Alles wie immer“ in Server und Web ([ADR 0024](adr/0024-evening-answer-usual-meals.md)), 3f-5 in der App, 3f-6 Versuche in Server und Web ([ADR 0025](adr/0025-trials.md)), 3f-7 in der App | 3f-1 ✓ [kaleb233/mcas-app-android#9](https://github.com/kaleb233/mcas-app-android/pull/9), 3f-2 ✓ [#19](https://github.com/kaleb233/mcas-backend/pull/19), 3f-3 ✓ [kaleb233/mcas-app-android#10](https://github.com/kaleb233/mcas-app-android/pull/10), 3f-4 ✓ [#21](https://github.com/kaleb233/mcas-backend/pull/21), 3f-5 ✓ [kaleb233/mcas-app-android#11](https://github.com/kaleb233/mcas-app-android/pull/11), 3f-6 ✓ [#22](https://github.com/kaleb233/mcas-backend/pull/22), 3f-7 ✓ [kaleb233/mcas-app-android#12](https://github.com/kaleb233/mcas-app-android/pull/12) |
| **3g** | **Sehen, was war, und festhalten, wann es losgeht** – 3g-1 App: Kurven im Verlauf, 3g-2 App: Reaktion mit einem Tipp ([ADR 0027](adr/0027-one-tap-reaction.md)), 3g-3 Auslöser-Analyse in `core` ([ADR 0026](adr/0026-analysis-in-core.md)), 3g-4 App: was auffällt | 3g-1 ✓ [kaleb233/mcas-app-android#14](https://github.com/kaleb233/mcas-app-android/pull/14), 3g-2 [kaleb233/mcas-app-android#15](https://github.com/kaleb233/mcas-app-android/pull/15), 3g-3 ✓ [#24](https://github.com/kaleb233/mcas-backend/pull/24), dann 3g-4 |
| 3h ff. | Weitere Funktionen in der App | nach Bedarf |
| 2c | KI-Auswertung (optional) | geplant, [ai.md](ai.md) |
| 5 | Ausbau | später |

## Erledigt: Phase 4a – Austesten und Therapiephasen ([#7](https://github.com/kaleb233/mcas-backend/pull/7))

Begründungen in [ADR 0012](adr/0012-challenges-therapy-phases.md), Methodik in
[analysis.md](analysis.md#dauermedikation-vorhernachher).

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

## Phase 3 – Neuer mobiler Client

**Warum jetzt:** Alle Module aus Phase 4 sind fertig. Einziger Client dieses Servers ist bisher die Web-App, und die
ist für den Desktop gebaut. Symptome, Reaktionen und Messungen entstehen aber unterwegs.

**Entschieden (29.11.2026, Details in der Tabelle oben und in ADR 0016–0019):** native Android-App im Repo
`kaleb233/mcas-app-android` mit drei Modi; zuerst nur der Client-Modus, danach wandern Server-Funktionen Schritt für
Schritt über das gemeinsame Modul `core` in die App. Vertrag ist die REST-API (DTOs), nie das Datenbankschema.

**Teilphasen** – je Teilphase und Repo ein PR, der Nutzer merged:

| Teilphase | Repo | Inhalt |
|---|---|---|
| 3a ✓ | `mcas-backend` | `core`, OpenAPI, Geräte koppeln, wiederholungsfeste Writes, Live-Aktualisierung, Doku |
| 3b ✓ | `mcas-app-android` | Gerüst, CI (Vorschau-APK, Release), Design-System, Muster-Ansichten, Screenshot-Tests → **Design-Freigabe** |
| 3c ✓ | beide | 3c-0 Server-Vorbereitung, 3c-1 Verbinden und Erfassen, 3c-2 Ansehen und Kataloge → Test durch den Nutzer |
| 3d ✓ | beide | 3d-0 Profilregeln in `core`, 3d-1 Profil bearbeiten, 3d-2 Kern für Standalone (Logik und Migrationen in `core`), 3d-3 Standalone mit Backups |
| 3e ✓ | beide | Abgleich: 3e-1 Server und `core`, 3e-2 App mit Daten vom Server, 3e-3 Standalone-Daten mitnehmen |
| 3f ✓ | beide | Einfacher erfassen: 3f-1 Energie jeden Tag, 3f-2 Dauermedikation in Server und Web, 3f-3 in der App, 3f-4 „Alles wie immer“ in Server und Web, 3f-5 in der App, 3f-6 Versuche in Server und Web, 3f-7 in der App |
| 3g | beide | Sehen, was war, und festhalten, wann es losgeht: 3g-1 Kurven im Verlauf ✓, 3g-2 Reaktion mit einem Tipp, 3g-3 Auslöser-Analyse in `core` ✓, 3g-4 Auslöser-Hinweise |
| 3h ff. | beide | nach Bedarf; Fotos, Stehtest, Labor, Austeste in Stufen und Druck bleiben vorerst im Web |

**Schnitt:** Die Server-Grundlagen kommen zuerst, weil sie den Vertrag festlegen, gegen den die App gebaut wird; die
Gestaltung kommt vor allen Funktionen, weil sie sich nur an Bildern prüfen lässt und der Nutzer sie freigeben will.
Änderungs-Feed und Sammel-Push entstehen erst mit dem Sync-Modus, der sie braucht.

**Gestaltung zuerst (Regel, [ADR 0019](adr/0019-mobile-design.md)):** 3b legt Farben, Schrift, Abstände und
Komponenten passend zur Web-App fest und zeigt sie an Muster-Ansichten mit synthetischen Daten – jede Ansicht in
8 Varianten (hell/dunkel × Deutsch/Englisch × kleines/großes Handy) als Screenshot-Test auf der JVM (Roborazzi). Erst
nach der Freigabe der Screenshots durch den Nutzer entstehen Funktionen. Vor jedem PR werden alle Bilder angesehen, der
PR zeigt sie.

### Erledigt: Phase 3a – Server-Grundlagen für Clients (#12)

- **Gemeinsamer Kern** (`core`, [ADR 0016](adr/0016-mobile-client.md)): alle DTOs, Endpunkt-Beschreibungen
  (`Endpoints`, 116 Operationen), Fehlercodes, erlaubte Werte und Grenzen der Tagebuch-Eingaben (`Rules`), IDs,
  Seed-Katalog, 3-Wege-Merge. Der Server registriert seine Routen über `serve(endpoint)`; Gradle 9.9.3.
- **OpenAPI 3.1** unter `/api/openapi.json` und in `docs/openapi.json`, erzeugt aus den Endpunkt-Beschreibungen;
  Tests sichern Aktualität, Abdeckung aller Routen, Login-Pflicht und die Liste der Fehlercodes.
- **Geräte** ([ADR 0017](adr/0017-device-pairing.md)): Einstellungen → Geräte mit QR-Code, Einmal-Code, Liste und
  „Trennen“; Geräte-Token als Bearer, ohne Admin-Rechte; Wiederherstellen behält die aktuelle Geräteliste.
- **Writes für Clients** ([ADR 0018](adr/0018-client-writes.md)): Client-IDs und `createdAt`, Wiederholen ohne
  Duplikat, Merge-Modus mit `X-Mcas-Merge: fields` (feldweise, Listen als Menge, Konflikte im Header), endgültiges
  Löschen, Quelle `device:<id>`.
- **Live-Aktualisierung** per Server-Sent Events (`/api/events`); die Web-App lädt betroffene Ansichten neu.
- **Abweichungen von der Skizze:**
  - Änderungs-Feed und Sammel-Push erst mit dem Sync-Modus (3e) – der Client-Modus braucht sie nicht, die
    Einzel-Endpunkte vertragen bereits eine Warteschlange.
  - Idempotenz über Client-IDs überall statt eines `Idempotency-Key`-Speichers.
  - Tabelle `api_tokens` entfällt: der Token-Hash steht in `devices` (ein Token je Gerät).
  - Zusätzlich korrigiert: Die Nacht-Normalisierung (+24 h) gilt nur noch für importierte Alt-Zeilen, sonst würde eine
    einen Tag später nachgetragene Aufwachzeit verschoben.
  - Therapiephasen und Austeste mergen nie (Regeln über mehrere Zeilen); dort bleibt 409 `stale`.
  - `MergeAndCsvTest` heißt jetzt `CsvTest`; die Merge-Tests liegen in `core`.

### Erledigt: Phase 3b – App: Gerüst, CI, Design-System (kaleb233/mcas-app-android#1)

Mit dem Merge hat der Nutzer das Design freigegeben (ADR 0019). Gestaltung und Abweichungen: `docs/design.md` im
App-Repo.

- Gradle-Projekt (AGP 9.5, Kotlin 2.4.21, Gradle 9.9.3), Module `:app` und `:designsystem`, Submodul `backend/` mit
  `core`; minSdk 29, targetSdk 36 (höchste Robolectric-Stufe), compileSdk 37.2 (verlangt das Compose-BOM 2026.11).
- CI: Lint, Unit- und Screenshot-Tests, Vorschau-APK (`.preview`) je PR, signiertes Release (`v0.1.N`) bei Merge.
- Design-System und Komponenten-Katalog, Muster-Ansichten (Einrichtung, Koppeln, Heute, Erfassen, Verlauf,
  Reaktionen, Notfallausweis, Einstellungen), Screenshot-Matrix → Freigabe durch den Nutzer.
- Android-SDK in der Cloud-Session über das Setup-Skript der Umgebung (Umgebung → Bearbeiten → Setup-Skript; läuft bei
  jedem Sessionstart eine Ebene über den Repos):

  ```bash
  #!/usr/bin/env bash
  set -uo pipefail
  SDK=/opt/android-sdk
  if [ ! -x "$SDK/cmdline-tools/latest/bin/sdkmanager" ]; then
    mkdir -p "$SDK/cmdline-tools" /tmp/cmdline
    curl -fsSL --retry 5 -o /tmp/cmdline/tools.zip \
      https://dl.google.com/android/repository/commandlinetools-linux-13114758_latest.zip
    unzip -q /tmp/cmdline/tools.zip -d /tmp/cmdline && mv /tmp/cmdline/cmdline-tools "$SDK/cmdline-tools/latest"
    rm -rf /tmp/cmdline
  fi
  yes | "$SDK/cmdline-tools/latest/bin/sdkmanager" --licenses > /dev/null
  "$SDK/cmdline-tools/latest/bin/sdkmanager" --install "platform-tools" "platforms;android-37.2" "build-tools;36.0.0"
  printf 'export ANDROID_HOME=%s\nexport ANDROID_SDK_ROOT=%s\n' "$SDK" "$SDK" > /etc/profile.d/android-sdk.sh
  [ -d mcas-app-android ] && echo "sdk.dir=$SDK" > mcas-app-android/local.properties
  [ -d mcas-app-android ] && git -C mcas-app-android submodule update --init --recursive
  # Maven Central antwortet über den Session-Proxy oft mit 404/429; Googles Spiegel ist zuverlässig.
  mkdir -p ~/.gradle/init.d
  cat > ~/.gradle/init.d/maven-central-mirror.init.gradle.kts <<'EOF'
  val mirror = "https://maven-central.storage-download.googleapis.com/maven2/"
  beforeSettings {
      pluginManagement.repositories.maven { url = uri(mirror) }
      dependencyResolutionManagement.repositories.maven { url = uri(mirror) }
  }
  EOF
  ```

### Phase 3g – Sehen, was war, und festhalten, wann es losgeht

Ziel: Die App zeigt zurück, was die Einträge ergeben, und hält den Beginn einer Reaktion mit einem Tipp fest. Plan mit drei Entwürfen
freigegeben am 26.12.2026; je Schritt ein PR. **Alles funktioniert in allen drei Modi, auch ganz ohne Server.**

**Umgesetzt (3g-1 – App: Kurven, kaleb233/mcas-app-android#14):** „Verlauf“ → „Kurven“ für 4 Wochen, 3 Monate oder 1 Jahr. Eine Karte je Thema, nur wenn es
eingetragen ist; darüber, was anders war (Versuche, geänderte Medikamente). Ein Tag lässt sich in allen Kurven markieren. Die App zeigt nur und
deutet nichts, Lücken bleiben Lücken.

**3g-2 – App: Reaktion mit einem Tipp** (kaleb233/mcas-app-android#15, [ADR 0027](adr/0027-one-tap-reaction.md)):
- Kachel in den Schnelleinstellungen, Knopf auf dem Startbildschirm, langer Druck aufs App-Symbol. Der Beginn ist sofort festgehalten, auch ohne
  Verbindung.
- Ein kleines Fenster fragt „Wie stark?“, auch bei gesperrtem Handy, wo Android es erlaubt. „Ging es schon früher los?“ verschiebt den Beginn,
  „War ein Versehen“ verwirft alles. Bei Grad 4 steht dort sofort „Notfall: 112 anrufen“ mit dem Weg zum Notfallausweis.
- Solange sie läuft, bleibt eine Benachrichtigung mit „Vorbei“ und „Was war dabei?“ (öffnet das Blatt „Symptom“, die häufigsten zuerst).
- Ohne Grad kein Eintrag: „Heute“ fragt noch drei Tage lang. Die App nimmt nie selbst einen Grad an.
- Weiß das Handy noch nicht, was im Web inzwischen war, ordnet es den Tipp später der richtigen Reaktion zu.
- Dazu die Dauermedikation im Tagesverlauf der App, wie im Web.

**Umgesetzt (3g-3 – Auslöser-Analyse in `core`):** Auslöser und gute und schlechte Tage rechnet jetzt der gemeinsame Kern
([ADR 0026](adr/0026-analysis-in-core.md)). Im Web ändert sich keine Zahl, die API bleibt bei Revision 6. Nebenbei berichtigt: Die
API-Beschreibung nannte ein Zeitfenster (8–24 h), das der Server nie annahm. Danach berichtigt (API-Revision 7): „Mit Arzt besprechen“ fehlte,
wenn eine Reaktion vor dem Essen mild begann und danach schwer wurde; bei guten und schlechten Tagen stand der Hinweis nie.

**3g-4 – App: Was auffällt:**
- Karte im Reiter „Reaktionen“, dahinter zwei Listen: nach dem Essen (Lebensmittel, Zubereitung, Tags) und gute und schlechte Tage (zählt auch ohne
  Uhrzeiten, nach Energie und Abendantwort), jeweils beobachtet gegen erwartet.
- Ein Hinweis im Einzelnen: wann danach, was oft in derselben Mahlzeit war, alle Vorkommen.
- Nur zum Lesen: kein „Jetzt testen“, kein Urteil.

**Grenzen:** Hinweise brauchen eingetragene Mahlzeiten; was jeden Tag gegessen wird, hat keinen Vergleich, dafür sind die Versuche da. Auf älteren
Geräten verlangt Android das Entsperren vor der Frage „Wie stark?“, der Beginn steht dann trotzdem schon fest.

### Phase 3f – Einfacher erfassen

Ziel: einmal einrichten, was gleich bleibt, ein Tipp am Tag für die Energie, und sonst nur eintragen, was anders war. Plan
freigegeben am 25.12.2026, der für 3f-4 bis 3f-7 am selben Tag mit Bildern; je Schritt ein PR, jeder nach dem Merge des vorigen.

**Zwei Befunde vorab:** Tage, an denen nur die Energie steht, fehlen in Auslöser- und Tage-Analyse; bei lückenhaftem Eintragen sieht
sie dadurch vor allem schlechte Tage (löst die Abendantwort in 3f-4). Für Medikamente braucht die Auswertung keine täglichen Einträge, sondern nur die
Änderungen: Start, neue Dosis, Pause, Ende.

**3f-1 – App: Energie jeden Tag** (kaleb233/mcas-app-android#9): Erinnerung am Abend mit der Skala in der Benachrichtigung, Karte oben
in „Heute“, offene Tage der letzten drei Tage.

**Umgesetzt (3f-2 – Server, `core`, Web; API-Revision 4):**
- Dauermedikation nach [ADR 0023](adr/0023-standing-medication.md): Phasen mit Uhrzeiten und Rhythmus zählen ohne Eintrag; Migration
  `V9__standing_medication.sql`, Tabelle `intake_exceptions` für Ausgelassenes und andere Dosen; `SchedulePlan`, `StandingIntakes` und
  `ScheduleService` in `core`; `POST /api/medications/{id}/stop` und `/resume`, `POST /api/medication-schedules/{id}/change` mit
  Enddatum und Uhrzeiten, `PUT /api/intake-exceptions`. Phasen und Notizen gleichen sich in beide Richtungen ab.
- Web: Reiter „Dauermedikation“ mit einer Karte je Medikament (Schalter, pausieren, ändern, beenden), im Tagebuch ein Block mit
  allen Uhrzeiten des Tages, in der Vorgeschichte fällt Ausgelassenes auf, Hinweis beim Eintragen von etwas, das schon zählt;
  Arztbericht, Notfallausweis und Stehtest zeigen sie.
- Energie als dritter Messwert im Vorher/Nachher, mit Kalibrierung ([analysis.md](analysis.md#dauermedikation-vorhernachher)).

**Abweichungen vom Plan (3f-2):** Zeitpunkte statt eines Tages, ab dem es zählt; eine Tabelle auch für andere Dosen; drei Aufrufe
statt eines; Energie wird nur verglichen, wenn beide Zeiträume etwa gleich oft gefüllt sind. Gründe im ADR.

**Umgesetzt (3f-3 – App: Dauermedikation,** kaleb233/mcas-app-android#10**):**
- „Heute“ zeigt je Medikament eine Zeile mit den Uhrzeiten; das Blatt dahinter nimmt „ausgelassen“ und „andere Dosis“ auf.
  „Mehr“ → „Dauermedikation“ mit Schalter, Pausieren, Ändern, Beenden, Berichtigen und Löschen, je Medikament eine eigene Seite.
- Vorgeschichte, Verlauf und Notfallausweis kennen sie in allen drei Modi. Der Abgleich verlangt Revision 4; zwei Pläne für
  dieselben Tage klärt man im Verlauf des Medikaments.
- Ein Handy mit dem Stand der vorigen App lädt nach dem Update einmal alles neu (`SyncTables.signature`), geprüft mit einer
  nachgebauten Datenbank mit Schema 8.

**Nachgebessert im Web** (gefunden beim Gegenlesen der App): Wer das Zählen bei einer Phase ausschaltet, erfährt vorher, dass auch
ihre bisherigen Tage nicht mehr zählen. Die Zeile vor einer Reaktion nennt jede geplante Dosis. Eine Pause reicht bis in die
nächste geplante Phase. Ein anderes Medikament bringt seine eigene übliche Dosis mit.

**Backup vor dem Update** (Wunsch vom 25.12.2026): Bevor eine neue Version die Datenbank ändert, sichert der Server sie selbst
(`pre-update`). „Backup jetzt“ von Hand ist vor einem Update nicht mehr nötig.

**Umgesetzt (3f-4 – Server, `core`, Web: „Alles wie immer“; API-Revision 5):**
- Abendantwort und übliche Mahlzeiten nach [ADR 0024](adr/0024-evening-answer-usual-meals.md): Migration `V10__evening.sql`,
  `EveningService` in `core`, `PUT /api/days/{date}/evening`, `POST /api/usual-meals/{id}/entries`, `/api/usual-meals`. Alles gleicht
  sich in beide Richtungen ab.
- Web: im Check-in „Sonst alles wie immer?“ mit Ja und Nein, ab 17 Uhr und an den drei Tagen danach; Reiter „Übliche Mahlzeiten“ unter
  „Lebensmittel“, im Tagesverlauf mit einem Klick, aus einer eingetragenen Mahlzeit merken; drei Spalten in der Tabelle, eine Zeile im
  Arztbericht. Der Schalter „heute symptomfrei“ ist weg, alte Angaben zählen weiter.
- Analyse: Beantwortete Abende zählen als beobachtet, auch ruhige. Verglichen werden nur noch Zeiten, in denen etwa gleich viele Tage
  erfasst sind, mit eigener Null-Kalibrierung ([analysis.md](analysis.md#was-als-reaktion-zählt)).

**Abweichungen vom Plan (3f-4):** übliche Mahlzeiten ohne Reihenfolge und ohne „aktiv“, ein eigener Aufruf für eine einzelne
Mahlzeit, die Trennung von Zeiten mit unterschiedlich vielen erfassten Tagen (auch ohne Abendantworten). Gründe im ADR.

**Umgesetzt (3f-5 – App: „Alles wie immer“,** kaleb233/mcas-app-android#11**):**
- Nach dem Tipp auf die Energie bleibt die Benachrichtigung stehen und fragt „Sonst alles wie immer?“; „Ja“ speichert, „Nein“ öffnet
  die App mit „Was war anders?“. Ohne Verbindung wartet die Antwort wie die Energie, und die App sagt, was aus ihr wurde.
- „Heute“: dieselbe Frage oben, für heute und die letzten drei Tage, Knöpfe für übliche Mahlzeiten; „Mehr“ → „Übliche Mahlzeiten“; „Als
  übliche Mahlzeit merken“ im Blatt „Mahlzeit“. Für jeden anderen Tag geht es im Check-in.
- Der Abgleich verlangt Revision 5. Im Client-Modus mit älterem Server bleibt es bei der Energie.

**Umgesetzt (3f-6 – Server, `core`, Web: Versuche; API-Revision 6):**
- Fünf Arten, ein Weg, nach [ADR 0025](adr/0025-trials.md): ein Lebensmittel dazu, ein neues Mittel, eine andere Dosis, ein Mittel
  weglassen, etwas im Alltag. Migration `V11__trials.sql`; `TrialService`, `Trials` und `TrialEvaluator` in `core`; `/api/trials`.
  Versuche gleichen sich in beide Richtungen ab.
- Mit einem Mittel steht der Versuch neben der Dauermedikation: Die Einnahmen eines Tages folgen aus beidem, der Plan bleibt unangetastet.
- Web: Menüpunkt „Versuche“ statt „Austesten“, der Austest in Stufen ist dort ein Reiter. Start-Formular mit Hinweisen und
  Bestätigung, Ergebnis mit allen Tagen auf einen Blick, eigenes Urteil. Der laufende Versuch steht oben im Tagebuch. Vorgeschichte,
  Trends, Lebensmittel, Dauermedikation, Arztbericht und das Beiblatt zum Notfallausweis kennen ihn.
- Der Vergleich mit Kalibrierung und Trennschärfe steht in [analysis.md](analysis.md#versuche-anders-als-sonst).

**Abweichungen vom Plan (3f-6):** Der Versuch stellt die Dauermedikation nicht um, sondern steht daneben: Beim Umstellen kam der alte Plan
in manchen Fällen nicht zurück. Ein geplanter Versuch beginnt nach einer schweren Reaktion auf dieselbe Sache nicht von selbst. Eine
Einordnung gibt es erst nach rund neun Wochen mit Antworten, nicht nach sechs, und der Vergleich findet etwas weniger als im Entwurf
berechnet, weil er bei Anzeichen, die sich fast nie ändern, sonst zu oft falsch läge. Heute beenden wirkt sofort. Neues lässt sich im
Formular anlegen, Vergangenes nachtragen, und das Tagebuch sagt vier Wochen lang, wenn ein Urteil fehlt. Gründe im ADR.

**Umgesetzt (3f-7 – App: Versuche,** kaleb233/mcas-app-android#12**):**
- „Mehr“ → „Versuche“: Liste, Start mit denselben fünf Arten, Ergebnis mit allen Tagen, Urteil und Übernahme in den Katalog. Entwürfe
  sind freigegeben.
- „Heute“: der laufende Versuch oben, mit „Heute nicht“ und „Beenden …“; darunter, wenn ein Ergebnis da ist. Verlauf und Vorgeschichte
  zeigen, was gerade versucht wurde.
- Alles auch ohne Verbindung und im Standalone-Modus; der Abgleich verlangt Revision 6. Keine Austeste in Stufen.

### Phase 3e – Abgleich zwischen Handy und Server

Der dritte Modus aus [ADR 0016](adr/0016-mobile-client.md): Das Handy hat eine eigene Datenbank, funktioniert offline und
gleicht mit dem Server ab. Beim Wechsel zwischen den Modi bleiben die Daten erhalten. Regeln und Gründe stehen in
[ADR 0022](adr/0022-sync.md); die Entscheidungen des Nutzers vom 24.12.2026 oben in der Tabelle.

**Drei PRs**, jeder nach dem Merge des vorigen: 3e-1 (dieses Repo), dann aktualisiert der Nutzer den Server; 3e-2 und 3e-3
in der App, je mit Kontaktbögen zur Freigabe.

**Umgesetzt (3e-1 – Server und `core`):**
- `GET /api/sync/changes` und `POST /api/sync/push` (nur Geräte, API-Revision 3); beide Hälften des Abgleichs in
  `core/sync`, Migration `V8__sync.sql`.
- Backup `pre-sync` vor dem ersten Senden eines Geräts, „Zuletzt abgeglichen“ in der Geräteliste.
- `SyncContract` als Test-Fixture: jeder Fall einzeln und Zufallsverläufe auf echten Datenbanken; `SyncTest` über HTTP.

**Abweichungen vom Plan (3e-1):**
- Statt der reinen Epoche kennzeichnet `mark` den Datenstand (Epoche, höchste `rev`, deren Zeitpunkt). So fällt auch ein
  Server auf, dessen Datenbank-Datei von außen zurückgesetzt wurde; die Epoche bliebe dabei gleich.
- Weitere Felder gelten nur gemeinsam: Marke und Hilfsstoffe, Tag-Kategorie und Symptom, die Lage einer Messung,
  „nachts“ beim Getränk.
- Gleiche Namen: Medikamente verschiedener Marke bleiben zwei, ebenso Einträge, die auf dem Handy schon nebeneinander
  standen. Schreibweise und Reihenfolge kommen ohne Frage vom Server.
- Das Handy merkt sich alle unbeantworteten Sendungen einer Zeile, nicht nur die letzte: Eine ältere kann verspätet
  ankommen, auch nachdem die Person die Änderung zurückgenommen hat. Verweise prüft es erst, wenn alles geladen ist. Das
  fand erst der Zufallstest am echten Code, nicht das Modell aus der Planung.
- Der Check-in (`PATCH /api/daily-logs/{date}`) nimmt ein optionales `baseRev`, damit auch dort ein offenes Formular nichts
  ungesehen überschreibt.
- Scheitert das Backup vor dem ersten Senden, nimmt der Server nichts an.
- Nebenbei: Die Laufzeit des Session-Cookies rechnet der Server jetzt mit seiner eigenen Uhr; mit der Systemuhr wären
  die Tests mit fester Uhr Ende Dezember gescheitert.

**3e-2 – App: Abgleich mit Daten vom Server** ✓ (kaleb233/mcas-app-android#8):
- *Modus:* Datenbank und Kopplung zusammen heißen Abgleich. Ein Vermerk in der Datenbank (`PhoneSync.isActive`) sorgt
  dafür, dass eine verlorene Kopplung als „neu koppeln“ erscheint und nicht still zu Standalone wird.
- *`SyncEngine` in `:local`:* ein Durchgang zur Zeit, Status als Flow (lädt n von m, wartet, offline, Fragen, zuletzt).
  Auslöser: App-Start, etwa 1 s nach dem Speichern, Live-Ereignis, Netz wieder da, Verlassen der App, „Jetzt abgleichen“.
  `LocalApi` schreibt mit `WriteContext(clash = PhoneSync)`; alle Ansichten lesen weiter über `LocalApi`.
- *Erstes Laden* in eine neue Datei, umbenannt erst, wenn alles da ist; bricht es ab, bleibt der bisherige Modus. Der
  Abgleich verlangt Server-Revision 3, sonst „Server aktualisieren“; der Client-Modus braucht weiter nur 2.
- *Ansichten:* dritte Karte in der Einrichtung, dann koppeln und Laden mit Fortschritt; „Mehr“ → „Abgleich“ (Stand,
  Wartendes, „Jetzt abgleichen“, Fragen, beenden; im Client-Modus „Daten auch auf dem Handy speichern“); „Abgleich
  klären“ mit beiden Werten samt Zeit und Quelle und „Alle vom Handy“/„Alle vom Server“; in „Heute“ ein Hinweis nur, wenn
  etwas zu tun ist: offene Fragen, Änderungen warten länger als 3 Tage, Kopplung ungültig.
- *Server wiederhergestellt* (`epoch_changed`): anhalten, dann „Stand des Servers übernehmen“ (neu laden, der bisherige
  Stand bleibt als „vorheriger Stand“) oder „Zusammenführen“ (`startOver`).
- *Beenden:* „Nur noch online“ löscht die Daten auf dem Handy (zweistufig, mit der Zahl wartender Änderungen und Fragen);
  „Ohne Server weiter“ trennt die Kopplung und behält die Daten, späteres Verbinden mit demselben Server macht dort weiter.
- *Backups* von Hand und täglich wie bisher, ohne die 72-h-Warnung; „Einspielen“ gibt es im Abgleich nicht.
- *Nebenbei:* Die Auswahlkarten der Einrichtung sagen dem Screenreader, welcher Modus gewählt ist (`ChoiceCard`).
  `gradle.properties` der App nennt für Wiederholungen bei 429 die falschen Eigenschaften (`…network.retry.*` wirkt beim
  Herunterladen nicht): `org.gradle.internal.repository.max.tentatives` und `.initial.backoff` wie hier.
- *Tests:* `SyncContract` auf dem gebündelten SQLite, `:local:integrationTest` gegen den echten Server (zwei Handys und
  Web, Abbruch beim Senden, Wiederherstellung), Moduswechsel samt Abbruch, Screenshot-Matrix, Emulator mit Android 10.

**3e-3 – App: Standalone-Daten mitnehmen** ✓ (kaleb233/mcas-app-android#13, Kern: #23):
- „Mehr“ → „Mit Server abgleichen“ oder der Link `mcas://pair`. Koppeln allein ändert nichts, auch nicht nach einem Neustart.
- Eine Seite zeigt, was zusammenkommt: Tage mit Einträgen auf dem Handy und auf dem Server, und an wie vielen beide welche haben. Erst
  „Jetzt vereinen“ startet. Der Stand davor bleibt als „vorheriger Stand“, der Server legt vor dem ersten Senden selbst ein Backup an.
- Bricht der Vorgang ab, macht der nächste Durchgang weiter, ohne Doppel.
- *Tests:* ein Standalone-Bestand gegen einen gefüllten Server, Abbruch nach jeder Nachricht, Wiederverbinden mit demselben
  und mit einem anderen Server, ein dazwischen eingespieltes Backup, die ganze App vom Koppeln bis „Ohne Server weiter“.

**Abweichungen vom Plan (3e-3):**
- Gezeigt werden Tage statt einzelner Einträge: Ob etwas doppelt wird, hängt daran, ob beide am selben Tag etwas haben.
- Einträge werden nicht verglichen. Was in App und Web getrennt erfasst wurde, steht danach zweimal da; die Seite sagt das vorher.
- Ein Stand, den die Person ohne Server zurückholt, kennt keinen Server mehr ([ADR 0022](adr/0022-sync.md)). Der unabhängige Prüfdurchgang fand,
  dass der nächste Abgleich sonst still rückgängig machte, was sie zurückgeholt hatte.

### Erledigt: Phase 3d – Standalone ([#15](https://github.com/kaleb233/mcas-backend/pull/15), [#16](https://github.com/kaleb233/mcas-backend/pull/16), [kaleb233/mcas-app-android#4](https://github.com/kaleb233/mcas-app-android/pull/4), [#5](https://github.com/kaleb233/mcas-app-android/pull/5))

Die App bekommt den zweiten Modus aus [ADR 0016](adr/0016-mobile-client.md): eine eigene Datenbank auf dem Handy hinter
derselben Schnittstelle `McasApi` (`LocalApi`), ohne Server. Regeln und Speicher-Logik gibt es nur einmal, in `core`.

**Entschieden (03.12.2026):**
- Das Profil (Grundlage des Notfallausweises) lässt sich in der App bearbeiten, in beiden Modi.
- Backups von Hand und täglich automatisch in einen Ordner; für die automatischen gilt eine Aufbewahrungsfrist.
- Backups ohne Passwort (normale SQLite-Datei, mit Hinweis); kein Android-Cloud-Backup.
- Vier PRs: 3d-0 und 3d-2 im Backend, 3d-1 und 3d-3 in der App. Standalone und automatisches Backup kommen in einem
  PR, damit Standalone nie ohne tägliches Backup auf `main` landet.

**Abweichungen von der Skizze:** Profil-Editor neu; „Notfallausweis offline“ gilt im Standalone-Modus, im
Client-Modus bleibt er nur online (Entscheidung 30.11.); ein Moduswechsel mit Datenübernahme kommt erst mit dem
Abgleich (3e) – bis dahin heißt Wechseln: erst Backup, dann neu beginnen.

**Befunde:** Die Server-Logik hängt an JDBC (der Treiber hat keine Android-Bibliotheken) und nutzt SQLite-Funktionen,
die das System-SQLite von Android 10 nicht kennt (`json_each`, UPSERT, `VACUUM INTO`). Die App bringt deshalb ihr
eigenes SQLite mit (`androidx.sqlite:sqlite-bundled`).

**3d-0 – Profilregeln in `core`:** `Rules.Profile` (Listengrenzen, Textlängen, Status, Arten, Blutgruppen, frühestes
Datum); der Server prüft damit, die App spiegelt sie. Keine API-Änderung.

**3d-1 – Profil bearbeiten** (`mcas-app-android`):
- Eigene Seite mit den Abschnitten des Web-Formulars; erreichbar über den Notfallausweis und „Mehr“.
- Nur Freitext, keine Vorschläge; Übernahme aus dem Katalog nur per Knopf: Notfall-Medikamente nur mit Namen (nie mit
  Dosis), „meiden“-Lebensmittel als Unverträglichkeit der Art Lebensmittel, nicht als schwer markiert.
- Sicheres Speichern wie bei den Einträgen (`baseRev`, Merge-Modus, bei unklarem Ausgang dieselben Daten noch einmal).

**3d-2 – Kern für Standalone** (`mcas-backend`, Verhalten unverändert):
- Zuerst ein Golden-Test, der Antworten, Konflikt-Header und `change_log` eines festen Szenarios festhält.
- SQL-Schnittstelle in `core` (`Sql`, `SqlDatabase`); Tabellen-Registry, `RowStore`, Merge, Prüfregeln, Einträge,
  Kataloge, Tage, Reaktionen, Profil und Seeds ziehen nach `core` um; ein Endpunkt-Verzeichnis nutzen Server-Routen und
  `LocalApi` gemeinsam. Nichts in `core` liest Systemuhr oder System-Zeitzone.
- Migrationen ziehen nach `core` (Flyway-Prüfsummen bleiben gleich); für das Handy ein eigener Ausführer mit
  `user_version` und Kennung `application_id`. Server-eigene Tabellen entstehen auch auf dem Handy und bleiben leer.
- `core` wird gegen die Signaturen von Android API 29 geprüft.

**Umgesetzt (3d-2, [ADR 0021](adr/0021-standalone-core.md)):**
- Golden-Test über HTTP zuerst; er blieb nach jedem Schritt unverändert.
- `Sql`, `Cursor`, `SqlDatabase`, `ChangeRecorder` in `core/store`; der Server liest und schreibt nur noch darüber
  (`JdbcSql`, `Database`).
- In `core`: Registry, `Values`, `RowStore`, `Seeds`, `Validation`, `DtoMapping`, `WriteContext`, `EntryService`,
  `DayService`, `ProfileService`, `VitalService`, `Reactions` samt Nacht-Normalisierung, `RestingVitals`,
  `StandTestEvaluator`, `Safety`, `ApiException` mit Zahl-Status.
- `Operations`: das Endpunkt-Verzeichnis für Einträge, Kataloge, Tage, Reaktionen, Zeitleiste, Vitals, Profil, Verlauf
  und die Liste der Therapiephasen; der Server registriert daraus seine Routen.
- Migrationen in `core` (Flyway liest sie aus dem `core.jar`), Ausführer `Migrations` fürs Handy; Paritätstest mit
  Flyway, Upgrade von jeder Version, Ablehnung neuerer und fremder Dateien.
- animal-sniffer prüft `core` und seine Test-Fixtures gegen Android 10 (`:core:check`, CI).
- Vertrag als Test-Fixtures (`CoreContract`): Fälle zu Werten, Parametern, `json_each`, Rollback und Fremdschlüsseln,
  dazu das Client-Szenario auf `Operations` mit jedem Endpunkt; für die Schritte des Golden-Tests byte-gleich mit den
  Antworten über HTTP. API unverändert (Revision 2, OpenAPI und TS-Typen gleich).

**Abweichungen vom Plan (3d-2):**
- Standard-Zeiträume (`/api/days` 30 Tage, `/api/episodes` 365 Tage) rechnet `Operations` mit der Uhr der Dienste
  statt mit `LocalDate.now(zone)`. Im Betrieb ist das dieselbe Systemuhr; nur Tests mit fester Uhr merken es.
- Der Ausführer prüft die Fremdschlüssel vor dem Commit jedes Skripts statt einmal am Ende: Ein Verstoß lässt die
  Datei auf ihrer bisherigen Version, statt sie als aktuell zu markieren.
- Statt einer „Meldung, welche Tabellen ein Commit geändert hat“ an `SqlDatabase` meldet `RowStore` jede Zeile an einen
  `ChangeRecorder`; die Datenbank gibt sie nach dem Commit weiter (Server: `ChangeBus`, unverändert).
- Die Schreibquelle `local` (`WriteContext.LOCAL`) kommt schon jetzt nach `core`, damit 3d-3 kein weiteres Backend
  braucht.
- Die Test-Fixtures werden ebenfalls gegen Android 10 geprüft, damit 3d-3 sie auch auf einem Gerät laufen lassen kann.

**3d-3 – Standalone mit Backups** (`mcas-app-android`):
- Neues JVM-Modul `:local` (`LocalApi`, Datenbank-Datei, Backup-Prüfung); der Modus ist „Datenbank-Datei vorhanden“.
- Einrichtung: neu beginnen oder Backup einspielen, dann Ordner für automatische Backups wählen. Verlassen: Backup
  anbieten, dann zweistufig alle Daten löschen.
- Backups: von Hand an einen frei wählbaren Ort; täglich automatisch in den gewählten Ordner, Aufbewahrung 7, 14 oder
  30 Tage (Vorgabe 14), die drei neuesten bleiben; Warnung in „Heute“, wenn das letzte Backup älter als 72 h ist.
- Einspielen nur nach Prüfung (Kennung, Version, Integrität, Fremdschlüssel, Schema); vorher sichert die App den
  aktuellen Stand.
- Notfallausweis aus der lokalen Datenbank; ohne Therapiephasen (die entstehen nur im Web).

**Umgesetzt (3d-3):**
- Gebündeltes SQLite (`androidx.sqlite:sqlite-bundled`, drei ABIs) in `noBackupFilesDir/standalone/mcas.db`; JVM-Modul
  `:local` mit `LocalApi` über `Operations` aus `core` – dieselben Fehlercodes, `baseRev` und Merge wie im
  Client-Modus, Schreibquelle `local`, Zeitzone des Handys. Fehler der eigenen Datenbank sind nie „unklar, ob
  gespeichert“.
- Einrichtung, Verlassen, „Daten nicht lesbar“ (nie still löschen), Backups von Hand (mit SHA-256-Prüfung) und täglich
  (WorkManager, `.partial`, Aufbewahrung), Einspielen nach Prüfung mit „Vorherigen Stand zurückholen“, Warnung in
  „Heute“ nach 72 h ohne Backup.
- Tests: `:local` und `:app` auf echtem SQLite (Vertrag von `core`, gemeinsamer `McasApi`-Vertrag auch gegen den echten
  Server, Ablehnungen beim Einspielen), Screenshot-Matrix, APK-Prüfung (Migrationen, SQLite je ABI, 16-KB-Seiten) und
  ein Emulator-Test mit Android 10 in der CI; die Release der App wartet auf ihn.

**Abweichungen vom Plan (3d-3):**
- „Erneut speichern“ entfällt: Fehler der eigenen Datenbank sind nie unklar, das Formular bleibt offen.
- Der tägliche Job wird beim App-Start sichergestellt (nur im Standalone-Modus mit Ordner): Nach „Beenden erzwingen“
  oder einem Update plant WorkManager seine Jobs erst neu, wenn er startet.
- „Heute“ warnt nicht, solange das erste tägliche Backup nach der Ordnerwahl noch läuft.
- Verlassen gibt auch die Ordner-Berechtigung frei; die Dateien im Ordner bleiben.
- Breitere APK-Prüfung (alle ABIs, 16-KB-Ausrichtung); auch die Unit-Tests von `:app` laufen auf echtem SQLite.

**Fehler aus 3a behoben (gefunden vom Emulator-Test):** Android kompiliert reguläre Ausdrücke mit ICU, das ein
unmaskiertes `}` ablehnt; die JVM nimmt es an. Das Platzhalter-Muster in `Endpoint` ließ die Klasse deshalb auf
Android nicht laden – jeder Aufruf über `Endpoints` scheiterte, auch im Client-Modus. Behoben in #16; `AndroidRegexTest`
prüft alle Muster in `core`.

### Erledigt: Phase 3c – Client-Modus v1 ([#13](https://github.com/kaleb233/mcas-backend/pull/13), [kaleb233/mcas-app-android#2](https://github.com/kaleb233/mcas-app-android/pull/2), [#3](https://github.com/kaleb233/mcas-app-android/pull/3))

Die App koppelt sich mit dem Server und erfasst und zeigt alles über die REST-API. Sie speichert nur Einstellungen und
den Token, keine Tagebuch-Daten und keine Warteschlange. HTTP und HTTPS sind erlaubt.

**Entschieden (30.11.2026):**
- drei PRs: 3c-0 Server-Vorbereitung, dann im App-Repo **3c-1 Verbinden und Erfassen** und **3c-2
  Ansehen und Kataloge**, je mit Test durch den Nutzer;
- „Zertifikat nicht prüfen“ nimmt **jedes** Zertifikat der gekoppelten Adresse an, die App warnt;
- Notfallausweis nur online;
- **kein eingebauter QR-Scanner** (Abweichung von der Skizze): Koppeln von Hand oder über die Kamera-App, die den Link
  `mcas://pair` öffnet.

**3c-0 – Server-Vorbereitung:**
- Gemeinsame Protokoll-Regeln in `core` ([ADR 0020](adr/0020-api-revisions.md)): `Protocol` (Header, Token-Präfix,
  Ereignisnamen, Feldnamen des Tagesprotokoll-PATCH), `McasJson`, `PairingLink`, `NightTime` (Nacht-Regel aus
  `web/src/lib/dates.ts`) und `Rules.discussWithDoctor`. Der Server liest sie von dort.
- `InfoDto.apiRevision` (2): die App erkennt, ob der Server neu genug ist. Regel für künftige Änderungen: neue
  Eingabefelder sind optional, ein fehlendes Feld lässt den gespeicherten Wert unverändert.
- **Fehler behoben:** Ein Lebensmittel oder Tag, das nur als Verdacht in einer Reaktion stand, ließ sich löschen;
  danach scheiterte jedes Speichern dieser Reaktion mit 400, auch im Web. Verdachtslisten zählen jetzt als Verwendung
  (409 `in_use`, der Import holt solche Einträge archiviert zurück). Beim Ändern einer Reaktion prüft der Server nur
  Verdachts-IDs, die nach dem Merge neu dazukommen; schon verwaiste IDs blockieren nichts.
- `EpisodeSummaryDto.critical`: „mit Ärztin/Arzt besprechen“ je Reaktion nach der Cluster-Regel des Servers. Die App
  zeigt den Hinweis, wenn `critical` oder ihre eigene Rechnung mit der `core`-Regel zutrifft.

**3c-1 – Verbinden und Erfassen** (`mcas-app-android`):
- Neues JVM-Modul `:client`: `McasApi` ruft die Endpunkte typsicher über ihre Beschreibung in `core` auf (Serializer
  der Beschreibung, keine Reflexion), `RemoteApi` mit Ktor/OkHttp, ein HTTP-Client je gekoppelter Adresse, ein
  eigener Client ohne Token zum Koppeln, keine automatischen Weiterleitungen.
- Fehler unterschieden: offline, Name nicht auflösbar, Zertifikat nicht vertrauenswürdig oder passt nicht zum Namen,
  HTTP vom System blockiert, Proxy-Fehlerseite, Fehlercode des Servers. Nur `device_revoked`/`unauthorized` als JSON
  des Servers führen zu „Kopplung ungültig – neu koppeln?“; der Token wird nie still gelöscht.
- Live-Ereignisse mit eigenem Timeout (der Server sendet alle 25 s `ping`), Wiederverbinden mit Backoff, nur im
  Vordergrund.
- Kopplung als ein mit dem Android-Keystore verschlüsselter Block (Adresse als zusätzliche Authentifizierung) außerhalb
  der Sicherung; Deep Link wird einmal verbraucht, danach immer eine Bestätigungsseite.
- Sicheres Speichern nach [ADR 0018](adr/0018-client-writes.md): Client-ID und `createdAt` beim Öffnen des Blatts,
  bei unklarem Ausgang zuerst dieselben Daten noch einmal senden, Mehrzeilen-Speichern je Zeile verfolgt, Ändern mit
  `baseRev`, Merge-Modus und Bearbeitungszeit, Konflikte als Hinweis.
- Ansichten: Koppeln (von Hand, per Link), Heute mit Check-in (alle Felder, je Feld ein PATCH), Kennzahlen und
  Zeitleiste, Erfassen/Bearbeiten/Löschen aller acht Arten wie im Web, Mehr (Verbindung, Gerät trennen, Darstellung,
  Sprache, Info). Abweichungen fürs Handy: Nacht mit „letzte Nacht / diese Nacht“, Reaktionsende mit Datum,
  unveränderte Uhrzeit behält ihre Sekunden, 12/24 h nach Handy-Einstellung.
- Tests: `:client` mit MockEngine/MockWebServer und **Integrations-Tests gegen den echten Server** aus dem Submodul
  (`installDist`, ohne Docker), dazu ein CI-Job gegen das Image `latest` (Abweichung: die Skizze nannte nur das
  Image). ViewModel-Tests mit Fakes, Screenshot-Matrix aller neuen Ansichten, zusätzlich mit 200 % Schrift.

**3c-2 – Ansehen und Kataloge** (`mcas-app-android`):
- Verlauf als Monatskalender aus `GET /api/days`, geladen ab dem Vortag (eine Reaktion über Mitternacht zählt nur am
  Tag ihres Beginns); „Tag öffnen“ springt nach „Heute“.
- Reaktionen: Liste (90 Tage, 1 Jahr, alles) und Detail mit Symptomen samt Schwere, Medikamenten während der Reaktion,
  Arzt-Hinweis (`critical` des Servers oder die `core`-Regel), Notfall-Labor ab Grad 3, 112 bei Grad 4 und der
  Vorgeschichte (24/48/72 h bis 2 h nach dem Ende), in der die Person Lebensmittel und Tags als Verdacht an- und
  abwählt – sicher gespeichert mit `baseRev`, Merge-Modus und Bearbeitungszeit. Symptom-Tags sind nie Verdacht.
- Kataloge (Lebensmittel, Medikamente, Tags, Behälter, Symptome): anlegen, ändern, archivieren, zweistufig löschen,
  `in_use` → „Archivieren“; die Verträglichkeit setzt nur der Mensch.
- Notfallausweis nur online aus Profil, laufenden Therapiephasen und Hilfsstoffen, nie gekürzt; Telefonnummern öffnen
  die Telefon-App.
- Fehler aus 3c-1 behoben: „Erneut senden“ nach einem Löschen ohne Antwort schickte die Änderung statt des Löschens.
- Abweichungen fürs Handy: Vorgeschichte startet mit 24 statt 72 h; die Liste zeigt Symptome ohne Schwere und keine
  Medikamente (die Liste der API nennt nur deren Art bzw. IDs, beides steht im Detail); der Ausweis erscheint in der
  Sprache der App (im Web zweisprachig für den Druck).

### Verbindlich (Server und Client)

- Sicherheitsregeln aus [ADR 0008](adr/0008-safety-rules.md) und 0012–0015:
  - nie automatisch einen Verträglichkeits-Status setzen
  - keine Diagnosen oder Dosen vorschlagen
  - nach schweren Reaktionen „mit Arzt besprechen“
  - keine Wörter wie „positiv“, „negativ“, „normal“, „unauffällig“ oder „durch“
- Die Null-Kalibrierung in `AnalysisTest` muss weiter bestehen.
- Texte immer auf Deutsch und Englisch; nach DTO-Änderungen TS-Typen und OpenAPI neu erzeugen.
- Keine echten Daten, Schlüssel oder Tokens in Tests, Screenshots oder Commits (beide Repos sind öffentlich).
- Abweichungen vom freigegebenen Plan in PR und Doku benennen.

## Danach

### Phase 2c – KI-Auswertung (optional)

Eigener OpenAI-kompatibler Endpunkt; Stufe 1 erklären, Stufe 2 Vorschläge, Stufe 3 Chat und Entwürfe (zusammen mit
Phase 4). Opt-in, datensparsam, die KI rechnet und schreibt nie selbst. Vollständig in [ai.md](ai.md).

### Phase 5 – Ausbau

Health Connect (Puls, Schlaf, Schritte, Gewicht), Erinnerungen an Austest-Stufen und Einnahmen, Duplikate im
Lebensmittel-Katalog zusammenführen, multivariates Modell („Fass-Modell“, experimentell), Volltextsuche in PDFs,
Notfallausweis offline im mobilen Client (falls nicht schon in Phase 3).

## Geplante Tabellen (Gesamtbild)

| Tabelle | Phase | Inhalt |
|---|---|---|
| `food_challenges`, `medication_schedules` | 4a ✓ | siehe oben, [ADR 0012](adr/0012-challenges-therapy-phases.md); Phasen seit 3f mit Uhrzeiten, Rhythmus und ab wann sie ohne Eintrag zählen |
| `intake_exceptions` | 3f ✓ | was an einer geplanten Einnahme anders war: medicationDefId, date, time, taken, dose? – feste ID, [ADR 0023](adr/0023-standing-medication.md) |
| `lab_tests` / `lab_results` | 4b ✓ | Katalog (seedKey, Art, Material, Vorbelegung der Einheit) / Wert, Vergleichszeichen oder Text, Einheit und Referenz wie im Befund, Kontext BASELINE/ACUTE/ROUTINE, episodeId?, attachmentId? |
| `attachments` | 4b ✓ | kind PHOTO/DOCUMENT, mime, sizeBytes, sha256, fileName, title?, docType?, date, timestamp?, episodeId?, challengeId?, comment – Inhalt in `/data/files` |
| `vital_entries` / `stand_tests` | 4c ✓ | date, timestamp, position SUPINE/SITTING/STANDING, heartRate?, systolic?, diastolic?, spo2?, comment / date, startTime, protocol NASA_LEAN/SCHELLONG, mode GUIDED/MANUAL, status COMPLETED/ABORTED, abortedAtMinute?, abortReason?, readings (JSON), comment |
| `profile` | 4d ✓ | genau eine Zeile (feste ID): name?, birthDate?, bloodType?, diagnoses, intolerances, emergencyMeds, contacts, doctors (JSON-Dokumente), emergencyPlan?, emergencyPlanAuthor?, emergencyPlanDate?, anesthesiaNotes?, notes? |
| `devices`, `pairing_codes` | 3a ✓ | nur Server, ohne `change_log`: gekoppelte Geräte (Token-Hash, zuletzt aktiv, Widerruf) und Einmal-Codes |
| KI-Profile | 2c | nur Server, API-Key verschlüsselt |

## Navigation (Ist und geplant)

- **Erfassen:** Tagebuch ✓ · Tabelle ✓ · Reaktionen ✓
- **Auswerten:** Übersicht ✓ · Trends ✓ · Analyse ✓ · Austesten ✓ · Berichte ✓ (Arztbericht, Notfallausweis mit Profil)
- **Daten:** Lebensmittel ✓ · Medikamente ✓ (mit Dauermedikation ✓) · Labor & Dokumente ✓ · Vitals ✓
- **Einstellungen** ✓ (Geräte ✓ 3a, + KI-Profile 2c)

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
- **Merge-Modus** (Client-Modus): Haben beide Seiten dasselbe Feld geändert, gewinnt die neuere Änderung, die andere geht
  verloren (der Client sieht das Feld in `X-Mcas-Conflicts`). Therapiephasen und Austeste mergen nie.
- **Abgleich:** Dieselbe Mahlzeit, in Web und Handy getrennt erfasst, bleibt doppelt; Einträge werden nie nach
  Ähnlichkeit vereint. Behält man eine auf dem Server gelöschte Reaktion, fehlt danach die ausdrückliche Zuordnung ihrer
  Symptome (über die Zeit gehören sie weiter dazu). Nach einer verlorenen Antwort oder einer Wiederherstellung kann das
  Handy mehr fragen als nötig. Ein abgleichendes Handy behält seine Daten, auch wenn man es im Web trennt.
- **Geräte:** Ein Token gilt bis zum Widerruf; „zuletzt aktiv“ ist auf 5 Minuten genau. Über HTTP oder mit
  „Zertifikat nicht prüfen“ in der App ist die Verbindung nicht gegen Abfangen geschützt (Entscheidung des Nutzers).
- **Live-Aktualisierung** braucht einen Reverse Proxy, der Server-Sent Events nicht puffert (siehe
  [deployment.md](deployment.md)); ohne Verbindung lädt die Web-App wie bisher beim Fokus neu.
- **OpenAPI:** Beschreibungen gibt es nur je Operation; Felder tragen keine Texte, Grenzen nur für die
  Tagebuch-Eingaben.
- **Fixture-Nächte** liegen auf dem Datum des Morgens (anders als die echte App, die das Abend-Datum speichert).
- **Vorher/Nachher** mit 4 Wochen je Seite erkennt nur große Änderungen (Halbierung der Reaktionen in ~9–17 %);
  längere Fenster wären trennschärfer, aber anfälliger für andere Änderungen.
- **Versuche** vergleichen Selbsteinschätzungen: Ein einzelner über 5 Tage findet einen mittleren Unterschied in 27–37 % der Fälle, und
  ohne rund neun Wochen Abendantworten gibt es nur Zahlen. Eine als schwer bestätigte Stufe eines Austests, zu der keine Reaktion
  eingetragen ist, kennt nur der Server.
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
- **Android-Prüfung von `core`:** Das animal-sniffer-Plugin (2.0.1) nutzt Gradle-APIs, die Gradle 10 und 11
  entfernen; vor dem Gradle-Wechsel aktualisieren oder durch eine eigene Prüfung ersetzen.
- **Backups des Handys** (Standalone) sind unverschlüsselt (Entscheidung des Nutzers) und enthalten den ganzen
  Änderungsverlauf, auch frühere und gelöschte Werte; verdichten ginge später. Ordner-Anbieter verhalten sich
  unterschiedlich, manche Cloud-Apps bieten keine Ordner an – das Backup von Hand geht immer.
- **Standalone ohne Server-Funktionen:** keine Zusammenhänge, kein Vorher/Nachher, keine Austeste in Stufen, Labor, Dateien, Stehtest und
  Berichte.
- **Emulator-Tests** nur mit Android 10 (Datenbank) und Android 16 (Update von der vorigen Version), beide x86_64; andere
  Versionen und ARM-Geräte prüft die CI nur über die APK (Bibliothek je ABI, 16-KB-Ausrichtung).

## Bewusst nicht geplant

- Wetter/Pollen und Zyklus (Entscheidung des Nutzers).
- Diagnosen, Dosis- oder Therapieempfehlungen, automatisch gesetzter Verträglichkeits-Status, „schützend“-Listen.
- Mehrbenutzerbetrieb oder ein vom Projekt betriebener Cloud-Dienst.
