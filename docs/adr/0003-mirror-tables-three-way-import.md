# 0003 – Spiegeltabellen im App-Schema, Import per 3-Wege-Abgleich

- **Status:** angenommen
- **Datum:** 26.11.2026 (Modus „Nur ergänzen“: 28.11.2026)

## Kontext

Die Daten entstehen in der Android-App (Room-Schema v1). Der Server muss Backups wiederholt einlesen können, ohne
Änderungen aus dem Web zu verlieren; Löschungen auf dem Handy sollen ankommen. Später kamen Altdaten aus anderen
Quellen hinzu, die ins App-Format umgewandelt werden.

## Entscheidung

- Spiegeltabellen mit identischen Tabellen- und Spaltennamen (camelCase) plus `rev`, `deleted`, `updatedBy`, `origin`;
  Server-Erweiterungen sind zusätzliche Spalten.
- Import der App-`.db` oder des CSV-ZIP v1 per feldweisem 3-Wege-Abgleich gegen `import_base`, den zuletzt
  importierten Handy-Stand je Zeile. Verglichen werden nur Spalten, die die Quelle kennt.
- Ein Backup, das älter ist als das zuletzt importierte, wird abgelehnt (409 `backup_older`, mit `force` übergehbar).
- Modi: Abgleich (Standard), Ersetzen, „Nur ergänzen“ (`mode=add`, [#5](https://github.com/kaleb233/mcas-backend/pull/5)):
  fügt nur unbekannte Zeilen ein, ordnet Kataloge über den Namen zu und fasst `import_base` und das
  Backup-Wasserzeichen nicht an.
- `daily_logs.id` ist UUIDv5 des Datums; Mahlzeiten tragen `foodIds` statt Cross-Ref-Zeilen.
- Import und App-CSV-Export laufen nur über `Tables.app`; server-eigene Tabellen bleiben unberührt.
- Vor jedem Import entsteht automatisch ein Backup.

## Konsequenzen

- Änderungen im Web überleben erneute Importe; Löschungen auf dem Handy kommen als Tombstone an.
- Die gleiche Merge-Logik ist die Grundlage für künftige Clients.
- Haben beide Seiten dasselbe Feld geändert, entscheidet `updatedAt`; der Import-Bericht listet solche Konflikte.
