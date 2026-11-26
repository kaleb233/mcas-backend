# Analyse: Wie der MCAS Tracker Auslöser sucht

Ziel: aus den eigenen Einträgen **Hinweise** gewinnen, was Reaktionen auslöst – ehrlich mit der Unsicherheit, die
bei einer Person, verzögerten Reaktionen und gemeinsam gegessenen Lebensmitteln unvermeidbar ist. Ein Hinweis ist
kein Beweis: bestätigt wird durch gezieltes Austesten (bei schweren Reaktionen nur mit ärztlicher Begleitung).

Code: `server/src/main/kotlin/com/mcas/server/analysis/`.

## Was als Reaktion zählt

| Quelle | Zeitpunkt | Standard |
|---|---|---|
| Symptom-Einträge ab Schwere 2 (wählbar 1–3) | eingetragener Beginn, ggf. „Zeit ungefähr“ | an |
| Reaktionen (Episoden) | Beginn | an |
| SYMPTOM-Tags aus der App | Erfassungszeit, nur wenn live erfasst (\|Zeit − Erfassung\| ≤ 2 min) | an, abschaltbar |

- Einzelne Ereignisse werden zu Reaktionen gebündelt: ≤ 2 h Abstand, höchstens 6 h ab Beginn; eine Episode schluckt
  alles von 1 h vor ihrem Beginn bis 2 h nach ihrem Ende (`Reactions.cluster`).
- Nachgetragene SYMPTOM-Tags (ohne verlässliche Uhrzeit) zählen nur auf Tagesebene; Mahlzeiten, deren Fenster einen
  solchen Tag berührt, werden nicht bewertet.

**Beobachtete Tage** (fehlend ist nicht „keine Reaktion“): mindestens 2 Mahlzeiten und ein Tagesprotokoll, oder ein
Symptom/eine Reaktion/ein SYMPTOM-Tag, oder der Check-in-Schalter „heute symptomfrei“. Bewertet wird eine Mahlzeit
nur, wenn ihr Tag und alle Tage ihres Fensters beobachtet sind und das Fenster schon vorbei ist.

## Trigger-Kandidaten

- **Lebensmittel** (jede Mahlzeit, die es enthält)
- **Eigenschaften**: histaminreich (Histamin-Einschätzung ≥ 2, sonst App-Flag), Liberator, DAO-Hemmer
- **Zubereitung**: Reste, Fertigprodukt, auswärts – verglichen nur mit Mahlzeiten bekannter Zubereitung
  (`null` heißt „unbekannt“, nicht „frisch“)
- **Tags** mit Uhrzeit (Stress, Hitze, Sport, …; nicht die SYMPTOM-Tags)

## Vergleich: beobachtet gegen erwartet

Für jede Exposition zählt, ob im **Fenster** danach eine Reaktion beginnt (Standard 0–8 h; wählbar 0–2, 2–8,
0–24, 24–72 h). Das Latenzprofil zeigt dieselbe Rechnung für 0–2, 2–8, 8–24 und 24–72 h.

Verglichen wird nur Vergleichbares – innerhalb von **Zellen**:

1. **Uhrzeit-Slot** der Mahlzeit: vor 10, 10–14, 14–17, ab 17 Uhr. Frühstück wird mit Frühstück verglichen;
   sonst sähen alle Frühstücks-Lebensmittel „schützend“ aus und Abendessen-Zutaten verdächtig.
2. **Block** von etwa 4 Wochen. Ein Block endet zusätzlich, wenn ein regelmäßig genommenes Medikament (≥ 14 Tage,
   nicht „bei Bedarf“) beginnt oder endet und wenn Symptome erstmals als Einträge statt als Tags erfasst werden.
3. **Phase nach einer Reaktion**: Mahlzeiten **während** einer Reaktion (≥ 6 h ab Beginn bzw. bis 2 h nach
   Episodenende) werden gar nicht bewertet. Die restlichen 24 h danach bilden eine eigene Zelle („kurz nach einer
   Reaktion“), weil Mastzellen dann vorgereizt sind und man anders isst.

Zellen mit weniger als 10 Vergleichsmahlzeiten werden je Slot und Phase über die Blöcke zusammengelegt; reicht auch
das nicht, ist die Exposition **nicht beurteilbar**. Tags werden mit derselben Uhrzeit (±1 h) an anderen
beobachteten Tagen desselben Blocks verglichen, an denen der Tag nicht kurz vorher vorkam, in derselben Phase.

