# Mitwirken

Danke fürs Interesse! Der MCAS Tracker Server ist ein Einzelprojekt für den Eigenbedarf, öffentlich unter
[AGPL-3.0](LICENSE). Fehlerberichte und Vorschläge sind willkommen; für größere Änderungen bitte vorher ein Issue
aufmachen. **Keine echten Gesundheitsdaten** in Issues, Pull Requests, Tests oder Screenshots.

Sicherheitslücken bitte nicht öffentlich melden, sondern wie in [SECURITY.md](SECURITY.md) beschrieben.

## Entwicklungsumgebung

Voraussetzungen: JDK 21, Node 22.

```bash
./gradlew :server:run                       # Server auf :8420 (Daten in ./data)
cd web && npm ci && npm run dev             # Web-App auf :5173, /api wird an :8420 weitergeleitet
python3 fixtures/make_fixture.py            # synthetische Testdaten neu erzeugen (App-Backup + CSV-Export)
```

## Tests

```bash
./gradlew :core:test :server:test
cd web && npm run typecheck && npm test
./gradlew :server:installDist && cd web && npm run build && npx playwright test
```

Mehr dazu, welche Tests was absichern, in [docs/testing.md](docs/testing.md).

## Konventionen

- Code, Kommentare und Commit-Messages auf Englisch; Commits als Conventional Commits (`feat:`, `fix:`, `docs:`, `test:`,
  `chore:`, `ci:`). Kommentare nur, wenn das „Warum“ nicht offensichtlich ist.
- Texte der Oberfläche nur über `web/src/i18n/de.ts` **und** `en.ts`.
- DTO geändert → `UPDATE_TS_TYPES=1 ./gradlew :server:test --tests '*TsTypesTest*'`; Endpunkt geändert →
  `UPDATE_OPENAPI=1 ./gradlew :server:test --tests '*OpenApiTest*'`.
- Die REST-API ist der Vertrag mit den Clients: DTOs und Endpunkt-Beschreibungen liegen im Modul `core` (reines
  Kotlin/JVM, nur Java-17-APIs, kein Ktor/JDBC – die Android-App nutzt es mit); Routen nur über `serve(endpoint)`.
- Datenbank: neue Migration als neue Datei `V<n>__name.sql`, bestehende nie ändern; nie hart löschen (Tombstones),
  jeder Schreibzugriff über `RowStore.put`. Hintergrund in [docs/adr/](docs/adr/README.md).
- Analyse: Änderungen an der Methode müssen die Null-Kalibrierung in `AnalysisTest` bestehen und in
  [docs/analysis.md](docs/analysis.md) dokumentiert werden.

## Pull Requests

- Gegen `main`, mit grüner CI (Server-Tests, Web-Checks, E2E, Docker-Smoke-Test).
- Ein Merge auf `main` baut automatisch das Image `ghcr.io/kaleb233/mcas-backend` (`latest` und `v0.0.N`) und ein Release.
- Beiträge stehen unter derselben Lizenz (AGPL-3.0-only).

## Orientierung

| Dokument | Inhalt |
|---|---|
| [docs/architecture.md](docs/architecture.md) | Aufbau von Server und Web-App |
| [docs/adr/](docs/adr/README.md) | Grundsatzentscheidungen mit Begründung |
| [docs/roadmap.md](docs/roadmap.md) | Stand, nächste Schritte, bekannte Grenzen |
| [docs/analysis.md](docs/analysis.md) | Methodik der Auslöser-Analyse |
| [CLAUDE.md](CLAUDE.md) | kompaktes Projektgedächtnis (auch für Claude Code) |

Hinweis: Das Projekt ist kein Medizinprodukt und ersetzt keine ärztliche Beratung.
