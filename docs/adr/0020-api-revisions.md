# 0020 – Versionen von App und Server: API-Revision und gemeinsame Protokoll-Regeln

- **Status:** angenommen
- **Datum:** 30.11.2026

## Kontext

App und Server werden getrennt aktualisiert: Der Server läuft als Container beim Nutzer, die App kommt als APK. Beide
bauen auf `core` ([ADR 0016](0016-mobile-client.md)), aber eine installierte App spricht mit dem Server, der gerade
läuft – oft einer älteren oder neueren Version. `apiVersion` zählt nur unverträgliche Änderungen; für Ergänzungen gab
es keine Kennung, eine App konnte also nicht erkennen, ob der Server ein Feld oder Verhalten schon kennt.

Ohne Regel setzt eine ältere App beim Speichern Felder zurück, die sie nicht kennt: PUT ersetzt die ganze Zeile, und
kotlinx.serialization füllt ein fehlendes Feld mit seinem Default.

Dazu standen Protokoll-Details nur im Server oder in der Web-App und hätten in der App ein zweites Mal geschrieben
werden müssen: Header, Token-Präfix, Ereignisnamen, die Feldnamen des Tagesprotokoll-PATCH, die JSON-Einstellungen,
der Kopplungs-Link, die Nacht-Regel und die Regel für „mit Ärztin/Arzt besprechen“.

## Entscheidung

**Zwei Zahlen in `GET /api/info`:**
- `apiVersion` (1) steigt nur bei unverträglichen Änderungen: Feld oder Endpunkt entfernt oder umbenannt, Bedeutung
  geändert.
- `apiRevision` (jetzt 2, `API_REVISION` in `core`) steigt mit jeder Ergänzung, auf die sich ein Client verlassen
  könnte: neuer Endpunkt, neues Feld, neuer Fehlercode, geändertes Verhalten. Ein Server ohne das Feld hat Revision 1.
- Die App verlangt ihre `apiVersion` und mindestens ihre Mindest-Revision (3c: 2). Sonst koppelt sie nicht bzw. zeigt
  „Server aktualisieren“. Ist der Server neuer, nutzt die App, was sie kennt.

**Regeln für künftige Server-Änderungen:**
1. Antworten: neue Felder nur zusätzlich. Clients lesen mit `ignoreUnknownKeys` (`McasJson`). Aufzählungen wie
   Kategorien und Arten sind Strings; Clients zeigen unbekannte Werte neutral an, statt zu scheitern.
2. Eingaben: neue Felder sind optional. Beim Ändern heißt ein **fehlendes** Feld „gespeicherten Wert behalten“, nicht
   „leeren“. Der Server prüft dafür, ob der Schlüssel im JSON steht; eingeführt wird das mit dem ersten solchen Feld.
3. Neue Prüfregeln lehnen keine Eingaben ab, die vorher galten; sonst steigt `apiVersion`.
4. Entfernen oder Umbenennen nur mit neuer `apiVersion`, und der Server bedient eine Übergangszeit lang beide.

**Gemeinsame Protokoll-Regeln in `core`:**
- `Protocol`: Header (`X-Requested-With: mcas`, `X-Mcas-Merge: fields`, `X-Mcas-Edited-At`, `X-Mcas-Client-Time`,
  `X-Mcas-Conflicts`, `deleted-after-change`), Token-Präfix `mcas_`, Namen der Live-Ereignisse und die Feldnamen des
  Tagesprotokoll-PATCH. Server und App lesen sie von hier.
- `McasJson`: die JSON-Einstellungen; der Server nutzt dieselbe Instanz.
- `PairingLink`: den Kopplungs-Link `mcas://pair?v=1&url=…&code=…` erzeugen (QR-Code im Web) und lesen (App), Codes
  normalisieren wie der Server.
- `NightTime`: Uhrzeiten von 00:00 bis 11:59 einer Nacht oder des Schlafbeginns gehören zum nächsten Kalendertag –
  dieselbe Regel wie `web/src/lib/dates.ts`.
- `Rules.discussWithDoctor(grade, organSystems)`: Grad ≥ 3 oder Atemwege bzw. Kreislauf; `Safety.critical` des Servers
  nutzt dieselbe Funktion.

**Arzt-Hinweis je Reaktion:** `EpisodeSummaryDto.critical` liefert den Hinweis nach der Cluster-Regel des Servers
(Symptome der Reaktion zählen mit). Ein Client zeigt den Hinweis, wenn `critical` **oder** seine eigene Rechnung mit
`Rules.discussWithDoctor` zutrifft. Ein älterer Server ohne das Feld unterdrückt so nie einen Hinweis.

## Konsequenzen

- Jede Server-Änderung, die ein Client bemerken kann, erhöht `API_REVISION` und bekommt eine Zeile im Kommentar dazu.
  Die App hebt ihre Mindest-Revision nur, wenn sie das Neue braucht.
- Passen App und Server nicht zusammen, fällt das beim Koppeln und beim Start auf, nicht erst beim Speichern.
- Die Web-App kommt aus demselben Container wie der Server und braucht keine Revision. Ihre Nacht-Regel bleibt
  TypeScript; eine Änderung der Regel betrifft beide Stellen.
- Der Server muss vor der App aktualisiert werden: Die App aus 3c verlangt Revision 2, die erst mit diesem Stand kommt.
