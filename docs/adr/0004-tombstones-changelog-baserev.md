# 0004 – Nie hart löschen: Tombstones, change_log, baseRev

- **Status:** angenommen
- **Datum:** 26.11.2026

## Kontext

Die Analyse braucht vollständigen Verlauf. In der App haben `ON DELETE CASCADE` und `@Insert(REPLACE)` früher still
Mahlzeit-Zutaten und Tages-Tags gelöscht. Veraltete Browser-Tabs dürfen nach einem Import nichts überschreiben oder
wiederbeleben.

## Entscheidung

- Nie hart löschen: `RowStore.tombstone`. Kataloge werden archiviert (`isActive = false`), gelöscht nur, wenn unbenutzt.
- Jeder Schreibzugriff läuft über `RowStore.put` innerhalb `db.write { }` und schreibt `change_log`; dessen
  AUTOINCREMENT-Schlüssel ist die neue `rev`.
- PUT/DELETE aus dem Web senden `baseRev` → 409 `stale` bei Abweichung. Tagesprotokolle werden feldweise per PATCH geändert.
- Fremdschlüssel ohne ON-DELETE-Aktionen, `DEFERRABLE INITIALLY DEFERRED`.

## Konsequenzen

- Änderungshistorie je Eintrag (`/api/history/{table}/{id}`) und Grundlage für Merge und Sync.
- Ein Tabellen-Umbau, der Kinder löschen würde, schlägt laut fehl statt still Daten zu verlieren.
- Die Datenbank wächst mit dem `change_log` (kein Aufräumen in v1) – für eine Person unkritisch.
