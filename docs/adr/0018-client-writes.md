# 0018 – Writes für Clients: Client-IDs, Idempotenz, feldweiser Merge, Live-Aktualisierung

- **Status:** angenommen; für Handys mit eigener Datenbank ergänzt durch [ADR 0022](0022-sync.md)
- **Datum:** 29.11.2026

## Kontext

Mobile Verbindungen brechen ab: Ein POST kann gespeichert sein, obwohl die Antwort nie ankommt. Später sendet eine
Warteschlange Änderungen, die offline entstanden sind, mit veraltetem `baseRev`. Die Web-App dagegen soll weiter
streng mit 409 `stale` neu laden. Neue Einträge vom Handy sollen ohne Neuladen im Browser erscheinen.

## Entscheidung

- **Client-IDs:** Jede Create-Eingabe nimmt optional `id` (UUID, kleingeschrieben) und `createdAt`. Dieselbe ID mit
  demselben Inhalt liefert die gespeicherte Zeile zurück, ohne neue `rev`; anderer Inhalt → 409 `id_conflict`; die ID
  einer gelöschten Zeile → 409 `deleted`. Ebenso Upload (`?id=`), Labor-Befund (je Wert) und Dosiswechsel (`newId`) –
  ein eigener `Idempotency-Key`-Speicher ist damit unnötig.
- `createdAt` darf zurückliegen (offline erfasst), aber höchstens 5 Minuten vor der Serveruhr liegen. Die Analyse
  braucht den echten Erfassungszeitpunkt: Ein SYMPTOM-Tag gilt nur als live erfasst, wenn Zeitpunkt und Erfassung
  höchstens 2 Minuten auseinanderliegen.
- **Merge-Modus** per Header `X-Mcas-Merge: fields` (die App sendet ihn, die Web-App nicht):
  - Ein PUT mit veraltetem `baseRev` wird gegen den `change_log`-Snapshot dieser `rev` feldweise gemergt
    (`ThreeWayMerge`): einseitige Änderungen gewinnen, beidseitig geänderte Felder gehen an die neuere Änderung
    (`X-Mcas-Edited-At`, um den Uhrversatz aus `X-Mcas-Client-Time` korrigiert) und stehen in `X-Mcas-Conflicts`.
  - ID-Listen (`foodIds`, `suspectedFoodIds`, `suspectedTagIds`) mergen als Menge, JSON-Dokumente (Austest-Stufen,
    Stehtest-Werte, Profil-Listen) als Ganzes.
  - Regeln zwischen Feldern einer Zeile werden auf dem Ergebnis geprüft (Episode Ende ≥ Beginn, Blutdruck als Paar,
    Laborwert mit Wert oder Text, Abbruchgrund).
  - Therapiephasen und Austeste mergen nie (Regeln über mehrere Zeilen): dort bleibt 409 `stale`.
  - Unveränderte Writes schreiben nichts (keine neue `rev`), auch der Tagesprotokoll-PATCH.
  - Das Profil (`baseRev` 0 = noch keins) mergt gegen das leere Profil: Leere Listen eines Clients, der nur das leere
    Profil kennt, zählen nicht als Änderung.
  - **Löschen ist endgültig:** Ein schon gelöschter Eintrag ergibt 204, ein Löschen gewinnt über inzwischen gemachte
    Änderungen (`deleted-after-change`), Änderungen an gelöschten Zeilen → 409 `deleted`. Einzige Ausnahme: Ein Handy,
    das abgleicht, holt eine Zeile zurück, wenn es genau diese Löschung kennt und die Person sich dagegen entschieden hat
    ([ADR 0022](0022-sync.md)).
- **Quelle:** Jeder Write trägt `web` oder `device:<id>` in `change_log.source`, `updatedBy` und `origin`.
- **Live-Aktualisierung:** `GET /api/events` (Server-Sent Events) meldet `ready`, `change` (Tabellen und Quellen nach
  jedem Commit, 300 ms gebündelt), `reset` nach einer Wiederherstellung und `ping` alle 25 Sekunden. Ein `ChangeBus`
  sammelt in `RowStore.put` und meldet erst nach dem Commit – Rollbacks bleiben stumm. Vor jedem Ereignis prüft der
  Server Session bzw. Gerät erneut (ADR 0017). Die Web-App schließt den Stream in versteckten Tabs (Browser erlauben
  über HTTP/1.1 nur sechs Verbindungen je Server) und lädt nach einem Neuverbinden alles neu, wenn `ready` eine andere
  `rev` meldet als zuletzt gesehen.
- **Nacht-Korrektur** (+24 h für den Alt-Fehler der App) nur noch für importierte Zeilen (`origin = import`).

## Konsequenzen

- Wiederholen ist immer sicher. Der Sync-Modus (Phase 3e) bekommt trotzdem eigene Endpunkte: Dort darf der Server nicht
  mergen, weil die Person jeden Widerspruch selbst entscheidet ([ADR 0022](0022-sync.md)).
- Die Web-App ändert ihr Verhalten nicht; sie bekommt Änderungen anderer Geräte live.
- Beim Merge kann eine Änderung verloren gehen, wenn beide Seiten dasselbe Feld geändert haben – die neuere gewinnt,
  der Client sieht das Feld in `X-Mcas-Conflicts`.
