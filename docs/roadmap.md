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
| App | wird voraussichtlich neu als Client dieses Backends geschrieben; Sync der alten App pausiert | 26.11.2026 | [ADR 0009](adr/0009-app-becomes-client.md) |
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
| **4b** | **Labor, Dokumente & Fotos** | **nächster Schritt** (Reihenfolge bestätigst du) |
| 2c | KI-Auswertung (optional) | geplant, [ai.md](ai.md) |
| 3 | Mobiler Client | geplant |
| 4c–4d | Vitals/Stehtest, Arztbericht & Notfallausweis | geplant |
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

## Nächster Schritt: Phase 4b – Labor, Dokumente, Fotos

**Warum jetzt:** Austest-Ergebnisse und Reaktionen ab Grad 3 brauchen Befunde (Tryptase im Zeitfenster) und Arztbriefe
an derselben Stelle; Phase 4d (Arztbericht) baut darauf auf.

- **Labor:** Katalog-Seeds (Tryptase, Histamin, N-Methylhistamin, 11β-PGF2α, PGD2, LTE4, DAO-Aktivität, IgE, CRP,
  Blutbild …) wie die Symptom-Seeds (UUIDv5 + `seedKey`); Kontext pro Wert: Basis / akut / Routine; Verlaufsdiagramm.
- **Tryptase-20 %+2-Regel:** akuter Wert > 1,2 × Basis + 2 ng/ml – mit Formel angezeigt; verknüpfbar mit der Reaktion.
- **Dokumente & Fotos:** PDFs (Arztbriefe, Befunde) und Fotos von Hautreaktionen in `/data/files/` (content-addressed),
  verknüpfbar mit Tag, Reaktion, Laborwert oder Austest; Galerie mit Vorschaubildern. Fotos werden nie automatisch
  bewertet.

### Offene Entscheidungen für die Planung

- Backups: Dateien unter `/data/files` mit sichern (Archiv neben dem `VACUUM INTO`) oder nur die Datenbank?
  Größenlimit pro Datei?
- Vorschaubilder serverseitig erzeugen (Java ImageIO, ohne HEIC) oder im Browser beim Hochladen?
- Laborwerte mit fester Einheit je Test (Umrechnung beim Erfassen) oder Einheit je Wert speichern?

## Danach

### Phase 4c – Vitals/POTS

- Puls, Blutdruck, SpO2 mit Körperlage.
- **Geführter Stehtest** (NASA-Lean / Schellong): 10 min liegen, 10 min stehen, minütliche Werte.
- Auswertung: Puls-Anstieg ≥ 30/min ohne orthostatische Hypotonie (≥ 20/10 mmHg Abfall innerhalb von 3 min).

### Phase 4d – Arztbericht und Notfallausweis

- **Arztbericht** für einen Zeitraum, druckoptimiert („Als PDF speichern“): Kennzahlen und Symptomhäufigkeit nach
  Organsystem, Reaktionen mit Grad, Auslöser und Akut-Medikation, Therapiephasen und Adhärenz, Labor inklusive
  Tryptase-Regel, Auslöser-Hinweise und Austest-Ergebnisse, sichere und zu meidende Lebensmittel, Stehtests,
  ausgewählte Fotos.
- **Notfallausweis:** Profil mit Diagnosen, Unverträglichkeiten inklusive Hilfsstoffen, Notfallmedikation und
  Dosierung, Kontakte, behandelnde Ärztin/behandelnder Arzt, Hinweise für Narkose/Kontrastmittel; druckbare Scheckkarte.

### Phase 2c – KI-Auswertung (optional)

Eigener OpenAI-kompatibler Endpunkt; Stufe 1 erklären, Stufe 2 Vorschläge, Stufe 3 Chat und Entwürfe (zusammen mit
Phase 4). Opt-in, datensparsam, die KI rechnet und schreibt nie selbst. Vollständig in [ai.md](ai.md).

### Phase 3 – Mobiler Client

- Die Android-App wird voraussichtlich neu als Client dieses Servers geschrieben ([ADR 0009](adr/0009-app-becomes-client.md)).
- Der Server braucht dafür: Geräte-Token (gehasht, widerrufbar, Koppeln per QR-Code), OpenAPI-Dokumentation, eine
  API, die eine Offline-Warteschlange verträgt (Client-UUIDs, idempotente Writes, `baseRev` und feldweiser Merge),
  optional Live-Aktualisierung per SSE.
- Bis dahin: Erfassen in der bestehenden App und regelmäßig Backup → Import (Abgleich).
- [sync-protocol.md](sync-protocol.md) ist pausiert, seine Identitäts-, Merge- und Tombstone-Regeln gelten aber für
  jeden Client, der offline arbeitet.