- **O** = Expositionen mit Reaktion im Fenster, **E** = Summe der Vergleichsraten (was ohne den Kandidaten zu
  erwarten wäre). Angezeigt: O, E, O/E mit exaktem Poisson-Intervall (95 %).
- Entschieden wird mit dem geschichteten **Cochran-Mantel-Haenszel-z**: Es berücksichtigt auch, wie unsicher die
  Vergleichsraten selbst sind.

## Entscheidung: der Tages-Verschiebetest

Alle Reaktionen werden um k beobachtete Tage verschoben (k = 7 … M−7 bei M beobachteten Tagen, zyklisch, Uhrzeit
bleibt; höchstens 199 Verschiebungen). Gezählt werden nur beobachtete Tage, damit Lücken ohne Einträge keine
verschobenen Reaktionen „verschlucken“ – sonst läge die Schwelle zu niedrig. Das erhält Tageszeit-Muster und
Häufungen von Reaktionen, zerstört aber jeden Bezug zu Essen und Tags. Für jede Verschiebung wird das größte z aller Kandidaten (mit n ≥ 5, O ≥ 3) notiert; die **Schwelle** ist das
95. Perzentil dieser Maxima (mindestens 2). Damit ist die Wahrscheinlichkeit, dass irgendein Kandidat zufällig als
verdächtig erscheint, auf etwa 5 % begrenzt – egal wie viele Kandidaten es gibt.

| Kategorie | Bedingung |
|---|---|
| verdächtig | z > Schwelle, O ≥ 3, n ≥ 5 |
| beobachten | z ≥ 2, O ≥ 2, n ≥ 5 (ohne familienweise Absicherung – „von N getesteten wären ≈ X zufällig so auffällig“) |
| kein Signal | sonst, mit „Zusatzrisiko bis X % nicht ausgeschlossen“ (einseitige obere 95-%-Grenze von (O − E)/n) |
| nicht beurteilbar | n < 5, aber ≥ 5 Expositionen ohne Vergleich |
| zu wenig Daten | weniger als 5 bewertbare Expositionen |

Unter 33 beobachteten Tagen gibt es keinen Test (zu wenige Verschiebungen) und damit kein „verdächtig“.

Zeitraum: standardmäßig bis zum letzten Tag mit Daten, höchstens zwei Jahre zurück (`days=90|365|730` zählt vom
Ende zurück, nie vor den ersten Tag mit Daten).

## Zusatzinformationen pro Kandidat

- **Oft zusammen mit**: Lebensmittel, die in ≥ 50 % seiner Mahlzeiten vorkommen.
- **Davor oft**: andere auffällige Kandidaten, die vor ≥ 50 % seiner Reaktionen im Fenster lagen.
- **Ohne X**: dieselbe Rechnung ohne alle Mahlzeiten, in deren Fenster der stärkste andere Verdacht liegt – für
  Eigenschaften das stärkste Lebensmittel mit dieser Eigenschaft („histaminreich ohne Tomate“).
- **Bedarfsmedikation**: Anzahl Expositionen mit Bei-Bedarf-Medikament ±2 h (eine Reaktion kann unterdrückt sein).
- **Sicherheit**: Lag im Fenster eine Reaktion ab Grad 3 oder mit Atemwegs-/Herz-Kreislauf-Symptomen (egal welche
  Quellen gewählt sind), heißt es statt „austesten“: *mit Arzt besprechen – Re-Test nur unter ärztlicher Aufsicht*.
- Die Analyse setzt **nie** automatisch den Verträglichkeits-Status eines Lebensmittels; „schützend“-Listen gibt es
  bewusst nicht.

## Gute und schlechte Tage

Ein Tag ist schlecht, wenn eine Reaktion beginnt (oder ein nachgetragener SYMPTOM-Tag vorliegt) – alternativ bei
Energie ≤ −1. Merkmale: Lebensmittel, Zubereitung und Tags am selben Tag (Lag 0) oder am Vortag (Lag 1), dazu
„≥ 2× nachts aufgewacht“, „spät ins Bett“ (über dem persönlichen 75. Perzentil) und „wenig getrunken am Vortag“
(unter dem 25. Perzentil).

- Lag 0 zählt nur Expositionen **vor** der ersten Reaktion des Tages. Ruhige Tage bekommen dafür eine Uhrzeit aus der
  Verteilung der echten ersten Reaktionen, damit beide Gruppen gleich behandelt werden.
