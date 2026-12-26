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

Alles im Einzelnen: `docs/structure.md`.

```
core/        geteilt mit der App: api/ (DTOs, Endpunkte, Protokoll), store/ (SQL-Schnittstelle, Tabellen, RowStore), service/ (Operations und
             alles, was Server und Handy beantworten), analysis/ (Reaktionen, Auslöser, Tage, Versuche, Sicherheit), sync/, merge/, Rules, Ids
core/src/main/resources/db/migration/   V1 … V11 (Flyway und Migrations.SCRIPTS)
core/src/testFixtures/                  Verträge für jede Datenbank: CoreContract, SyncContract, FindingsContract
server/      Application (Verdrahtung), db/, web/ (Routen, Live-Ereignisse), auth/, api/ (nur Server-Funktionen), analysis/ (Therapie, Austeste,
             Zusammenhänge, Labor), importexport/, files/, backup/, typegen/
web/src/     api, components, features/<bereich>, i18n/{de,en}.ts, lib
fixtures/    make_fixture.py: erfundenes Tagebuch über 120 Tage mit eingebauten Auslösern
```

## Regeln für alles

- **Sicherheit (ADR 0008):** nie den Verträglichkeits-Status automatisch setzen, keine Diagnosen, keine Dosis vorschlagen; Grad ≥ 3, Atemwege oder
  Kreislauf → „mit Arzt besprechen“. Über Ergebnisse nie „positiv“, „negativ“, „normal“ oder „unauffällig“, und „nach“ statt „durch“.
- **Gemeinsamer Kern** ([ADR 0021](docs/adr/0021-standalone-core.md)): Endpunkte, die auch das Handy beantwortet
  (Tagebuch, Tage, Reaktionen, Kataloge, Profil, Vitals, Dauermedikation, Versuche, Auslöser), gehören in `service/Operations`
  – der Server registriert sie von dort, die App ruft sie lokal; das Client-Szenario in den Test-Fixtures muss jeden
  aufrufen. Regeln, die beide brauchen, nur in `core`; `core` bekommt Uhr und Zeitzone übergeben. Nur der Server:
  Konto, Geräte, Live-Ereignisse, Zusammenhänge, Vorher/Nachher, Vorschläge für die Dauermedikation, Austeste, Labor, Dateien,
  Stehtest, Berichte, Import/Export, Backups.
- **Jeder Schreibzugriff über `RowStore.put`** innerhalb `db.write { }` → schreibt `change_log` (dessen Key = neue `rev`).
- **Nie hart löschen** – immer `RowStore.tombstone`. Kataloge: archivieren (`isActive=false`); Löschen nur wenn unbenutzt
  (neue Verweise in `References` eintragen – auch Listen wie den Verdacht der Reaktionen –, sonst ist ein benutzter Eintrag
  löschbar; beim Ändern einer Reaktion prüft der Server nur neu hinzugekommene Verdachts-IDs). `EntryService.delete` setzt optionale
  Verweise lebender Zeilen auf die gelöschte Zeile auf `null` (generisch über `TableSpec.fks`); der Import nicht.

## Regeln je Thema

Sie laden von selbst, sobald eine passende Datei gelesen wird. Wer Dateien nur mit `sed` oder Skripten ändert, liest sie vorher selbst.

| Datei in `.claude/rules/` | Thema |
|---|---|
| `database.md` | Tabellen, IDs, Migrationen, Import |
| `api.md` | Endpunkte, Versionen, Geräte, Writes für Clients, Live-Ereignisse |
| `sync.md` | Abgleich |
| `analysis.md` | Reaktionen, Auslöser, gute und schlechte Tage, Vorher/Nachher |
| `trials.md` | Versuche, Austeste, Sicherheit |
| `standing-medication.md` | Therapiephasen, Dauermedikation |
| `evening.md` | Abendantwort, übliche Mahlzeiten |
| `labs-files.md` | Labor, Dokumente, Fotos |
| `vitals.md` | Ruhewerte, Stehtest |
| `reports.md` | Profil, Arztbericht, Notfallausweis, Druck |
| `web.md` | Web-App |
| `tests.md` | Tests |

Eine neue Regel kommt dorthin, wo sie gebraucht wird, und nur dann hierher, wenn sie überall gilt.

## Konventionen

- **Öffentliches Repo:** niemals echte Gesundheitsdaten, Backups, Exporte, `data/`-Inhalte, Tokens oder Passwörter
  committen. Fixtures, Testdaten und Screenshots nur synthetisch (`fixtures/make_fixture.py`).
- Sprache im Code: Englisch. UI-Texte nur über `web/src/i18n/de.ts` **und** `en.ts` (en ist gegen de typisiert).
- Commits: Englisch, conventional commits (feat/fix/ci/docs/test/chore).
- Kommentare nur für nicht-offensichtliches „Warum“.
- DTO geändert → `UPDATE_TS_TYPES=1 ./gradlew :server:test --tests '*TsTypesTest*'`; DTO oder Endpunkt geändert →
  `UPDATE_OPENAPI=1 ./gradlew :server:test --tests '*OpenApiTest*'` (CI schlägt sonst fehl).
- Verhalten der Client-Endpunkte geändert (gewollt) → `UPDATE_GOLDEN=1 ./gradlew :server:test --tests '*GoldenTest*'
  --tests '*CoreContractTest*'` schreibt die drei Golden-Dateien neu (HTTP-Szenario des Servers und die beiden Transkripte in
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

- Regex in `core`: `{` und `}` immer escapen (außer in Quantoren wie `{4}`) – Android kompiliert Muster mit ICU und
  lehnt ein einzelnes `}` ab, die JVM nicht; fiel erst im Emulator-Test der App auf (`AndroidRegexTest` prüft es).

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
- [ ] **Phase 3g – Sehen, was war, und festhalten, wann es losgeht** (Plan freigegeben 26.12.2026): 3g-1 Kurven in der App ✓
  (kaleb233/mcas-app-android#14), 3g-2 Reaktion mit einem Tipp in der App (kaleb233/mcas-app-android#15, ADR 0027), 3g-3 Auslöser-Analyse in
  `core` ✓ (#24, ADR 0026), 3g-4 Auslöser-Hinweise in der App – Stand in `docs/roadmap.md`
- [ ] Phase 2c – KI-Auswertung, optional (`docs/ai.md`)
- [ ] Phase 5 – Health Connect, Erinnerungen, multivariate Modelle
