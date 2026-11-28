# 0001 – Ein Container, SQLite, Single-User

- **Status:** angenommen
- **Datum:** 26.11.2026

## Kontext

Gewünscht war ein Betrieb „wie Actual Budget oder Paperless-ngx“: im eigenen Homelab, in wenigen Schritten installiert
und leicht zu sichern. Es gibt genau eine Person, die das Werkzeug nutzt, und die Daten sind Gesundheitsdaten. Die
ursprüngliche Roadmap der App sah Ktor mit PostgreSQL vor.

## Entscheidung

- Ein Docker-Image (amd64 + arm64) mit einem `/data`-Volume; SQLite im WAL-Modus.
- Ein Konto, angelegt im Setup-Assistenten beim ersten Start.
- Genau eine Schreibverbindung mit `BEGIN IMMEDIATE` plus Lese-Pool (`db/Database.kt`).
- Backups per `VACUUM INTO`, Aufbewahrung 14 Tage / 8 Wochen / 12 Monate, zusätzlich automatisch vor jedem Import und
  jeder Wiederherstellung (`backup/`).

## Konsequenzen

- Installation in zwei Schritten, Sicherung heißt Ordner kopieren, keine Datenbank-Administration; läuft auch auf einem
  Raspberry Pi.
- Kein Mehrbenutzerbetrieb; Schreibzugriffe sind serialisiert – für eine Person ohne Belang.
- Eine Wiederherstellung ersetzt die Datei und wechselt die Server-Epoche (`SettingsStore.ensureEpoch`), damit spätere
  Clients einen Rücksprung erkennen.

## Verworfen

PostgreSQL in eigenem Container: mehr Betrieb ohne Nutzen für eine Person.