- Schichten: Block × Zustand des Vortags (gut / schlecht / unbekannt). „Vortag schlecht“ ist Schicht, kein Kandidat.
- Nächte gehören zum Folgetag (Aufwachen zwischen 18 Uhr am Vorabend und 12 Uhr); Aufwachzeiten mit dem alten
  Datumsfehler der App werden dabei korrigiert.
- Entschieden wird wie bei den Triggern: schlechte Tage werden um k beobachtete Tage verschoben.

## Korrelationen

Spearman-Korrelation zwischen Tagesreihen – Energie, Symptomlast, Reaktionen, Trinkmenge, nächtliches Aufwachen,
Schlafbeginn, Gewicht, Urin-SG und -Menge, Anteil histaminreicher Mahlzeiten, Anteil Reste, Bedarfsmedikation –
nach Abzug des gleitenden 28-Tage-Medians. Das Intervall nutzt die effektive Stichprobengröße
n·(1 − rₓr_y)/(1 + rₓr_y) (Autokorrelation). Lag 0 = selber Tag (Richtung offen), Lag 1 = Merkmal am Vortag.
„Robust“ heißt: das Intervall schließt 0 auch nach Bonferroni-Korrektur über alle Paare aus. Definitionsgemäß
verwandte Paare (Symptomlast ↔ Reaktionen) entfallen.

## Validierung

Mit den Testdaten (`fixtures/make_fixture.py`, 120 Tage, eingebaute Auslöser) liefert die Analyse
(`AnalysisTest`):

- verdächtig: **Tomate** (Flush nach 2–4 h) und **Käse** (Juckreiz nach 3–6 h) – kein anderes Lebensmittel.
  Haferflocken ist die bekannte Falle: Seine Frühstücke gingen zufällig vielen Reaktionen voraus. Es bleibt bei
  „kein Signal“.
- „histaminreich“ ist auffällig, ohne Tomate deutlich schwächer.
- Gute/schlechte Tage: **Stress** → mehr Reaktionstage und weniger Energie.
- Ohne Auslöser (Reaktionen auf zufällige Tage verteilt, 300 Durchläufe) war in 3,7 % der Durchläufe irgendein
  Kandidat verdächtig (Ziel ≤ 5 %), bei den Tagen in 3,3 %. Der Test läuft dauerhaft mit 100 Durchläufen über ein
  Jahr, von dem nur 120 Tage Einträge haben (Lücken dürfen die Schwelle nicht verfälschen).

## Wo es in der App steht

- **Analyse** (`/analysis`): Reiter Auslöser (Karten für „verdächtig“/„beobachten“ mit Latenzprofil, Tabelle für den
  Rest, alle Vorkommen im Seitenpanel), Gute & schlechte Tage, Zusammenhänge (Heatmap + stärkste Paare).
- **Übersicht** (`/overview`): 7 Tage gegen die Vorwoche, Hinweise der Analyse, letzte Reaktionen.
- **Lebensmittel**: gegessen, zuletzt, Anteil mit Reaktion danach und Einordnung je Lebensmittel.
- API: `/api/analysis/triggers` (+ `/{key}`), `/api/analysis/days`, `/api/analysis/correlations`,
  `/api/analysis/foods`, `/api/overview`. Ergebnisse werden je Parameter und Datenstand 10 Minuten zwischengespeichert.

## Abweichungen vom ersten Entwurf

- Statt z = (O − E)/√E entscheidet das CMH-z. Der einfache z-Wert überschätzt Auffälligkeiten, wenn die
  Vergleichsrate einer Zelle zufällig bei 0 liegt (bei den Testdaten: Haferflocken z = 7,0 statt 1,5).
- Statt alle Mahlzeiten 24 h nach einer Reaktion zu verwerfen, wird nur die aktive Reaktion ausgeschlossen und der
  Rest als eigene Phase verglichen. Bei häufigen Symptomen bliebe sonst kaum etwas übrig; die Vergleichbarkeit
  bleibt durch die Schichtung erhalten.

## Grenzen

- Ein Hinweis bei einer Person ist kein Beweis; Störgrößen, die nicht erfasst werden (Zyklus, Wetter, Infekte),
  können Zusammenhänge erzeugen oder verdecken. Gemeinsam gegessene Lebensmittel lassen sich nur begrenzt trennen.
- Kumulative Effekte („Fass läuft über“) erfasst das Verfahren nur grob über Tage und Korrelationen.
- SYMPTOM-Tags aus der App tragen nur die Erfassungszeit; Latenzen auf ihrer Basis sind ungenau.
