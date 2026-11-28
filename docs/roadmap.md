# Roadmap und Produktplan

Stand: 28.11.2026. Lebendes Dokument – bei jeder Phase mit aktualisieren. Begründungen zu Grundsatzentscheidungen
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
| **4a** | **Austesten & Therapiephasen** | **nächster Schritt** |
| 2c | KI-Auswertung (optional) | geplant, [ai.md](ai.md) |
| 3 | Mobiler Client | geplant |
| 4b–4d | Labor & Dokumente, Vitals/Stehtest, Arztbericht & Notfallausweis | geplant |
| 5 | Ausbau | später |

## Nächster Schritt: Phase 4a – Austesten und Therapiephasen

**Warum jetzt:** Mit echten Daten liefert die Analyse Kandidaten („verdächtig“, „beobachten“). Der Austest ist der
Schritt vom Hinweis zur Gewissheit. Therapiephasen beantworten, ob ein Medikament wirkt (N-of-1), und geben der
Analyse saubere Blockgrenzen statt geschätzter.

### Austest-Assistent

- **Start:** Lebensmittel wählen – vorgeschlagen werden Kandidaten der Analyse auf „beobachten“/„verdächtig“, frei
  wählbar ist jedes Lebensmittel (z. B. Wiedereinführung nach Karenz).
- **Vorlage:** z. B. 3 Stufen über 5 Tage (kleine → normale Portion), Beobachtungsfenster 72 h nach der letzten
  Stufe; Vorlagen anpassbar.
- **Vorbedingungen**, aus den Daten geprüft und mit Begründung angezeigt:
  - ≥ 3 stabile Tage vorher (keine Reaktion ab Schwere 2, keine offene Episode)
  - keine Medikamentenänderung in den letzten 7 Tagen (Therapiephasen)
  - sonst möglichst nur bekannte, verträgliche Lebensmittel
- **Während des Tests** warnt das System bei Störfaktoren: neue (bisher nie gegessene) Lebensmittel, andere
  verdächtige Lebensmittel, Trigger-Tags (Stress, Schlafmangel …), Medikamentenänderung, Bedarfsmedikation (kann
  Reaktionen maskieren).
- **Stufen:** Jede Stufe verknüpft eine Mahlzeit (`mealEntryId`). Das Ergebnis wird aus Symptomen/Episoden im Fenster
  vorgeschlagen (Reaktions-Definition wie in `analysis/Reactions.kt`), der Mensch bestätigt oder korrigiert. Ab einer
  Reaktion mit Schwere 2 empfiehlt der Assistent den Abbruch.
- **Urteil:** verträglich / dosisabhängig / nicht verträglich / unklar / abgebrochen. Das **bestätigte** Urteil kann per
  Klick den Verträglichkeits-Status des Lebensmittels übernehmen – nie automatisch.
- **Sicherheit:** Steht das Lebensmittel in der Analyse auf „mit Arzt besprechen“ (Reaktion ab Grad 3 oder
  Atemwege/Kreislauf im Fenster) oder gibt es eine verknüpfte Reaktion ab Grad 3, zeigt der Assistent „nur nach
  ärztlicher Rücksprache“ und verlangt eine ausdrückliche Bestätigung. Hinweis auf griffbereite Notfallmedikation
  und den Notruf 112.

### Therapiephasen

- Pro Medikament: Start, Ende (offen möglich), Dosis, Einnahmen pro Tag, Kommentar.
- **Adhärenz:** tatsächliche Einnahmen (`medication_entries`) gegen den Plan, pro Tag und Woche.
- **Vorher/Nachher:** Symptomlast (Tagesmittel) und Reaktionen pro 30 Tage vor und nach Start oder Dosisänderung;
  Unsicherheitsbereich per Block-Bootstrap über Wochenblöcke; einstellbare Anlaufzeit (z. B. wirkt Cromoglicinsäure
  erst nach Wochen).
- **Analyse:** Blockgrenzen kommen aus Therapiephasen statt aus geschätzten Regimen (`analysis/Blocks.kt` schätzt heute
  aus ≥ 14 Einnahmetagen mit Lücken ≤ 7 Tage).
- Darstellung: Phasen-Zeitleiste auf der Medikamente-Seite, Phasen und Austests als Bänder in den Trends.

### Datenmodell-Entwurf (Migration `V3`)

