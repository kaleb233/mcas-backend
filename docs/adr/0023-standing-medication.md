# 0023 – Dauermedikation: der Plan zählt, nicht die einzelne Einnahme

- **Status:** angenommen (erweitert die Therapiephasen aus [ADR 0012](0012-challenges-therapy-phases.md), ändert für sie
  [ADR 0022](0022-sync.md))
- **Datum:** 25.12.2026

## Kontext

Was sich jeden Tag gleicht, trägt kaum jemand jeden Tag ein. Fehlt es dann, weiß die Auswertung nichts davon, und die Vorgeschichte
einer Reaktion verschweigt es. Gewünscht ist eine Art Dauerauftrag wie bei der Bank: einmal einrichten, aus- und einschalten,
pausieren, beenden, löschen, und eintragen nur, was anders war.

Dafür gab es schon die Therapiephasen: ein Zeitraum mit fester Dosis. Sie steuern die Blöcke der Analyse und den
Vorher/Nachher-Vergleich, zählten aber keine Einnahmen und ließen sich nur im Web ändern.

## Entscheidung

**Einnahmen werden abgeleitet, nie gebucht.** Eine Phase bekommt Uhrzeiten (`times`) und einen Rhythmus (`everyDays`). Ab dem
Augenblick, in dem die Person es einschaltet (`countsFrom`), zählt jede geplante Einnahme ohne Eintrag als genommen.
`StandingIntakes` rechnet sie aus Phasen und Notizen; gespeichert wird keine einzige. Geprüft und verworfen: jeden Tag
Einträge anzulegen. Das ergäbe tausend Zeilen im Jahr, doppelte beim Abgleich zweier Geräte, falsche Vergangenheit nach jeder
Berichtigung, und jeder Tag sähe erfasst aus, obwohl niemand etwas eingetragen hat.

- **Ein Augenblick statt eines Tages:** `countsFrom` und `countsUntil` sind Zeitpunkte. Wer um 15 Uhr ausschaltet, bekommt genau
  die Einnahmen davor. Wer einrichtet, bekommt den ganzen heutigen Tag (siehe Nachtrag); was heute schon eingetragen war, zählt
  nicht doppelt. 0 heißt: zählt nur mit Eintrag, wie bisher. Tage vor dem Einrichten bleiben, wie sie erfasst wurden, auch wenn die
  Phase früher begann.
- **Ein Tag gilt dadurch nicht als erfasst.** Weder die Tagesübersicht noch „beobachtete Tage“ der Analyse sehen eine
  geplante Einnahme. Nur Ausgelassenes ist eine Angabe der Person und steht in der Übersicht.

**Was anders war, ist eine eigene Zeile** (`intake_exceptions`): ausgelassen oder mit anderer Dosis genommen. Ihre ID folgt
aus Medikament, Tag und Uhrzeit, damit Web und Handy dieselbe Zeile schreiben. Sie gehört zum Medikament, nicht zur Phase:
Wird eine Phase geteilt oder verschoben, bleibt die Notiz bei ihrer Einnahme, auch wenn die Uhrzeit um bis zu drei Stunden
berichtigt wird. „Doch wie geplant“ setzt die Zeile zurück. Gelöscht wird sie nur mit der Phase oder dem Medikament.

**Ein- und Ausschalten sind Rechenregeln, keine Einzeländerungen.** `SchedulePlan` macht aus den Phasen eines Medikaments neue:
- *Ausschalten* beendet die laufende Phase in diesem Augenblick. Mit „wieder ab“ entsteht die nächste gleich mit; ohne bleibt sie
  „bis auf Weiteres“ aus (`paused`), und was für später geplant war, entfällt. Die Oberfläche sagt das vorher.
- *Einschalten* nimmt das Letzte wieder auf oder zieht das Geplante vor. Am selben Tag wird das Ausschalten zurückgenommen, und
  was dazwischen fällig war, gilt als ausgelassen. Ein geplantes Ende kennt die Phase aus ihrem Änderungsverlauf.
- *Andere Dosis oder Zeiten* gelten ab einem Tag, auf Dauer oder bis zu einem Tag; danach läuft es weiter wie vorher, im
  selben Rhythmus.

Jede dieser Änderungen speichert alle betroffenen Phasen in einer Transaktion. Grundlage ist die höchste `rev` der Phasen
des Medikaments, die die Person gesehen hat. Dieselbe Anfrage noch einmal ändert nichts: Kommt beim Rechnen dasselbe heraus,
gibt es nichts zu tun. So übersteht sie eine verlorene Antwort.

**Beide Seiten können alles** (API-Revision 4): Phasen und Notizen liegen in `core` (`ScheduleService`) und gelten in allen drei
Modi. Nur die Vorschläge aus früheren Einnahmen bleiben beim Server, sie brauchen seine Analyse.
- Im Abgleich gehören Zeitraum und Schalter zusammen, ebenso Dosis, Uhrzeiten und Rhythmus, und bei einer Notiz „genommen“ und
  Dosis. Widersprüche werden gefragt wie überall.
- Phasen eines Medikaments dürfen sich nicht überlappen. Welche zuerst ankommt, ist Zufall; deshalb versucht ein Durchgang
  Abgelehntes noch einmal, wenn danach etwas anderes durchging. Haben beide Seiten dieselben Tage geplant, lehnt der Server die
  zweite Phase ab, und die Person entscheidet. Bis dahin gilt am Handy die spätere.
