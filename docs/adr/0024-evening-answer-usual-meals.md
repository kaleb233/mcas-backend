# 0024 – Alles wie immer: die Abendantwort und übliche Mahlzeiten

- **Status:** angenommen (ergänzt [ADR 0006](0006-reaction-definition.md) und [ADR 0007](0007-analysis-method.md), ersetzt den
  Schalter „heute symptomfrei“)
- **Datum:** 25.12.2026

## Kontext

In ein Tagebuch kommt vor allem, was besonders war. Ruhige Tage bleiben leer, und die Auswertung hält sich an ihre Regel: Fehlend ist
nicht „keine Reaktion“. Sie sieht dann fast nur schlechte Tage und kann nichts vergleichen. Den Schalter „heute symptomfrei“ gab es
dafür, er kennt aber nur ganz oder gar nicht: Ein Tag mit den üblichen leichten Beschwerden passt nicht hinein. Zu fragen ist nicht
„war nichts?“, sondern „war es wie immer?“.

Beim Essen ist es ähnlich: Was sich von Tag zu Tag gleicht, bleibt weg, und dann fehlt es als Vergleich.

## Entscheidung

**Abends eine Frage: „Sonst alles wie immer?“** Verglichen wird mit den eigenen üblichen Tagen, nicht mit „gesund“. Drei Anzeichen
gibt es neben der Energie: Durst, die Nacht davor und Beschwerden, je weniger (−1), wie immer (0) oder mehr (1). „Ja“ setzt alle drei
auf 0, „Nein“ fragt nur, was anders war. Gespeichert wird die Antwort im Tagesprotokoll (`thirst`, `nightRating`, `complaints`).

- **Ohne Antwort wird nichts angenommen.** Leer heißt „nicht beantwortet“, nie „wie immer“. Gefragt wird am Abend und an den drei
  Tagen danach; später fehlt die Erinnerung, die Frage lässt sich aber noch beantworten. Eine Antwort lässt sich löschen.
- **Der Schalter „heute symptomfrei“ entfällt.** Alte Angaben zählen weiter und lassen sich entfernen.

**Übliche Mahlzeiten** (`usual_meals`: Name, Uhrzeit, Lebensmittel, Größe, Zubereitung) merkt sich die Person einmal. „Ja“ trägt ein, was
davon am Tag noch fehlt und dessen Uhrzeit vorbei ist; einzeln geht es mit einem Tipp.
- **Daraus werden echte Einträge**, anders als bei der Dauermedikation ([ADR 0023](0023-standing-medication.md)). Eine geplante
  Einnahme gilt ohne Zutun, gegessen hat die Person erst, wenn sie es sagt. Außerdem sollen sich Zutaten und Uhrzeit am einzelnen Tag
  ändern lassen, und jede Auswertung liest Mahlzeiten schon.
- **Nie doppelt:** Die ID des Eintrags folgt aus üblicher Mahlzeit und Tag. Dieselbe Antwort von Handy und Web oder nach einer verlorenen
  Antwort ergibt einen Eintrag. Eine andere Mahlzeit bis zwei Stunden daneben steht für die übliche: Dann gab es etwas anderes. Ein
  Snack steht nur für einen Snack.
- **Eingetragen wird, was die Person sah:** Eine Antwort ohne Verbindung kann Tage später ankommen. Sie nennt deshalb die Fassung (`rev`)
  der üblichen Mahlzeit. Was sich seitdem geändert hat, sagt nichts über den Tag, auch nicht, dass es sie nicht mehr gibt.
- **Gelöscht heißt nicht gegessen:** Nimmt die Person den Eintrag aus dem Tag, trägt „Ja“ ihn nicht wieder ein.
- Ändern oder Löschen einer üblichen Mahlzeit lässt stehen, was schon im Tagebuch ist.

