# Architekturentscheidungen (ADRs)

Kurze Protokolle der Grundsatzentscheidungen: Kontext, Entscheidung, Konsequenzen. Neue Entscheidung = neue Datei mit
der nächsten Nummer; eine überholte Entscheidung bekommt den Status „ersetzt durch 00xx“, statt gelöscht zu werden.

| Nr. | Entscheidung | Datum |
|---|---|---|
| 0001 | [Ein Container, SQLite, Single-User](0001-single-container-sqlite.md) | 26.11.2026 |
| 0002 | [Schlanke JDBC-Schicht mit Tabellen-Registry statt ORM](0002-jdbc-table-registry.md) | 26.11.2026 |
| 0003 | [Spiegeltabellen im App-Schema, Import per 3-Wege-Abgleich](0003-mirror-tables-three-way-import.md) | 26.11.2026 (Modus „Nur ergänzen“: 28.11.2026) |
| 0004 | [Nie hart löschen: Tombstones, change_log, baseRev](0004-tombstones-changelog-baserev.md) | 26.11.2026 |
| 0005 | [Web-Stack und Typvertrag](0005-web-stack.md) | 26.11.2026 |
| 0006 | [Was als Reaktion zählt](0006-reaction-definition.md) | 26.11.2026 |
| 0007 | [Analyse-Methodik: geschichteter Vergleich und Tages-Verschiebetest](0007-analysis-method.md) | 26.11.2026 |
| 0008 | [Sicherheitsregeln für Hinweise](0008-safety-rules.md) | 26.11.2026 |
| 0009 | [Die App wird Client des Backends, Sync pausiert](0009-app-becomes-client.md) – ersetzt durch 0016 | 26.11.2026 |
| 0010 | [KI nur optional über OpenAI-kompatible Endpunkte](0010-optional-ai.md) | 26.11.2026 |
| 0011 | [Öffentlich unter AGPL-3.0](0011-public-agpl.md) | 28.11.2026 |
| 0012 | [Austesten und Therapiephasen: Vorschlag statt Automatik](0012-challenges-therapy-phases.md) | 28.11.2026 |
| 0013 | [Labor und Dateien: Werte wie im Befund, Dateien content-adressiert](0013-labs-files.md) | 29.11.2026 |
| 0014 | [Vitals und Stehtest: Ruhewerte abgeleitet, zwei Befunde statt Urteil](0014-vitals-stand-test.md) | 29.11.2026 |
| 0015 | [Arztbericht und Notfallausweis: Druckseiten im Browser, Profil selbst eingetragen](0015-doctor-report-emergency-card.md) | 29.11.2026 |
| 0016 | [Mobiler Client: nativ, drei Modi, API als Vertrag, gemeinsamer Kern](0016-mobile-client.md) | 29.11.2026 |
| 0017 | [Geräte koppeln und Geräte-Token](0017-device-pairing.md) | 29.11.2026 |
| 0018 | [Writes für Clients: Client-IDs, Idempotenz, feldweiser Merge, Live-Aktualisierung](0018-client-writes.md) | 29.11.2026 |
| 0019 | [Mobile Gestaltung: Design-System aus der Web-App, Freigabe per Screenshots](0019-mobile-design.md) | 29.11.2026 |
| 0020 | [Versionen von App und Server: API-Revision und gemeinsame Protokoll-Regeln](0020-api-revisions.md) | 30.11.2026 |
| 0021 | [Standalone: eigene Datenbank auf dem Handy, gemeinsame Logik in `core`](0021-standalone-core.md) | 03.12.2026 |
| 0022 | [Abgleich: Handy mit eigener Datenbank und Server](0022-sync.md) | 24.12.2026 |
| 0023 | [Dauermedikation: der Plan zählt, nicht die einzelne Einnahme](0023-standing-medication.md) | 25.12.2026 |
| 0024 | [Alles wie immer: die Abendantwort und übliche Mahlzeiten](0024-evening-answer-usual-meals.md) | 25.12.2026 |
| 0025 | [Versuche: ein paar Tage anders, verglichen mit den Tagen davor und danach](0025-trials.md) | 25.12.2026 |
| 0026 | [Auslöser-Analyse im gemeinsamen Kern](0026-analysis-in-core.md) | 26.12.2026 |
| 0027 | [Reaktion mit einem Tipp: erst festhalten, dann zuordnen](0027-one-tap-reaction.md) | 26.12.2026 |

Vorlage:

```markdown
# 00xx – Titel

- **Status:** angenommen | ersetzt durch 00yy
- **Datum:** TT.MM.JJJJ

## Kontext
## Entscheidung
## Konsequenzen
```