- Löscht das Handy eine Phase, löscht der Server nur diese Zeile. Die Notizen dazu schickt das Handy selbst; so verschwindet
  keine, die schon zur neu angelegten Phase gehört.
- Notizen teilen das Schicksal ihres Medikaments: Ist es gelöscht, gehen sie mit, und nach ihnen allein wird nicht gefragt.
  Solange offen ist, ob es gelöscht bleibt, bleiben auch sie.

**Was die Auswertung daraus macht** ([analysis.md](../analysis.md)):
- Einnahmetreue: geplant heißt genommen, außer es ist etwas notiert. Ein Eintrag zusätzlich ist eine Extra-Dosis. Vor dem
  Einrichten sagt ein fehlender Eintrag nichts, diese Tage bleiben draußen.
- Austeste: Eine Extra-Dosis kann eine Reaktion verdecken, wie bisher.
- Vorher/Nachher bekommt die **Energie** als Messwert, an allen Tagen mit einem Wert. Sie ist die eine Angabe, die jeden Tag da
  sein soll. Anders als bei Reaktionen hängt aber vom Befinden ab, ob sie überhaupt eingetragen wurde. Fehlen vorher vor allem
  gute Tage, zeigt der Vergleich in Simulationen bei bis zu 43 % der Änderungen eine, die es nicht gibt. Deshalb urteilt er nur,
  wenn beide Zeiträume an mindestens 70 % der Tage und etwa gleich oft (höchstens 15 Prozentpunkte Unterschied) gefüllt sind;
  sonst heißt es „nicht vergleichbar“. So bleiben es höchstens 10 %.

**Sicherheit** ([ADR 0008](0008-safety-rules.md)): Das System schlägt nie eine Dosis oder eine Änderung vor. Beim Ändern, Pausieren und
Beenden steht „Änderungen mit Ärztin/Arzt besprechen“, ohne zu sperren.

## Abweichungen vom freigegebenen Plan

- `countsFrom`/`countsUntil` als Zeitpunkte statt eines Tages `standingFrom`: Sonst zählte beim Einrichten oder Ausschalten
  mitten am Tag eine Einnahme zu viel oder zu wenig.
- `intake_exceptions` statt `intake_skips`: Auch „andere Dosis“ gehört dazu, und die Zeile hängt am Medikament statt an der
  Phase, damit sie Änderungen am Plan übersteht.
- Drei Aufrufe (aus, an, ändern) statt eines, der alle Phasen speichert: So rechnet nur `core`, und Web und App können nicht
  verschieden rechnen.
- Die Grenze „nicht vergleichbar“ bei der Energie war nicht geplant. Die Simulation hat gezeigt, dass der Vergleich ohne sie bei
  selektivem Eintragen in die Irre führt.

## Konsequenzen

- Die App nimmt an, dass genommen wurde, was eingerichtet ist. Vergessenes stimmt nur, wenn die Person es notiert.
- Eine Berichtigung der Phase ändert auch die Vergangenheit, weil alles aus ihr folgt. „Ab einem Tag anders“ ist deshalb eine
  eigene Aktion.
- Ältere Clients (API-Revision 3) sehen Phasen ohne Uhrzeiten und keine Notizen; sie ändern nichts daran. Fehlen die neuen Felder
  beim Speichern, behält der Server ihre Werte ([ADR 0020](0020-api-revisions.md)).
- Handy und Server können in verschiedenen Zeitzonen stehen. Uhrzeiten gelten dort, wo gerechnet wird; an einem Reisetag kann eine
  Einnahme deshalb auf beiden Seiten zu verschiedenen Zeitpunkten stehen.

## Nachtrag (26.12.2026): Der Tag zeigt, was von selbst zählt

Wer etwas einrichtet, sucht es danach im heutigen Tagesverlauf und soll dort sehen, dass es von selbst zählt. Beides war nicht so:

![Tagesverlauf mit Einnahmen: gezählt, ausgelassen, noch nicht so weit](../screenshots/standing-day.png)

- **Jede Einnahme steht an ihrer Uhrzeit,** zwischen Getränken und Mahlzeiten, statt gesammelt darüber: eine Zeile je Uhrzeit mit den
  Mitteln, die dann fällig sind. Was noch kommt, ist grau, und darunter steht, dass es dann von selbst als genommen zählt. Gespeichert wird
  weiter keine einzige.
- **Eingerichtet zählt ab heute, nicht ab jetzt.** Nachmittags für morgens eingerichtet, fehlte es sonst im heutigen Tag. Web und App setzen
  `countsFrom` auf den Beginn des Tages. Steht das Mittel heute schon als Eintrag da, zählt es erst zwei Stunden nach dem letzten: So lange
  kann ein Eintrag für eine geplante Einnahme stehen (dieselbe Grenze wie beim Hinweis „zählt schon als genommen“). Ausschalten und wieder
  Einschalten gelten weiter ab jetzt.
- **Was nur mit Eintrag zählt, steht heute mit da,** bis etwas eingetragen ist, mit „Ohne Eintragen zählen …“. Das sind vor allem Phasen von
  vor der Dauermedikation. Von selbst umgestellt werden sie nicht: Ihnen fehlen die Uhrzeiten, und die kennt nur die Person.
- **Pausieren geht an der Einnahme von heute.** Danach sagt der Tag, bis wann, und nimmt es auf Wunsch zurück.