| Tabelle | Spalten (plus Standardspalten `createdAt`, `updatedAt`, `rev`, `deleted`, `updatedBy`, `origin`) |
|---|---|
| `food_challenges` | id, foodItemId, startDate, status (PLANNED/ACTIVE/DONE/ABORTED), observationHours, steps (JSON: dayOffset, amount, mealEntryId?, outcome, note), verdict, comment |
| `medication_schedules` | id, medicationDefId, startDate, endDate?, dose?, timesPerDay?, comment |

Konventionen wie bei V2: Client-UUIDs, Fremdschlüssel deferred ohne ON DELETE, Tombstones, nicht in `Tables.app`.

### API und Oberfläche (Skizze)

- CRUD `/api/challenges` und `/api/medication-schedules` (mit `baseRev`).
- `GET /api/challenges/{id}/evaluation`: Vorbedingungen, Störfaktoren, Ergebnisvorschlag je Stufe.
- `GET /api/analysis/medications`: Vorher/Nachher je Therapiephase.
- Navigation „Austesten“ (bisher „bald“): Liste geplant/aktiv/abgeschlossen, Assistent, Detail mit Stufen-Zeitleiste;
  Übersicht: Karte „Aktiver Austest“; Lebensmittel: „Austest starten“; Medikamente: Therapiephasen.

### Tests

- Die Fixture hat bereits einen Medikamentenstart ohne eingebauten Effekt (Cromoglicinsäure ab Tag 60) – Null-Fall für
  Vorher/Nachher; einen Fall mit eingebautem Effekt synthetisch ergänzen.
- Austest-Szenarien: verträglich, Reaktion in Stufe 2, Störfaktor während des Tests, Sicherheitshinweis.
- E2E: Austest anlegen → Stufe erfassen → Ergebnis bestätigen → Status übernehmen.

### Offene Entscheidungen für die Planung

- Sicherheitshinweis nur mit Bestätigung oder bei „mit Arzt besprechen“ hart sperren?
- Feste Vorlagen oder frei konfigurierbare Stufen?
- Therapiephasen aus der vorhandenen Einnahme-Historie vorschlagen?

## Danach

### Phase 4b – Labor, Dokumente, Fotos

- **Labor:** Katalog-Seeds (Tryptase, Histamin, N-Methylhistamin, 11β-PGF2α, PGD2, LTE4, DAO-Aktivität, IgE, CRP,
  Blutbild …) wie die Symptom-Seeds (UUIDv5 + `seedKey`); Kontext pro Wert: Basis / akut / Routine; Verlaufsdiagramm.
- **Tryptase-20 %+2-Regel:** akuter Wert > 1,2 × Basis + 2 ng/ml – mit Formel angezeigt; verknüpfbar mit der Reaktion.
- **Dokumente & Fotos:** PDFs (Arztbriefe, Befunde) und Fotos von Hautreaktionen in `/data/files/` (content-addressed),
  verknüpfbar mit Tag, Reaktion oder Laborwert; Galerie mit Vorschaubildern. Fotos werden nie automatisch bewertet.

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
| `food_challenges`, `medication_schedules` | 4a | siehe oben |
| `lab_tests` / `lab_results` | 4b | Katalog (seedKey, Einheit, Referenz, Art) / Wert, Einheit, Referenz-Snapshot, Kontext BASELINE/ACUTE/ROUTINE, episodeId?, attachmentId? |
| `attachments` | 4b | id, kind PHOTO/DOCUMENT, mime, sizeBytes, sha256, fileName, title?, docType?, date, episodeId?, labResultId?, comment – Inhalt auf der Platte |
| `vital_entries` / `stand_tests` | 4c | Puls, RR, SpO2, Lage, standTestId? / Protokoll NASA_LEAN/SCHELLONG, Start |
| `profile` | 4d | Singleton für Notfallausweis und Bericht-Kopf |
| `devices`, `pairing_codes`, `api_tokens` | 3 | nur Server |
| KI-Profile | 2c | nur Server, API-Key verschlüsselt |

## Navigation (Ist und geplant)

- **Erfassen:** Tagebuch ✓ · Tabelle ✓ · Reaktionen ✓
- **Auswerten:** Übersicht ✓ · Trends ✓ · Analyse ✓ · Austesten (4a) · Berichte (4d)
- **Daten:** Lebensmittel ✓ · Medikamente ✓ (+ Therapiephasen 4a) · Labor & Dokumente (4b) · Vitals (4c)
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

## Bewusst nicht geplant

- Wetter/Pollen und Zyklus (Entscheidung des Nutzers).
- Diagnosen, Dosis- oder Therapieempfehlungen, automatisch gesetzter Verträglichkeits-Status, „schützend“-Listen.
- Mehrbenutzerbetrieb oder ein vom Projekt betriebener Cloud-Dienst.
