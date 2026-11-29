# 0009 – Die App wird Client des Backends, Sync pausiert

- **Status:** überholt (29.11.2026) – der mobile Client ist in der [Roadmap unter Phase 3](../roadmap.md) entschieden;
  eine neue ADR folgt mit Phase 3
- **Datum:** 26.11.2026

## Kontext

Die bestehende Android-App hat keinen Netzwerk-Code. Ein Sync hätte eine Härtung der App (Schema-Export, UUIDv5 für
Tageslogs, Archiv statt Löschen, kein `REPLACE`) und ein Outbox-Protokoll erfordert ([sync-protocol.md](../sync-protocol.md)).
Der Nutzer will die App voraussichtlich neu als Client dieses Backends schreiben (noch nicht endgültig).

## Entscheidung

- App-Härtung und Outbox-Sync sind pausiert; die alte App bleibt Datenquelle (Backup → Import).
- Neue Server-Tabellen müssen nicht Room-kompatibel sein.
- `sync-protocol.md` bleibt Referenz für Identität (Client-UUIDs, UUIDv5 für Tageslogs und Seeds), Merge und Tombstones.
- Das App-Repo bleibt privat (Signier-Keystore im Repo). Ein Merge auf dessen `main` baut
  automatisch ein Release-APK, das über die installierte App geht – dort nie ohne getestete Vorschau-APK mergen.

## Konsequenzen

- Kein Aufwand in eine auslaufende App; bis zum neuen Client bleibt der manuelle Export/Import.
- Phase 3 braucht serverseitig Geräte-Token, OpenAPI-Dokumentation und eine API, die eine Offline-Warteschlange verträgt.
