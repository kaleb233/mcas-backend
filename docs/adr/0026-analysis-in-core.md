# 0026 – Auslöser-Analyse im gemeinsamen Kern

- **Status:** angenommen
- **Datum:** 26.12.2026

## Kontext

Die App soll zeigen, was in den Daten auffällt: Auslöser-Kandidaten und was mit schlechten Tagen zusammengeht. Beides rechnete bisher nur der
Server ([ADR 0021](0021-standalone-core.md)). Die App hat drei Modi, und wer sie ohne Server benutzt, soll dasselbe sehen.

Drei Wege standen zur Wahl:

- **Nur anzeigen, was der Server rechnet.** Wenig Arbeit, aber ohne Server gäbe es nichts, und mit Abgleich nur bei Verbindung.
- **In der App nachbauen.** Zwei Fassungen einer Methode, deren Wert daran hängt, dass sie selten falschen Alarm gibt. Sie liefen auseinander, und
  geprüft wäre nur eine.
- **In den Kern ziehen.** Der Code ist reines Kotlin auf der SQL-Schnittstelle von `core`, er hing nur an der Datenbank-Klasse des Servers und an
  einer Bibliothek für zwei Verteilungen.

## Entscheidung

**Eine Rechnung für beide.** Nach `core/analysis` ziehen `AnalysisData`, `IntakeRecord`, `Stretches`, `Blocks`, `TherapyChanges`, `Regimens`,
`Outcomes`, `TriggerAnalysis`, `DayAnalysis` und die Statistik, die sie brauchen. `core/service/FindingsService` löst die Parameter auf, hält
Ergebnisse je Datenstand und übersetzt sie in DTOs. `Operations` beantwortet damit `/api/analysis/triggers`, `/triggers/{key}` und
`/api/analysis/days`.

**Auf dem Server bleibt,** was nur das Web zeigt: Zusammenhänge, Vorher/Nachher, Austest-Auswertung, Übersicht, Labor.

**Erst lesen, dann rechnen:** Die Daten werden in einem Zug gelesen, gerechnet wird danach. Auf dem Handy teilen sich alle eine Verbindung zur
Datenbank; eine Rechnung von Sekunden darf das Speichern eines Eintrags nicht aufhalten.

**Der Zwischenspeicher hält nur den neuesten Datenstand.** Ein Ergebnis über zwei Jahre belegt etwa 10 MB, weil es seine Daten mitträgt; ein Handy
bekommt deshalb weniger Plätze als der Server. Den Stand erkennt er an der neuesten Änderung und ihrer Uhrzeit: Nach einem wiederhergestellten
Backup zählen die Änderungen von einem früheren Stand weiter, und dieselbe Nummer heißt dann etwas anderes.

**Grenzen eines Poisson-Mittels rechnet `core` selbst,** als endliche Summe wie bei der t-Verteilung (`StudentT`). commons-math wäre für zwei
Funktionen eine große Abhängigkeit in der App. Der Server vergleicht die Werte im Test weiter mit commons-math (`PoissonLimitsTest`).

**Ein Vertrag hält die Zahlen fest:** `FindingsContract` füllt ein nach fester Regel erfundenes Tagebuch mit allem, was die Analyse liest, auch mit
Lücken, und vergleicht, was auffällt, bis auf die letzte Ziffer mit einem Protokoll. Die beiden eingebauten Auslöser müssen vorn stehen, egal was
im Protokoll steht. Er läuft auf der Datenbank des Servers und auf der des Handys.

## Folgen

- Server und Handy sagen bei gleichen Daten dasselbe. Unterschiede gibt es nur, solange etwas noch nicht abgeglichen ist oder das Handy eine andere
  Zeitzone hat.
- Die API bleibt, wie sie ist (Revision 6). Im Client-Modus zeigt die App die Hinweise auch mit einem älteren Server. **Nachtrag vom 26.12.2026:**
  Sie verlangt dafür Revision 7. Davor fehlte „mit Arzt besprechen“, wenn eine Reaktion vor dem Essen mild begann und danach schwer wurde.
- Beim Umzug änderte sich keine Zahl: 292 Antworten zu zwei Tagebüchern (4 Monate und 2 Jahre) waren vorher und nachher Byte für Byte gleich.
- Eine Änderung an der Methode wirkt jetzt an beiden Orten. Die Null-Kalibrierung bleibt die Prüfung, die sie bestehen muss
  ([analysis.md](../analysis.md)); danach wird das Protokoll des Vertrags neu geschrieben, und der Unterschied gehört in den PR.
- Die Rechnung dauert für zwei Jahre mit 124 Kandidaten auf dem Entwicklungsrechner 0,3 Sekunden, auf einem Handy länger. Der Emulator-Test der
  App misst es.