### Phase 5 – Ausbau

Health Connect (Puls, Schlaf, Schritte, Gewicht), Erinnerungen (Medikamente, Austest-Stufen), Duplikate im
Lebensmittel-Katalog zusammenführen, multivariates Modell („Fass-Modell“, experimentell), Volltextsuche in PDFs,
Notfallausweis offline in der App.

## Geplante Tabellen (Gesamtbild)

| Tabelle | Phase | Inhalt |
|---|---|---|
| `food_challenges`, `medication_schedules` | 4a ✓ | siehe oben, [ADR 0012](adr/0012-challenges-therapy-phases.md) |
| `lab_tests` / `lab_results` | 4b | Katalog (seedKey, Einheit, Referenz, Art) / Wert, Einheit, Referenz-Snapshot, Kontext BASELINE/ACUTE/ROUTINE, episodeId?, attachmentId? |
| `attachments` | 4b | id, kind PHOTO/DOCUMENT, mime, sizeBytes, sha256, fileName, title?, docType?, date, episodeId?, labResultId?, comment – Inhalt auf der Platte |
| `vital_entries` / `stand_tests` | 4c | Puls, RR, SpO2, Lage, standTestId? / Protokoll NASA_LEAN/SCHELLONG, Start |
| `profile` | 4d | Singleton für Notfallausweis und Bericht-Kopf |
| `devices`, `pairing_codes`, `api_tokens` | 3 | nur Server |
| KI-Profile | 2c | nur Server, API-Key verschlüsselt |

## Navigation (Ist und geplant)

- **Erfassen:** Tagebuch ✓ · Tabelle ✓ · Reaktionen ✓
- **Auswerten:** Übersicht ✓ · Trends ✓ · Analyse ✓ · Austesten ✓ · Berichte (4d)
- **Daten:** Lebensmittel ✓ · Medikamente ✓ (mit Therapiephasen ✓) · Labor & Dokumente (4b) · Vitals (4c)
- **Einstellungen** ✓ (+ Profil 4d, KI-Profile 2c, Geräte 3)

## Bekannte Grenzen und Tech-Debt

- **Nacht-Normalisierung:** Der alte Datumsfehler der App wird nur erkannt, wenn der Eintrag bis etwa 2 h nach dem
  Aufwachen erfasst wurde (Abstand 22–26 h zwischen gespeicherter Aufwachzeit und `createdAt`).
- **Symptom-Tags der App** tragen nur die Erfassungszeit; Latenzen auf ihrer Basis sind ungenau, nachgetragene Tags
  zählen nur pro Tag.
- **Wenig Daten:** Expositionen in kleinen Zellen (vor allem „kurz nach einer Reaktion“, Abendessen) bleiben
  „nicht beurteilbar“, bis genug Vergleichsmahlzeiten vorhanden sind.
- **„beobachten“** ist nicht familienweise abgesichert; die Oberfläche zeigt deshalb, wie viele Kandidaten zufällig
  dort landen würden.
- **Bundle-Größe:** ECharts-Chunk ~640 kB, Haupt-Chunk ~1,1 MB – Code-Splitting bei Gelegenheit.
- **Analyse-Cache:** pro Parameter und Datenstand, 10 Minuten; die erste Rechnung nach einer Änderung dauert bei langen
  Zeiträumen spürbar.
- **Sync-Entwurf pausiert:** `merge/ThreeWayMerge` dient heute nur dem Import.
- **Fixture-Nächte** liegen auf dem Datum des Morgens (anders als die echte App, die das Abend-Datum speichert).
- **Vorher/Nachher** mit 4 Wochen je Seite erkennt nur große Änderungen (Halbierung der Reaktionen in ~9–17 %);
  längere Fenster wären trennschärfer, aber anfälliger für andere Änderungen.
- **Austest-Fenster** von 72 h enthalten bei häufigen Reaktionen fast immer zufällig eine Reaktion (Testdaten ~78 %);
  die Zufallsrate steht deshalb an jeder Stufe.
- **Therapie-Bericht** ist wie die Analyse 10 Minuten gecacht; ein neuer Austest erscheint dort als Störfaktor erst
  danach.
- **Phasen-Vorschläge** erkennen nur regelmäßige Einnahmen (≥ 14 Tage, Lücken ≤ 7 Tage); Dosiswechsel innerhalb
  eines Regimes werden nicht vorgeschlagen.

## Bewusst nicht geplant

- Wetter/Pollen und Zyklus (Entscheidung des Nutzers).
- Diagnosen, Dosis- oder Therapieempfehlungen, automatisch gesetzter Verträglichkeits-Status, „schützend“-Listen.
- Mehrbenutzerbetrieb oder ein vom Projekt betriebener Cloud-Dienst.