**Beide Seiten können alles** (API-Revision 5): `PUT /api/days/{date}/evening` speichert Bewertung und Mahlzeiten in einer Transaktion,
`POST /api/usual-meals/{id}/entries` trägt eine Mahlzeit ein. Beides liegt in `core` (`EveningService`) und geht auch ohne Verbindung.
Die drei Bewertungen sind eine Antwort: Hat inzwischen jemand anders geantwortet, wird nichts gemischt und nichts ersetzt (409 `stale`,
auch mit Merge-Header), was sich sonst im Check-in geändert hat, stört nicht. Im Abgleich ist jede Bewertung ein eigenes Feld;
Widersprüche werden gefragt wie überall. Haben beide Seiten dieselbe übliche Mahlzeit eingetragen, ist es eine Zeile, und was eine von
beiden an Zutaten nennt, wurde gegessen.

**Was die Auswertung daraus macht** ([analysis.md](../analysis.md)):
- Ein beantworteter Abend macht den Tag zu einem beobachteten und zu einem Routinetag. „Mehr Beschwerden“, die keine Reaktion mit
  Uhrzeit erklärt, ist ein schlechter Tag, bekannt nur als Tag, wie ein nachgetragener SYMPTOM-Tag. Eine Reaktion, die vom Vortag in den
  Morgen hineinreicht, erklärt ihn und zählt nicht noch einmal.
- Steht nicht dabei, welche Beschwerden es waren, ist die Symptomlast des Tages geschätzt: 2, wie bei einem Symptom-Tag ohne Zuordnung.
  Weglassen dürfte man den Tag nicht. Es fehlten dann gerade die schlechten, und die Last sänke, sobald jemand nur noch abends antwortet.
- **Verglichen werden nur Zeiten, in denen etwa gleich viele Tage erfasst sind.** Wer abends antwortet, hat auf einmal auch ruhige Tage im
  Tagebuch; davor fehlen sie, und wer es wieder schleifen lässt, antwortet vor allem, wenn etwas war. Ein Lebensmittel aus einer Zeit
  ohne ruhige Tage sähe sonst wie ein Auslöser aus: In der Simulation zeigt die Suche dann in 9–23 % der Fälle etwas, das es nicht gibt.
  Die Auswertung findet die Wechsel selbst und trennt dort (`Stretches`), dann sind es 3–6 %. Vorher/Nachher, die Zufallsrate beim
  Austesten und die Vorwoche in der Übersicht halten sich an dieselbe Regel und zeigen sonst nur Zahlen.
- Übersicht und Kalender zählen weiter nur eingetragene Reaktionen.

**Sicherheit** ([ADR 0008](0008-safety-rules.md)): Die Frage bewertet nichts und schlägt nichts vor. Die Wortwahl ist „wie immer“, nie
„normal“ oder „unauffällig“.

## Abweichungen vom freigegebenen Plan

- Übliche Mahlzeiten haben weder Reihenfolge noch „aktiv“: Sie stehen nach Uhrzeit, und löschen genügt, weil Einträge bleiben.
- Ein eigener Aufruf für die einzelne Mahlzeit: Nur so bekommt sie dieselbe ID wie mit „Ja“.
- Dass Zeiten mit unterschiedlich vielen erfassten Tagen getrennt bleiben, war nicht geplant. Die Simulation hat gezeigt, dass die Suche
  sonst in die Irre führt. Die Trennung gilt auch für Tagebücher ohne Abendantworten.
- Im Web lässt sich eine übliche Mahlzeit auch aus einer eingetragenen anlegen, wie es für die App geplant war.

## Konsequenzen

- Die Antwort ist eine Selbsteinschätzung am Abend. „Wie immer“ verschiebt sich, wenn es über Monate besser oder schlechter wird;
  dafür bleibt die Energie mit ihrer festen Skala.
- Kurz nach dem ersten beantworteten Abend gibt es zu wenige Tage für Vergleiche. Das löst nur Zeit.
- Übliche Mahlzeiten stehen mit ihrer üblichen Uhrzeit im Tagebuch. Für Fenster von mehreren Stunden genügt das; wer es genauer weiß,
  ändert den Eintrag.
- Ältere Clients (API-Revision 4) sehen die neuen Felder nicht und ändern nichts daran. Eine App mit Abgleich hat sich ganze Zeilen des
  Servers gemerkt, auch Felder, die sie nicht kannte. Nach ihrem Update sähe das aus, als hätte jemand sie am Handy geleert; die Migration
  nimmt sie deshalb aus dem Gemerkten, und gemerkt wird künftig nur, was die App auch behält.
