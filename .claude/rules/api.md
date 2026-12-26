---
paths:
  - "core/src/*/kotlin/com/mcas/core/api/**"
  - "core/src/*/kotlin/com/mcas/core/service/Operations.kt"
  - "server/src/*/kotlin/com/mcas/server/web/**"
  - "server/src/*/kotlin/com/mcas/server/auth/**"
  - "server/src/*/kotlin/com/mcas/server/typegen/**"
  - "server/src/*/kotlin/com/mcas/server/db/ChangeBus.kt"
  - "core/src/*/kotlin/com/mcas/core/service/{WriteContext,EntryService}.kt"
  - "core/src/*/kotlin/com/mcas/core/merge/**"
  - "core/src/*/kotlin/com/mcas/core/store/RowStore.kt"
---

# REST-API, Geräte und Live-Ereignisse

- **API-Vertrag** ([ADR 0016](../../docs/adr/0016-mobile-client.md)): DTOs und Endpunkt-Beschreibungen nur in `core`; jede Route
  über `serve(Endpoints.x) { input -> … }` (rohe Ktor-Routen unter `/api` lässt `OpenApiTest` durchfallen). Neue
  Fehlercodes in `ErrorCodes`. Datenbank-Schema und interne Tabellen sind nie Vertrag.
- **Versionen** ([ADR 0020](../../docs/adr/0020-api-revisions.md)): `API_VERSION` nur bei Bruch erhöhen, `API_REVISION` bei jeder
  Ergänzung, die ein Client merken kann (mit Zeile im Kommentar). Neue Eingabefelder optional, fehlend = gespeicherten
  Wert behalten; neue Prüfregeln lehnen nichts ab, was vorher galt. Header, Token-Präfix, Ereignisnamen und
  JSON-Einstellungen nur aus `core` (`Protocol`, `McasJson`), nie als eigene Konstanten.
- **Writes für Clients** ([ADR 0018](../../docs/adr/0018-client-writes.md)): Create-Inputs mit optionaler `id`/`createdAt`
  (gleiche ID + gleicher Inhalt = gespeicherte Zeile ohne neue `rev`, sonst `id_conflict`/`deleted`).
  `X-Mcas-Merge: fields` → veraltetes `baseRev` wird gegen `RowStore.snapshotAt` feldweise gemergt (Listen als Menge,
  JSON als Ganzes, `checkMergedRow` für Regeln zwischen Feldern, Konflikte in `X-Mcas-Conflicts`); Tabellen mit
  `prepare`-Hook (Phasen, Austeste) mergen nie; Löschen endgültig. Schreibquelle immer `WriteContext.current.source`
  (`web`, `device:<id>`, auf dem Handy im Standalone-Modus `WriteContext.LOCAL`), nie eine Konstante. Die Web-App sendet keinen Merge-Header und bleibt bei 409 `stale`.
- Web-PUT/DELETE brauchen `baseRev` → 409 `stale` bei Abweichung. DailyLog wird feldweise per PATCH geändert.
- **Geräte** ([ADR 0017](../../docs/adr/0017-device-pairing.md)): `devices`/`pairing_codes` wie `users`/`sessions` außerhalb der
  Tabellen-Registry (kein `change_log`, kein CSV); Code 10 min/einmalig, Token bis zum Widerruf, nur SHA-256 gespeichert;
  `Access.SESSION` sperrt Geräte (403 `device_forbidden`; auch Gesamtexport – enthält den Passwort-Hash); nur
  `Bearer mcas_…` ist ein Geräte-Token; Wiederherstellen behält die aktuelle Geräteliste (atomar in `replaceWith`).
- **Live-Ereignisse:** `RowStore.put` → `ChangeRecorder.record` (Server: `ChangeBus`), `Database.write` meldet nach COMMIT; `/api/events` streamt
  `ready`/`change`/`reset`/`ping`, von der Kompression ausgenommen, prüft vor jedem Ereignis Session/Gerät
  (`Caller.stillValid`); die Web-App lädt per `useLiveUpdates` neu und schließt den Stream in versteckten Tabs.
- DTO-Felder aus `core` sind im Server modulfremd: Kotlin castet sie nicht smart (`if (x.value != null) f(x.value)`
  scheitert) – erst in eine lokale `val` holen. `import` ist ein hartes Schlüsselwort (Endpunkt heißt `importFile`).
- Server-Sent Events: neue Streams in `Compression` ausnehmen (`excludeContentType`), sonst puffert gzip den Stream.
- Ktor kann gesetzte Header nicht entfernen: Die CSP schreibt `SecurityHeaders` erst beim Senden; eine Route ersetzt
  sie über das Call-Attribut `CspOverride` (leer = keine CSP, z. B. für PDFs). `LocalPathContent` braucht den
  Content-Type ausdrücklich (gespeicherte Dateien haben keine Endung). `filename*` nur für Nicht-ASCII-Namen.
