# MCAS Tracker Server

Selbst gehostetes Backend und Desktop-Web-App für den MCAS Tracker. Ein neuer mobiler Client (native Android-App, [kaleb233/mcas-app-android](https://github.com/kaleb233/mcas-app-android)) entsteht gerade. Ein Container, ein Datenverzeichnis – so einfach zu betreiben wie Actual Budget.

Ziel: bequem erfassen und auswerten, um als MCAS-Patient herauszufinden, **was geht und was nicht**.

![Tagebuch](docs/screenshots/journal.png)

## Was es heute kann (Phase 0–2, 3a und 4a–4d)

- **Tagebuch** – Monats-Heatmap in Energiefarben (rote Punkte = Tage mit Reaktionen), Check-in (Energie, Gewicht, Urin/SG, Schlafbeginn, Notiz) mit der Abendfrage **„Sonst alles wie immer?“**: Ein Klick hält fest, dass Durst, Nacht und Beschwerden wie immer waren, und trägt die üblichen Mahlzeiten ein; sonst nur antippen, was anders war. So zählen in der Analyse auch ruhige Tage. Dazu der Tagesverlauf aller Einträge, Erfassen von Trinken, Mahlzeiten, Medikamenten, Tags, Nacht-Einträgen, Symptomen, Reaktionen und Vitals – auch per Tastatur (`1`–`8`, `←`/`→`, `H`) und Befehlspalette (`Strg+K`)
- **Symptome** – Katalog mit gut 30 MCAS-typischen Symptomen nach Organsystem (Haut, Magen-Darm, Herz-Kreislauf, Atemwege, Neuro, Bewegungsapparat, Allgemein), umbenennbar, erweiterbar; Erfassen per Klick-Chips mit Schwere leicht/mittel/schwer und Beginn-Uhrzeit. Alte Symptom-Tags aus der App lassen sich einem Symptom zuordnen
- **Reaktionen** – Schübe mit Beginn/Ende und Grad 1–4, **Vorgeschichte** der 24/48/72 Stunden davor (Mahlzeiten mit Histamin-/Liberator-/Reste-Markierung, Tags, Medikamente, Schlaf) mit Verdachts-Auslösern per Klick und ab Grad 3 die **Notfall-Labor-Checkliste** (Tryptase-Zeitfenster, Basiswert, Urin)
- **Analyse** – welche Lebensmittel, Eigenschaften (histaminreich, Liberator, DAO-Hemmer), Zubereitungen und Tags gehen Reaktionen häufiger voraus als vergleichbare Mahlzeiten zur selben Tageszeit? Mit Rohzahlen („23 von 25, erwartet 5“), Unsicherheitsbereich, Latenzprofil (0–2 h bis 72 h), Warnung bei gemeinsam gegessenen Kandidaten und einem Zufallstest, der Fehlalarme auf etwa 5 % begrenzt. Dazu gute vs. schlechte Tage (Stress, Schlaf, wenig getrunken …) und Zusammenhänge zwischen Tageswerten. Nach schweren Reaktionen heißt es „mit Arzt besprechen“ statt „austesten“ – Methode in [docs/analysis.md](docs/analysis.md)
- **Versuche** – ein paar Tage am Stück etwas anders machen: ein Lebensmittel dazu, ein neues Mittel, eine andere Dosis, ein Mittel weglassen oder etwas im Alltag. Der Versuch zählt jeden Tag von selbst; mit einem Medikament steht er neben der Dauermedikation, die danach wieder gilt wie vorher. Verglichen werden Energie, Durst, Nacht und Beschwerden mit den zwei Wochen davor und danach, gemessen daran, wie stark die eigenen Tage sonst schwanken. Das Ergebnis heißt „insgesamt schlechter als sonst“ oder „kein klarer Unterschied“ und nennt nie eine Ursache; Wiederholungen rechnet es zusammen. Das Urteil setzt immer der Mensch, in den Katalog kommt es erst auf Klick; nach schweren Reaktionen nur mit der Bestätigung, dass es ärztlich besprochen ist
- **Austest in Stufen** – vom Verdacht zur Gewissheit: Assistent für strukturierte Austests (Kandidaten der Analyse oder jedes Lebensmittel, Vorlagen mit frei änderbaren Stufen), prüft Vorbedingungen (stabile Tage, Medikamentenwechsel, Karenz), schlägt je Stufe aus Symptomen und Reaktionen ein Ergebnis vor, zeigt Störfaktoren und wie oft zur gleichen Uhrzeit ohnehin eine Reaktion beginnt, empfiehlt den Abbruch ab einer Reaktion und macht einen Urteilsvorschlag. Urteil und Verträglichkeits-Status setzt immer der Mensch; nach schweren Reaktionen nur mit ausdrücklicher Bestätigung „mit Arzt besprochen, unter Aufsicht“ – samt Notruf-Hinweis
- **Dauermedikation** – was regelmäßig genommen wird, einmal einrichten wie einen Dauerauftrag: Dosis, Uhrzeiten, täglich oder alle N Tage, seit wann. Es zählt dann jeden Tag ohne Eintragen als genommen; im Tagebuch steht jede Einnahme an ihrer Uhrzeit, grau, solange sie noch kommt, und ein Klick genügt für das, was ausgelassen wurde oder eine andere Dosis hatte, oder zum Pausieren. Ein- und ausschalten, pausieren bis zu einem Tag, eine andere Dosis für eine Weile, beenden. Vorschläge aus der Einnahme-Historie, Einnahmetreue pro Woche und Tag, **Vorher/Nachher** von Reaktionen, Symptomlast und Energie je Änderung mit ehrlichem Unsicherheitsbereich und Hinweisen (Regression zur Mitte, andere Änderungen, unterschiedlich oft eingetragen, geringe Aussagekraft); die Phasen geben der Analyse ihre Vergleichsblöcke
- **Labor & Dokumente** – Laborwerte genau wie im Befund (Wert, „< 1,0“ oder „negativ“, Einheit, Referenz) mit Katalog MCAS-typischer Tests (Tryptase, Histamin, N-Methylhistamin, 11β-PGF2α, PGD2, LTE4, DAO, IgE, CRP, Blutbild …), ganzer Befund in einem Rutsch, Verlauf je Test mit Referenzband; **Tryptase-20 %+2-Regel** mit sichtbarer Formel, nächstem symptomfreien Basiswert, Abnahmezeitpunkt zur Reaktion und ehrlichen Hinweisen (Rechenhilfe, keine Diagnose). Arztbriefe als PDF und Fotos von Hautreaktionen per Ziehen und Ablegen, Galerie mit Vorschaubildern, verknüpft mit Tag, Reaktion oder Austest; Fotos werden nie automatisch ausgewertet
- **Vitals & Stehtest** – Puls, Blutdruck und SpO2 nach Körperlage, Ruhewerte je Tag (ohne Messungen während einer Reaktion) als Verlauf, in Trends, Tabelle und Zusammenhängen (z. B. „Trinkmenge am Vortag → Ruhepuls“). **Stehtest** (NASA-Lean oder Schellong) geführt mit Sicherheits-Checkliste, Countdown, Ton je Minute, Messplan für Pulsoximeter und Blutdruckgerät, Beschwerden je Minute und jederzeit „Abbrechen & hinlegen“ – oder aus der Praxis nachgetragen. Auswertung als Puls- und Blutdruck-Befund mit Zahlen und Konsens-Regel („entspricht dem Puls-Kriterium“, nie eine Diagnose), Rahmenbedingungen aus dem Tagebuch
- **Arztbericht** – für einen Zeitraum (1/3/6/12 Monate oder frei) ein druckfertiger A4-Bericht zum Ausdrucken oder „Als PDF speichern“: Profil-Kopf, eigene Anliegen für den Termin, Kennzahlen mit Wochen-Diagramm und Ruhewerten, Symptome nach Organsystem, Reaktionen mit Grad, Akut-Medikation und Tryptase-Regel, Medikamente und Therapiephasen mit Einnahmetreue, Laborwerte, Auslöser-Hinweise („verdächtig“, nachrangig „beobachten“) mit Austest-Ergebnissen und Versuchen, Lebensmittel nach eigener Einstufung, Stehtests und ausgewählte Fotos – Abschnitte per Häkchen, in derselben vorsichtigen Wortwahl wie die App
- **Notfallausweis** – Profil mit Diagnosen (gesichert oder Verdacht), Notfallmedikation und Dosis laut ärztlichem Plan, Notfallplan, Unverträglichkeiten inklusive Hilfsstoffen, Hinweisen für Narkose und Kontrastmittel, Kontakten und Ärztinnen/Ärzten – alles selbst eingetragen, die App schlägt weder Diagnosen noch Dosen vor. Gedruckt als Scheckkarte (85,6 × 54 mm, vorne/hinten zum Falten) plus A6-Beiblatt mit allem, Überschriften Deutsch/Englisch; selbst erstellt, keine ärztliche Bescheinigung
- **Übersicht** – die letzten 7 Tage gegen die Vorwoche (Energie, Reaktionen, Symptomlast, Trinkmenge, Aufwachen), aktiver Austest, aktuelle Hinweise der Analyse, letzte Reaktionen
- **Tabelle** – jeder Tag eine Zeile wie in der alten Tabellenkalkulation, Check-in-Werte direkt in der Zelle bearbeiten, Spalten ein-/ausblendbar, Symptomlast und Reaktionen pro Tag
- **Trends** – Energie, Symptomlast & Reaktionen, Trinkmenge (Tag + Nacht), nächtliches Aufwachen, Gewicht, Urin, Ruhepuls und Blutdruck – mit 7-Tage-Mittel, Therapiewechseln, Versuchen und Austests
- **Lebensmittel & Medikamente** – Histamin-Einschätzung (0–3), Liberator, DAO-Hemmer, Verträglichkeits-Status, wie oft gegessen und wie oft danach eine Reaktion kam, Versuche und letzter Austest; übliche Mahlzeiten, einmal gemerkt und mit einem Klick eingetragen; Medikamenten-Art, Bei-Bedarf, Präparat und Hilfsstoffe
- **Import aus der App** – Backup (`.db`) oder CSV-Export (`.zip`); erneutes Importieren gleicht ab: Änderungen im Web bleiben erhalten, Löschungen auf dem Handy kommen an, ein versehentlich älteres Backup wird erkannt; Modus „Nur ergänzen“ für alte Aufzeichnungen im App-Format (fügt nur hinzu, Katalogeinträge werden über den Namen zugeordnet)
- **Export** – CSV im App-Format (wieder in die App importierbar) und Gesamtexport (Datenbank + CSV mit allen Feldern + Fotos und Dokumente)
- **Backups** – Datenbank automatisch jede Nacht (14 Tage / 8 Wochen / 12 Monate), vor jedem Import, jeder Wiederherstellung und jedem Update, das die Datenbank ändert; Download und Wiederherstellung in der Web-App. Fotos und Dokumente liegen in `./data/files` und werden mit dem ganzen `./data` gesichert
- **Geräte** – Handy per QR-Code koppeln (Einmal-Code, 10 Minuten), jedes Gerät einzeln trennen; gekoppelte Geräte erfassen und sehen alles, dürfen aber nicht importieren, Backups oder den Gesamtexport laden, wiederherstellen oder das Passwort ändern. Was ein anderes Gerät oder ein anderer Tab einträgt, erscheint sofort (Live-Aktualisierung). Handys mit eigener Datenbank gleichen sich mit dem Server ab: Über widersprüchliche Änderungen entscheidet die Person am Handy, nie der Server; vor dem ersten Senden eines Geräts entsteht ein Backup
- **API** – dokumentiert als OpenAPI 3.1 unter `/api/openapi.json` ([docs/openapi.json](docs/openapi.json)); Einträge mit eigener ID lassen sich gefahrlos wiederholen, Änderungen von zwei Geräten werden feldweise zusammengeführt
- Deutsch/Englisch, Hell/Dunkel im Teal-Design der App, keine externen Anfragen, keine Telemetrie

Geplant: native Android-App als Client dieses Servers (auch ohne Server nutzbar), KI-Auswertung mit eigenem Endpunkt (Cloud oder lokal) – siehe [Roadmap](#roadmap).

| Analyse | Übersicht |
|---|---|
| ![Analyse](docs/screenshots/analysis.png) | ![Übersicht](docs/screenshots/overview.png) |
| **Abendfrage & übliche Mahlzeiten** | **Dunkelmodus** |
| ![Abendfrage](docs/screenshots/evening.png) | ![Tagebuch im Dunkelmodus](docs/screenshots/journal-dark.png) |
| **Reaktionen** | **Zusammenhänge** |
| ![Reaktionen](docs/screenshots/reactions.png) | ![Zusammenhänge](docs/screenshots/correlations.png) |
| **Versuche** | **Versuch starten** |
| ![Versuche](docs/screenshots/trial.png) | ![Versuch starten](docs/screenshots/trial-start.png) |
| **Austest in Stufen** | **Dauermedikation** |
| ![Austest in Stufen](docs/screenshots/challenge.png) | ![Dauermedikation](docs/screenshots/therapy.png) |
| **Labor & Tryptase-Regel** | **Dokumente & Fotos** |
| ![Labor](docs/screenshots/labs.png) | ![Dokumente und Fotos](docs/screenshots/files.png) |
| **Vitals** | **Stehtest** |
| ![Vitals](docs/screenshots/vitals.png) | ![Stehtest](docs/screenshots/stand-test.png) |
| **Arztbericht** | **Notfallausweis** |
| ![Arztbericht](docs/screenshots/report.png) | ![Notfallausweis](docs/screenshots/emergency-card.png) |
| **Gerät koppeln** | **Geräte** |
| ![Gerät koppeln](docs/screenshots/devices-pairing.png) | ![Geräte](docs/screenshots/devices.png) |
| **Tabelle** | **Trends** |
| ![Tabelle](docs/screenshots/table.png) | ![Trends](docs/screenshots/trends.png) |

## Wichtiger Hinweis

MCAS Tracker ist ein privates Tagebuch- und Auswertungswerkzeug, **kein Medizinprodukt**. Es stellt keine Diagnosen und ersetzt keine ärztliche Beratung. Die Analyse zeigt Hinweise und Zusammenhänge in den eigenen Daten, keine Beweise – Austests und Therapieänderungen bitte nur in Absprache mit deiner Ärztin oder deinem Arzt, nach schweren Reaktionen nur unter ärztlicher Aufsicht. Den Stehtest nur mit einer zweiten Person und einer Liege direkt daneben machen, nach früheren Ohnmachten oder bei Herzerkrankungen nur nach ärztlicher Rücksprache. Arztbericht und Notfallausweis sind selbst erstellt und keine ärztliche Bescheinigung; Notfallmedikation und Dosis gehören aus dem ärztlichen Notfallplan übernommen. Bei Anzeichen einer Anaphylaxie sofort den Notruf **112** wählen.

## Installation

Voraussetzung: Docker mit Compose (Homelab, NAS, Raspberry Pi 4/5 – `amd64` und `arm64`). Das Image ist öffentlich, eine Anmeldung bei der Registry ist nicht nötig.

1. **`docker-compose.yml` anlegen** (liegt auch im Repo):

   ```yaml
   services:
     mcas:
       image: ghcr.io/kaleb233/mcas-backend:latest
       container_name: mcas-tracker
       restart: unless-stopped
       ports:
         - "8420:8420"
       volumes:
         - ./data:/data
       environment:
         TZ: Europe/Berlin
   ```

2. **Starten**

   ```bash
   docker compose up -d
   ```

   Dann `http://<server>:8420` öffnen, Konto anlegen, unter *Einstellungen → Daten* das App-Backup importieren.

Ohne Registry geht es auch: Repository klonen, in der Compose-Datei `build: .` statt `image:` verwenden und `docker compose up -d --build` ausführen.

**Update:** `docker compose pull && docker compose up -d` – Datenbank-Migrationen laufen beim Start automatisch. Vorher legt der Server selbst ein Backup an (`data/backups/…-pre-update.db`); gelingt das nicht, startet er nicht und lässt die Datenbank unverändert. Zurück zur vorigen Version: [docs/deployment.md](docs/deployment.md#updates).

### Konfiguration

| Variable | Standard | Bedeutung |
|---|---|---|
| `TZ` | `UTC` | Zeitzone (für Tagesgrenzen und die nächtliche Backup-Zeit) |
| `PUID` / `PGID` | `1000` | Benutzer/Gruppe, dem `./data` gehören soll |
| `MCAS_PORT` | `8420` | Port im Container |
| `MCAS_BACKUP_TIME` | `03:30` | Uhrzeit des automatischen Backups |
| `MCAS_AUTO_BACKUPS` | `true` | automatische Backups an/aus |
| `MCAS_TRUST_PROXY` | `false` | `X-Forwarded-*` eines Reverse Proxys auswerten |
| `MCAS_SECURE_COOKIES` | automatisch | Session-Cookie nur über HTTPS senden |
| `MCAS_MAX_UPLOAD_MB` | `512` | maximale Größe von Import-/Backup-Uploads |
| `MCAS_MAX_FILE_MB` | `25` | maximale Größe eines Fotos oder Dokuments |
| `MCAS_BASE_URL` | – | Adresse, unter der das Handy den Server erreicht (steht im QR-Code zum Koppeln; Standard: die Adresse im Browser) |

Zugriff von unterwegs am besten über WireGuard/VPN oder einen Reverse Proxy mit HTTPS – Details in [docs/deployment.md](docs/deployment.md).

### Daten & Backups

Alles liegt in `./data`:

- `mcas.db` – die Datenbank (SQLite)
- `backups/` – automatische und manuelle Backups der Datenbank (`mcas-<datum>-<art>.db`)
- `files/` – Fotos und Dokumente (je Inhalt einmal gespeichert), `cache/` – Vorschaubilder (dürfen fehlen)

Wiederherstellen: *Einstellungen → Backups → Wiederherstellen* (vorher wird automatisch ein Sicherheits-Backup angelegt) oder eine heruntergeladene Backup-Datei hochladen. Die Backups enthalten nur die Datenbank – damit Fotos und Dokumente einen Plattenausfall überstehen, das ganze `./data` sichern. Gelöschte Dateien sind sofort weg.

## Entwicklung

```bash
./gradlew :server:run                          # Server auf :8420 (Daten in ./data)
cd web && npm install && npm run dev           # Web-App auf :5173, /api wird an :8420 weitergeleitet
```

Tests:

```bash
./gradlew :core:test :server:test             # Kern und Server (inkl. Prüfung von TS-Typen und OpenAPI)
cd web && npm run typecheck && npm test        # Web
cd web && npm run build && npm run e2e         # Ende-zu-Ende mit Playwright (braucht ./gradlew :server:installDist)
```

Die TypeScript-Typen der API (`web/src/api/types.gen.ts`) werden aus den Kotlin-DTOs erzeugt:

```bash
UPDATE_TS_TYPES=1 ./gradlew :server:test --tests '*TsTypesTest*'
UPDATE_OPENAPI=1 ./gradlew :server:test --tests '*OpenApiTest*'    # docs/openapi.json
```

DTOs, Endpunkt-Beschreibungen und gemeinsame Regeln liegen im Modul `core`, das sich Server und mobiler Client teilen.

Testdaten (`fixtures/`) erzeugt `python3 fixtures/make_fixture.py` – ein App-Backup mit 120 Tagen realistischer Daten.

Weitere Dokumentation:

| Dokument | Inhalt |
|---|---|
| [docs/roadmap.md](docs/roadmap.md) | Produktplan, Stand, nächste Schritte, bekannte Grenzen |
| [docs/architecture.md](docs/architecture.md) | Aufbau von Server und Web-App |
| [docs/adr/](docs/adr/README.md) | Grundsatzentscheidungen mit Begründung |
| [docs/analysis.md](docs/analysis.md) | Methodik der Auslöser-Analyse und der Versuche, Labor-Einheiten und Tryptase-Regel, Ruhewerte und Stehtest |
| [docs/ai.md](docs/ai.md) | Konzept der optionalen KI-Auswertung |
| [docs/testing.md](docs/testing.md) | Tests und synthetische Testdaten |
| [CONTRIBUTING.md](CONTRIBUTING.md) | Mitwirken |
| [docs/openapi.json](docs/openapi.json) | die REST-API als OpenAPI 3.1 (erzeugt) |
| [CLAUDE.md](CLAUDE.md) | kompaktes Projektgedächtnis für Claude Code |

## Roadmap

- [x] **Phase 0** – Fundament: Container, Login, Backups, CI mit Multi-Arch-Image
- [x] **Phase 1** – Daten rein & sehen: Import/Export, Tagebuch, Tabelle, Trends, Kataloge
- [x] **Phase 2** – Analyse-Kern: Symptome & Reaktionen, Trigger-Kandidaten mit Latenzprofil, gute vs. schlechte Tage, Korrelationen, Übersicht
- [ ] **Phase 2c – KI-Auswertung (optional)** – eigenen OpenAI-kompatiblen Endpunkt anbinden: große Anbieter (OpenAI, Anthropic, Gemini, Mistral, OpenRouter) oder lokal (Ollama, LM Studio, llama.cpp, vLLM). Opt-in, datensparsam, die KI rechnet und schreibt nie selbst – Konzept in [docs/ai.md](docs/ai.md)
  - [ ] Stufe 1 – erklären: Analyse in Alltagssprache, Schub-Nachbesprechung (Vorgeschichte, „Fass läuft über“, Tryptase-Zeitfenster), Wochenrückblick, Datenqualität-Tipps
  - [ ] Stufe 2 – Vorschläge zum Bestätigen: Auslöser aus Notizen, Lebensmittel-Eigenschaften und Dubletten, Hilfsstoff-Check bei Medikamenten
  - [ ] Stufe 3 – Gespräch & Entwürfe (mit Phase 4): „Frag deine Daten“, Arzttermin vorbereiten, Austest-Assistent, Notfallausweis-Text
- [ ] **Phase 3** – Native Android-App: Client dieses Servers, standalone oder mit Abgleich, später mit Erfassen per Sprache und Foto
  - [x] 3a – Server-Grundlagen: gemeinsamer Kern, OpenAPI, Geräte koppeln, wiederholungsfeste Writes, Live-Aktualisierung (#12)
  - [x] 3b – App-Gerüst und Design-System (Freigabe per Screenshots)
  - [x] 3c – Client-Modus: erfassen, ansehen, Kataloge, Notfallausweis
  - [x] 3d – Standalone: eigene Datenbank auf dem Handy mit Backups, ohne Server
  - [x] 3e – Abgleich zwischen Handy und Server, auch mit Daten, die bisher nur auf dem Handy waren
  - [x] 3f – Einfacher erfassen: Energie jeden Tag mit Erinnerung, Dauermedikation, „Alles wie immer“ mit üblichen Mahlzeiten und Versuche
  - [ ] 3g – Sehen, was war, und festhalten, wann es losgeht: Kurven, Reaktion mit einem Tipp und Auslöser-Hinweise in der App, auch ohne Server
- [x] **Phase 4a** – Austesten und Therapiephasen: Assistent mit Sicherheitsregeln, Adhärenz, Vorher/Nachher, Phasen als Vergleichsblöcke der Analyse
- [x] **Phase 4b** – Labor & Dokumente: Laborwerte wie im Befund, Tryptase-Regel, PDFs und Fotos mit Vorschaubildern
- [x] **Phase 4c** – Vitals & Stehtest: Ruhewerte nach Körperlage, geführter oder nachgetragener Stehtest mit Puls- und Blutdruck-Befund
- [x] **Phase 4d** – Arztbericht & Notfallausweis: druckfertiger Bericht für einen Zeitraum, Scheckkarte plus Beiblatt aus dem selbst eingetragenen Profil
- [ ] **Phase 5** – Health Connect, Erinnerungen, erweiterte Modelle

## Lizenz

[GNU Affero General Public License v3.0](LICENSE) (`AGPL-3.0-only`). Kurz: frei nutzbar, veränderbar und weitergebbar. Wer eine veränderte Version für andere betreibt – auch nur als Web-Dienst – muss deren Quellcode unter derselben Lizenz zugänglich machen.

Sicherheitslücken bitte nicht als öffentliches Issue melden, sondern wie in [SECURITY.md](SECURITY.md) beschrieben.
