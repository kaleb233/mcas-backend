---
paths:
  - "core/src/*/kotlin/com/mcas/core/sync/**"
  - "core/src/*/kotlin/com/mcas/core/contract/Sync*.kt"
  - "core/src/*/kotlin/com/mcas/core/service/{SyncZone,Challenges}.kt"
  - "server/src/*/kotlin/com/mcas/server/Sync*.kt"
---

# Abgleich

- **Abgleich** ([ADR 0022](../../docs/adr/0022-sync.md)): Der Server mergt nie, ein Push gilt nur auf der aktuellen `rev`; über
  Widersprüche entscheidet die Person am Handy, nie Uhr oder `updatedAt`. Zeilen reisen mit den Feldern der Eingabe-DTOs
  (`SyncTablesTest`), fehlend = unverändert. Zeilen mit berechneter ID (`SyncTable.sharedId`) können beide Seiten anlegen, ohne
  voneinander zu wissen; Listen darin werden vereint. Neue Tabelle oder neues Feld, das die App zeigt → `SyncTables`
  (Feldgruppe? Verweis?), `SyncContract.allFields` und die verlangte API-Revision der App. Das Handy merkt sich vom Server
  (`sync_rows.base`) nur Felder, die es auch behält: Ein gemerktes ohne Spalte sähe nach dem Update wie geleert aus. Regeln nur ändern, wenn
  `SyncContractTest` mit vielen Verläufen besteht (`SYNC_RUNS=2000`). Auf dem Server kommt eine gelöschte Zeile nur über
  `WriteContext.revive` zurück. `mark` (Epoche + höchste `rev`) erkennt auch von außen zurückgesetzte Dateien. Ein Push schreibt
  oder löscht genau seine Zeilen, nie weitere: Was am Handy mitging, schickt es selbst (sonst verschwindet eine Notiz, die schon
  zur neu angelegten Phase gehört). Abgelehntes versucht `SyncRun` noch einmal, wenn danach etwas anderes durchging.
  Ein Stand, den die Person am Handy ohne Server zurückholt, kennt keinen Server mehr (`PhoneSync.forget`): Sonst machte der nächste
  Abgleich ihn still wieder rückgängig.
