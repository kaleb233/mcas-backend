# 0027 – Reaktion mit einem Tipp: erst festhalten, dann zuordnen

- **Status:** angenommen (App; baut auf [ADR 0018](0018-client-writes.md) und [ADR 0022](0022-sync.md) auf)
- **Datum:** 26.12.2026

## Kontext

Der genaue Beginn einer Reaktion ist der wichtigste Wert für die Auslöser-Suche, und er lässt sich nicht noch einmal herausfinden. Gerade dann ist
der Weg über App, Blatt und Uhrzeit zu lang. Ein Tipp auf eine Kachel ist kurz genug, bringt aber drei Fragen mit: Was passiert, wenn mitten im
Speichern etwas abbricht? Was heißt ein zweiter Tipp? Und was, wenn das Handy nicht weiß, was im Web inzwischen geschehen ist?

## Entscheidung

**Erst festhalten, dann fragen, dann speichern.** Der Tipp steht auf dem Handy, bevor etwas angezeigt oder gesendet wird. Das Fenster fragt danach
nur, wie stark es ist, und wartet nie auf den Server. Ohne Grad entsteht kein Eintrag, und die App nimmt nie einen an
([ADR 0008](0008-safety-rules.md)). Gespeichert wird mit fester ID und nach unklarem Ausgang mit genau demselben Inhalt.

**Ein Tipp meint die Reaktion, die läuft.** Ein zweiter aus Versehen legt keine zweite an; nach zehn Minuten bietet das Fenster eine neue mit der
Uhrzeit des Tipps an. „Läuft“ heißt wie in der Analyse: ohne Ende höchstens sechs Stunden.

**Weiß das Handy etwas noch nicht, steht es am Ende so da, als hätte es das beim Tipp gewusst.** Eine Reaktion kann im Web längst vorbei oder gelöscht
sein, eine andere dort begonnen haben. Der Tipp bleibt deshalb mit dem Stand davor vermerkt, bis das Tagebuch für seine Uhrzeit Bescheid weiß. Was
die Person seitdem gesagt hat, bekommt die Reaktion, die da lief, oder eine eigene ab dem Tipp.

- **Im Client-Modus wartet das Gesagte** bis dahin, denn eine Änderung am falschen Eintrag sähen sofort alle.
- **Mit Abgleich steht es sofort im eigenen Tagebuch.** Dessen Regeln müssen von etwas Schwerem gleich wissen: Bei einem laufenden Versuch steht dann
  „Abbrechen und mit Ärztin/Arzt besprechen“, ein geplanter beginnt nicht, und das Handy kann tagelang ohne Server sein. Gehörte es zu einer
  anderen Reaktion, wird es zurückgenommen, sobald der Server es sagt.
  Fragt der Abgleich nur wegen dieser Zeilen, beantwortet die App das selbst. Hat die Person an dem Eintrag noch etwas anderes geändert, bleibt es
  ihre Frage.
- **Nie still zusammenlegen:** Hat der Tipp schon eine neue begonnen, stellt nur das offene Fenster auf eine aus dem Web um, solange noch nichts
  gesagt ist. Zwei Einträge lassen sich zusammenlegen, ein verlorener Beginn nicht zurückholen.

**Auf dem Sperrbildschirm** zeigt das Fenster nichts von vorher, weder Uhrzeit noch Grad. Mit ausgeschaltetem Bildschirm schließt es sich, nur der Weg
zu 112 bleibt zehn Minuten.

## Folgen

- Kein neuer Endpunkt, keine Migration, keine Änderung am Server. Es geht in allen drei Modi.
- Die Regeln sind verschachtelt genug, dass einzelne Testfälle nicht reichen: Zufällige Verläufe mit verlorenen Anfragen, Neustarts und Änderungen im
  Web vergleichen das Ergebnis mit dem, was die Person gesagt hat. Sie fanden mehrere Lücken, die beim Lesen niemandem aufgefallen waren.
- Im Client-Modus kommt eine Reaktion, die im Web nach dem Tipp gelöscht wird, bevor das Handy davon hört, als neue ab dem Tipp zurück: Wann etwas
  gelöscht wurde, sagt die API nicht. Mit eigenem Tagebuch weiß es das Handy.
- Ist nicht zu erkennen, welcher von zwei Graden zuletzt gesagt wurde, bleibt der schwerere stehen.
