# Analyse: Wie der MCAS Tracker Auslöser sucht

Ziel: aus den eigenen Einträgen **Hinweise** gewinnen, was Reaktionen auslöst – ehrlich mit der Unsicherheit, die
bei einer Person, verzögerten Reaktionen und gemeinsam gegessenen Lebensmitteln unvermeidbar ist. Ein Hinweis ist
kein Beweis: bestätigt wird durch gezieltes Austesten (bei schweren Reaktionen nur mit ärztlicher Begleitung).

Code: Auslöser und Tage in `core/src/main/kotlin/com/mcas/core/analysis/`, gerechnet auf dem Server und am Handy
([ADR 0026](adr/0026-analysis-in-core.md)); Zusammenhänge, Vorher/Nachher und Austeste in `server/src/main/kotlin/com/mcas/server/analysis/`.

## Was als Reaktion zählt

| Quelle | Zeitpunkt | Standard |
|---|---|---|
| Symptom-Einträge ab Schwere 2 (wählbar 1–3) | eingetragener Beginn, ggf. „Zeit ungefähr“ | an |
| Reaktionen (Episoden) | Beginn | an |
| SYMPTOM-Tags aus der App | Erfassungszeit, nur wenn live erfasst (\|Zeit − Erfassung\| ≤ 2 min) | an, abschaltbar |

- Einzelne Ereignisse werden zu Reaktionen gebündelt: ≤ 2 h Abstand, höchstens 6 h ab Beginn; eine Episode schluckt
  alles von 1 h vor ihrem Beginn bis 2 h nach ihrem Ende (`Reactions.cluster`).
- Nachgetragene SYMPTOM-Tags (ohne verlässliche Uhrzeit) zählen nur auf Tagesebene; Mahlzeiten, deren Fenster einen
  solchen Tag berührt, werden nicht bewertet. Dasselbe gilt, wenn die Person abends **„mehr Beschwerden“** angibt und das keine
  Reaktion mit Uhrzeit erklärt (Quelle „Symptome“): keine an diesem Tag, und keine vom Vortag, die über 6 Uhr hinaus andauert. Die
  Antwort meint den Tag, nach der Nacht wird eigens gefragt. Ein Fenster, das bis 6 Uhr vorbei ist, bleibt deshalb bewertbar.

**Beobachtete Tage** (fehlend ist nicht „keine Reaktion“): Tage mit beantworteter **Abendfrage**
([ADR 0024](adr/0024-evening-answer-usual-meals.md)), mit mindestens 2 Mahlzeiten und einem Tagesprotokoll, oder mit einem
Symptom/einer Reaktion/einem SYMPTOM-Tag; alte Angaben „heute symptomfrei“ zählen weiter. Bewertet wird eine Mahlzeit
nur, wenn ihr Tag und alle Tage ihres Fensters beobachtet sind und das Fenster schon vorbei ist.

**Nur Zeiten, in denen etwa gleich viele Tage zählen** (`analysis/Stretches.kt`): Tage ohne Einträge fehlen selten zufällig, es sind die
ruhigen. Wer anfängt, abends zu antworten, hat auf einmal alle im Tagebuch, und wer es schleifen lässt, vor allem die schlechten. Was in der
Zeit ohne ruhige Tage öfter gegessen wurde, sähe neben den anderen wie ein Auslöser aus. Die Auswertung sucht deshalb, wo sich der Anteil
beobachteter Tage ändert: Sie teilt den Zeitraum dort, wo die Aufteilung die Daten am meisten wahrscheinlicher macht (Zugewinn an
Log-Likelihood ab 4, Abschnitte ab 7 Tagen, danach jede Hälfte wieder). Tage werden nur mit denen aus Abschnitten verglichen, deren Anteil
höchstens 10 Prozentpunkte abweicht. Warum sich der Anteil ändert, spielt keine Rolle.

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
2. **Block** von etwa 4 Wochen. Ein Block endet zusätzlich, wo sich die Lage ändert: Medikamente mit erfasster
   **Therapiephase** liefern Grenzen bei Start, Dosiswechsel, Absetzen und – mit niedrigster Priorität – am Ende einer
   Anlaufzeit ab 7 Tagen; für Medikamente ohne Phase wird ein regelmäßiges Regime geschätzt (≥ 14 Einnahmetage,
   Lücken ≤ 7 Tage, nicht „bei Bedarf“, keine Notfallmedikation). Außerdem endet ein Block, wenn Symptome erstmals als
   Einträge statt als Tags erfasst werden, und wo sich der Anteil beobachteter Tage ändert. Nur die letzte dieser Grenzen kann mit
   Reaktionen zu tun haben, weil schlechte Tage selten fehlen; dass der Verschiebetest unten trotzdem gilt, prüft die Null-Kalibrierung
   (`analysis/TherapyChanges.kt`, `Blocks.kt`).
3. **Phase nach einer Reaktion**: Mahlzeiten **während** einer Reaktion (≥ 6 h ab Beginn bzw. bis 2 h nach
   Episodenende) werden gar nicht bewertet. Die restlichen 24 h danach bilden eine eigene Zelle („kurz nach einer
   Reaktion“), weil Mastzellen dann vorgereizt sind und man anders isst.

Zellen mit weniger als 10 Vergleichsmahlzeiten werden je Slot und Phase über die Blöcke zusammengelegt, aber nur über solche, in denen
etwa gleich viele Tage zählen; reicht auch das nicht, ist die Exposition **nicht beurteilbar**. Tags werden mit derselben Uhrzeit (±1 h)
an anderen beobachteten Tagen desselben Blocks verglichen, an denen der Tag nicht kurz vorher vorkam, in derselben Phase.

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

**Null-Kalibrierung** (`AnalysisTest`): Ohne eingebauten Auslöser zeigen höchstens 10 % der Läufe etwas Verdächtiges, auch mit
Therapiephasen und auch, wenn ruhige Tage nur zeitweise im Tagebuch stehen und die Person in der übrigen Zeit manches isst, das sie sonst
nicht isst. In diesem Fall sind es 3–5 % bei Auslösern und 5–6 % bei Tagen; würden alle Tage verglichen, wären es 9–23 % und 10–19 %.
Treten Reaktionen in Schüben auf, bleibt es bei höchstens 9 %.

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
  Quellen gewählt sind), heißt es statt „austesten“: *mit Arzt besprechen – Re-Test nur unter ärztlicher Aufsicht*. Es zählt beides, wann das
  Schwere selbst war (`Safety.Moment`) und wann die Reaktion anfing. Der Hinweis steht also auch da, wenn sie schon vor dem Essen mit etwas
  Leichtem begann und im Fenster schwer wurde, oder wenn sie im Fenster begann und erst nach dessen Ende schwer wurde. Eine Reaktion ab
  Grad 3 zählt, solange sie lief, denn wann sie schwer wurde, sagt niemand. Was unter den Vorkommen mit etwas Schwerem steht, hat immer den
  Hinweis.
- Die Analyse setzt **nie** automatisch den Verträglichkeits-Status eines Lebensmittels; „schützend“-Listen gibt es
  bewusst nicht.

## Gute und schlechte Tage

Ein Tag ist schlecht, wenn eine Reaktion beginnt, ein nachgetragener SYMPTOM-Tag vorliegt oder die Person abends „mehr
Beschwerden“ angibt – alternativ bei Energie ≤ −1. Merkmale: Lebensmittel, Zubereitung und Tags am selben Tag (Lag 0) oder am Vortag (Lag 1), dazu
„≥ 2× nachts aufgewacht“, „spät ins Bett“ (über dem persönlichen 75. Perzentil) und „wenig getrunken am Vortag“
(unter dem 25. Perzentil).

- Lag 0 zählt nur Expositionen **vor** der ersten Reaktion des Tages. Ruhige Tage bekommen dafür eine Uhrzeit aus der
  Verteilung der echten ersten Reaktionen, damit beide Gruppen gleich behandelt werden.
- Schichten: Block × Zustand des Vortags (gut / schlecht / unbekannt). „Vortag schlecht“ ist Schicht, kein Kandidat.
- Nächte gehören zum Folgetag (Aufwachen zwischen 18 Uhr am Vorabend und 12 Uhr); Aufwachzeiten mit dem alten
  Datumsfehler der App werden dabei korrigiert. Sagt die Person nur „schlechtere Nacht“, ohne Aufwachzeiten, ist unbekannt, wie
  oft sie wach war.
- Entschieden wird wie bei den Triggern: schlechte Tage werden um k beobachtete Tage verschoben.
- **Sicherheit** wie bei den Triggern: Kamen innerhalb von 24 h nach einem Lebensmittel, einer Zubereitung oder einem Tag Symptome von Atemwegen
  oder Kreislauf, begann bis dahin eine Reaktion mit solchen Symptomen oder war bis zum Ende des nächsten Tages eine ab Grad 3, steht „mit
  Arzt besprechen“ dabei, bei beiden Lags. Dafür zählen hier auch SYMPTOM-Tags, die nicht live erfasst wurden: irgendwann an ihrem Tag,
  höchstens bis zu ihrer Uhrzeit oder bis sie eingetragen wurden. Nächte, Schlafbeginn und Trinkmenge bekommen den Hinweis nicht, da gibt es
  nichts erneut zu versuchen.

## Korrelationen

Spearman-Korrelation zwischen Tagesreihen – Energie, Symptomlast, Reaktionen, Trinkmenge, nächtliches Aufwachen,
Schlafbeginn, Gewicht, Urin-SG und -Menge, Ruhepuls und systolischer Ruhe-Blutdruck, Anteil histaminreicher
Mahlzeiten, Anteil Reste, Bedarfsmedikation – nach Abzug des gleitenden 28-Tage-Medians. Das Intervall nutzt die
effektive Stichprobengröße n·(1 − rₓr_y)/(1 + rₓr_y) (Autokorrelation). Lag 0 = selber Tag (Richtung offen), Lag 1 =
Merkmal am Vortag; Vortages-Paare werden für jede Ergebnis-Reihe gebildet (Energie, Symptomlast, Reaktionen,
Ruhepuls). „Robust“ heißt: das Intervall schließt 0 auch nach Bonferroni-Korrektur über alle Paare aus.
Definitionsgemäß verwandte Paare (Symptomlast ↔ Reaktionen) entfallen. Eine Reihe braucht **nach** dem Trend-Abzug
mindestens 20 Werte (der Abzug braucht ≥ 7 Werte im 28-Tage-Fenster) – seltene Messungen fallen sonst als leere
Zeilen auf. Ruhepuls und Blutdruck stammen aus der Hauptlage (siehe unten).

## Dauermedikation: Vorher/Nachher

Code: `analysis/Therapy.kt` (Fenster, Hinweise, Störfaktoren), `analysis/BeforeAfter.kt` (Entscheidungsregel als reine
Funktion), `analysis/Adherence.kt` (Einnahmetreue). Ziel ist zu zeigen, was **nach** einer Änderung passiert ist – nicht, ob
sie die Ursache war.

- **Änderungspunkte** je Medikament aus den Phasen: Start (erste Phase oder Lücke > 1 Tag), Dosiswechsel (direkt
  folgende Phase mit anderer Tagesmenge = Dosis × Einnahmen ÷ Rhythmus), Absetzen (Ende ohne Folgephase, auch eine Pause).
  Bei „alle N Tage“ gilt eine Lücke bis N Tage noch als durchgehend. Geplantes wird erst ausgewertet, wenn es begonnen hat.
- **Fenster:** 4 ganze Wochen vor der Änderung und 4 Wochen nach der Anlaufzeit (beim Absetzen als Auswaschzeit),
  Wochenblöcke an der Änderung bzw. am Ende der Anlaufzeit ausgerichtet; die Fenster enden an der vorigen bzw. nächsten
  Änderung desselben Medikaments. Ist das Nachher-Fenster noch nicht vollständig, heißt es **läuft noch** – mit den
  bisherigen Zahlen, aber ohne Einordnung, damit wiederholtes Nachschauen keine Fehlalarme erzeugt.
- **Tage** für Reaktionen und Symptomlast: nur **Routinetage** (Abendfrage beantwortet, oder Check-in und mindestens 2 Mahlzeiten).
  „Beobachtete“ Tage enthalten jeden Tag mit Symptom; würde man ruhige Tage später seltener erfassen, entstünde eine
  Scheinverschlechterung. Die Gegenrechnung mit beobachteten Tagen läuft mit, die Oberfläche warnt, wenn sie die Einordnung ändert. Ein
  Wochenblock zählt ab 4 Routinetagen, eingeordnet wird ab 3 Blöcken je Seite.
- **Mit Abendantworten** wird nur eingeordnet, wenn sie in beiden Fenstern etwa gleich oft da sind (höchstens 15 Prozentpunkte
  Unterschied) und beide zu mindestens 70 % und etwa gleich aus Routinetagen bestehen; sonst heißt es **nicht vergleichbar**. Unbeantwortet
  bleiben vor allem ruhige Abende, und „mehr Beschwerden“ sagt von schlechten Tagen, die vorher niemand eingetragen hätte. Ein solcher Tag
  zählt als eine Reaktion. Steht nicht dabei, was es war, ist seine Symptomlast mit 2 geschätzt; unterscheidet sich der Anteil geschätzter
  Tage um mehr als 15 Prozentpunkte, gibt es für die Symptomlast keine Einordnung.
- **Kennzahlen:** Reaktionen pro 30 Tage (einmal über den ganzen Zeitraum geclustert, alle Quellen, ab Schwere 2; ein
  ungetimter SYMPTOM-Tag ohne getimte Reaktion zählt als 1), Symptomlast und Energie als Tagesmittel. Unter 4 Reaktionen in
  beiden Fenstern zusammen gibt es nur Zahlen.
- **Energie** zählt an allen Tagen mit einem Wert, auch wenn sonst nichts eingetragen ist; mehr ist besser. Anders als bei den
  Routinetagen kann hier vom Befinden abhängen, ob es überhaupt einen Wert gibt: Wer an guten Tagen weniger einträgt und das
  später ändert, sieht danach besser aus, ohne dass sich etwas geändert hat. Eingeordnet wird deshalb nur, wenn beide Fenster an
  mindestens 70 % der Tage einen Wert haben und die Anteile höchstens 15 Prozentpunkte auseinanderliegen; sonst heißt es
  **nicht vergleichbar**, mit den Zahlen, aber ohne Bereich.
- **Bereich:** je Seite der Quotient θ = Σ Werte / Σ Routinetage über die Blöcke; gepooltes t-Intervall über die
  Block-Residuen e = (Wert_Block − θ·Tage_Block)/mittlere Blockgröße mit K₁ + K₂ − 2 Freiheitsgraden. Mehrtägige
  Schübe machen benachbarte Wochen ähnlich: Die Tag-zu-Tag-Korrelation wird als ρ(k) = w·φᵏ aus Lag 1 und 2 geschätzt
  (jedes Segment um sein eigenes Mittel zentriert, also ohne Niveausprung) und das Intervall um den Faktor
  verbreitert, den diese Korrelation für genau diese Blocklage ergibt.
- **Einordnung:** weniger / mehr nach der Änderung (Bereich ohne 0) oder kein klarer Unterschied – dann mit „Besserung
  bis X nicht ausgeschlossen“. Bei N Vergleichen sind etwa N · 5 % zufällig auffällig; die Seite nennt das.
- **Hinweise und Störfaktoren:** Regression zur Mitte (Vorher-Mittel über dem 75. Perzentil der gleitenden
  4-Wochen-Mittel der bis zu 12 Wochen davor, soweit sie ähnlich oft beantwortet sind), andere Änderungen und Anlaufzeiten in den Fenstern (auch geschätzte),
  Austeste im Zeitraum, Wechsel von Symptom-Tags zu Symptom-Einträgen (Last nicht vergleichbar), Abende
  unterschiedlich oft beantwortet, Symptomlast unterschiedlich oft geschätzt, wenige oder ungleich viele Routinetage, deutlich veränderte
  Bedarfsmedikation, Einnahmen schon vor dem eingetragenen Start (≥ 50 % des Plans), Einnahmetreue nachher unter 80 %, Energie
  vorher und nachher unterschiedlich oft eingetragen.
- **Anlaufzeit** steht in der Phase (Formular-Vorschlag: Mastzellstabilisator 28, Leukotrien-Antagonist 14, H1/H2 7
  Tage) und ist kein Regler in der Auswertung: In den Testdaten sieht eine Anlaufzeit von 14 Tagen nach dem
  Cromoglicinsäure-Start zufällig „wirksam“ aus, 0 und 28 Tage nicht.

**Kalibrierung** (`TherapyTest`): Ohne Effekt schließt der Bereich die 0 in 3,7–7,6 % der Fälle aus (simulierte
Reihen mit latentem AR(1)-Schubprozess, φ = 0 / 0,5 / 0,8, 0,07 und 0,45 Reaktionen pro Tag; gemischte Tage der
Testdaten); der Test verlangt ≤ 10 %. Der zuerst geplante Perzentil-Bootstrap über Wochenblöcke gab 14–25 %, ohne die
Korrelations-Korrektur waren es bei φ = 0,8 rund 15 %. Die **Trennschärfe** ist mit 4 Wochen gering: Eine Halbierung der
Reaktionen wird in etwa 9–17 % erkannt, eine Reduktion um 80 % in 16–48 % (Symptomlast: 19–55 % bzw. 44–92 %).
„Kein klarer Unterschied“ heißt deshalb meist zu wenig Aussagekraft, nicht „wirkt nicht“. Ein belastbarer
N-of-1-Nachweis bräuchte Wechsel An/Aus/An in Absprache mit Ärztin oder Arzt.

Für die **Energie** ist zusätzlich simuliert, dass vorher bevorzugt gute Tage fehlen (Werte −3 bis +3, φ = 0 und 0,8). Ohne die
Grenzen zeigt der Vergleich dann bei bis zu 43 % der Änderungen einen Unterschied, den es nicht gibt, mit ihnen bei höchstens
10 %; sind beide Fenster vollständig gefüllt, sind es 5–8 %. Eine Verbesserung um eine ganze Stufe wird je nach Schwankung in
26–69 % der Fälle erkannt, um zwei Stufen in 65–100 %.

**Einnahmetreue:** je Phase und Tag geplante gegen genommene Einnahmen.
- **Zählt ohne Eintragen** ([ADR 0023](adr/0023-standing-medication.md)): Geplant heißt genommen, außer es ist etwas anderes notiert.
  Ein Eintrag zusätzlich ist eine Extra-Dosis und kann etwas Ausgelassenes am selben Tag ausgleichen. Vor dem Tag, an dem das
  eingeschaltet wurde, sagt ein fehlender Eintrag nichts; diese Tage zählen nicht mit.
- **Zählt nur mit Eintrag:** Tage ganz ohne Medikamenten-Einträge gelten als „nicht erfasst“ und nicht als vergessen.

Geplante Einnahmen machen einen Tag nie zu einem beobachteten und kommen in der Auslöser-Analyse nicht vor. Als Störfaktor eines
Austests zählt weiter jede Extra-Dosis (`IntakeRecord.beyondPlan`): ein Eintrag zusätzlich oder eine höhere Dosis als geplant.

## Versuche: anders als sonst?

Code: `core/analysis/TrialEvaluator.kt` (reine Funktion, läuft auch am Handy), `core/service/TrialService.kt`. Ein Versuch dauert ein paar
Tage; gefragt ist, ob sie anders waren als die Tage davor und danach ([ADR 0025](adr/0025-trials.md)). Es geht um ganze Tage, nicht um
Reaktionen nach Stunden, und nie darum, warum.

- **Anzeichen:** Energie (−3 bis +3) und die drei Abendantworten Durst, Nacht, Beschwerden (−1, 0, +1). Wer abends nie antwortet, wird nur
  an der Energie gemessen; dasselbe gilt für einen Versuch, zu dem die Abendantworten fehlen.
- **Tage des Versuchs:** alle außer den ausgelassenen, dazu der Tag nach dem letzten, weil sich manches erst dann zeigt. Der Tag darauf
  bleibt außen vor. Was über die **Nacht** gesagt wird, gehört zum Abend davor: Die Nacht vor dem ersten Tag zählt nicht zum Versuch, die
  nach dem letzten schon.
- **Gemacht oder nicht** sagt bei Mitteln auch, was genommen wurde. Bei einem Rhythmus (jeden zweiten Tag) gilt für die Tage dazwischen, was
  mit der letzten fälligen Einnahme war; vor der ersten ist noch nichts versucht.
- **Tage zum Vergleichen:** je Seite bis zu 14, die zu keinem anderen Versuch gehören. Je Seite müssen es mindestens 5 sein, sonst heißt es
  **zu wenige Tage zum Vergleichen**. An mindestens zwei Dritteln der Versuchstage und der Tage jeder Seite muss es eine Antwort geben, sonst
  heißt es **zu wenig eingetragen** (bei 70 % verdürbe eine fehlende Nacht einen Versuch über 3 Tage). Unterschied = Mittel im Versuch minus Mittel der beiden Seiten; langsame Trends heben sich so auf.
- **War es an Vergleichstagen genauso** (gegessen, genommen, dieselbe Dosis, auch weggelassen), bleiben sie im Vergleich, und das Ergebnis
  nennt ihre Zahl: Ein Unterschied sieht dann kleiner aus, als er ist, nie größer.
- **Maßstab** ist der eigene Kalender, ab einem Jahr vor dem ersten Versuch: Dasselbe Muster aus Versuchstagen und Seiten wird an jede
  andere Stelle gelegt, an der kein Versuch lief. Wie weit die Unterschiede dort streuen, sagt, was von selbst vorkommt, Schübe
  eingeschlossen. Unter 25 solchen Stellen gibt es **noch keine Einordnung**; dafür braucht es rund neun Wochen mit Antworten, den Versuch
  und die zwei Wochen danach eingerechnet, für längere Versuche mehr. Anzeichen, die sich fast nie ändern, bekämen einen zu engen Maßstab.
  Gerechnet wird deshalb so, als hätte es 6 abweichende Tage mehr gegeben.
- **Entschieden** wird über die Summe der vier Unterschiede, jeder in seinem Maßstab, gegen die t-Verteilung (zweiseitig 5 %). Die
  Freiheitsgrade sind so viele, wie der Kalender unabhängige Abschnitte hat (Stellen ÷ 1,5 Versuchslängen, mindestens 3). Ein einzelnes
  Anzeichen fällt nur mit einer strengeren Grenze auf (5 % geteilt durch die doppelte Zahl der Anzeichen).
- **Wiederholungen** derselben Sache (dieselbe Dosis, derselbe Name) werden gemittelt; der Zufall mittelt sich heraus, der Unterschied
  bleibt. Haben Handy und Server ohne Verbindung dieselbe Sache für dieselben Tage gestartet, zählen die Tage einmal.
- **Erst wenn die Tage danach vorbei sind**, wird eingeordnet, bis dahin stehen dort nur Zahlen. Ein neuer Versuch beendet die Zeit danach.

**Kalibrierung** (`TrialEvaluatorTest`, 13 Fälle: 45 bis 365 Tage Vorlauf, ein bis drei Versuche zu 3 bis 14 Tagen, ruhige und schubweise
Verläufe, seltene Anzeichen, ausgelassene Tage, bevorzugt fehlende ruhige Tage): Ohne Effekt wird in 2–7 % der Fälle etwas gesehen, der
Test verlangt ≤ 10 %. **Trennschärfe** bei einem mittleren Unterschied (eine Stufe weniger Energie, dazu deutlich öfter Durst, schlechte
Nächte und Beschwerden), 90 Tage Vorlauf, Spanne über ruhige bis schubweise Verläufe:

| Versuche zu je 5 Tagen | mit allen vier Antworten | nur mit der Energie |
|---|---|---|
| einer | 27–37 % | 14–18 % |
| zwei | 44–60 % | 22–32 % |
| drei | 58–75 % | 37–49 % |

Drei Versuche zu je 3 Tagen finden ihn in 63 % der Fälle, einer über 14 Tage in 35 %. **Wiederholen schlägt Verlängern**, und „kein klarer
Unterschied“ nach einem einzelnen Versuch heißt wenig; die Oberfläche sagt beides.

**In der übrigen Auswertung:** Ein Versuchs-Lebensmittel zählt in Auslöser-Suche und Austest wie gegessen: in der Mahlzeit bis zwei Stunden
um seine Uhrzeit, sonst für sich; ohne Uhrzeit nur bei den guten und schlechten Tagen. Steht es am selben Tag in einer Mahlzeit, zählt nur
die. Es macht einen Tag nie zu einem beobachteten, und eine Stufe eines Austests ist es nie. Ein Versuch mit einem Mittel steht neben der
Dauermedikation und ist keine Änderung der Therapie: kein Vorher/Nachher, aber ab 7 Tagen Blockgrenzen an Anfang und Ende. Kürzere
trennen nichts: Ein paar schlechte Tage ohne ein Mittel machen in der Simulation (2–8 % Fehlalarme) nichts zum Auslöser. Bleibt die Person
danach dabei und ändert die Dauermedikation, ist das eine Änderung wie jede andere; die Tage des Versuchs liegen dann in keinem der beiden
Fenster, ob sie davor endeten, mit ihr oder erst danach: Solange anders dosiert wird, ist über die neue Dosis nichts bekannt. Vorher/Nachher und Austeste nennen einen Versuch in ihrem
Zeitraum als Störfaktor. Ein geplanter Versuch, der nach einer schweren Reaktion nicht begonnen hat, zählt nirgends.

**Sicherheit** (`core/analysis/Safety.kt`, gemeinsam mit dem Austest): Reaktionen ab Grad 3 und Beschwerden an Atemwegen oder Kreislauf
während eines Versuchs oder am Tag danach gehören zu dem, was versucht wurde, auch wenn es kein Lebensmittel war; bei einem Mittel gleich
in welcher Dosis, und auch unter einem zweiten Eintrag mit demselben Namen. Es zählt, wann etwas war (`Moment`): ein Symptom in seinem
Augenblick, eine Reaktion ab Grad 3 solange sie dauert (ohne Ende sechs Stunden), weil niemand sagt, wann sie so schwer wurde, ein
nachgetragener Atemwegs- oder Kreislauf-Tag irgendwann an seinem Tag, höchstens bis zu seiner Uhrzeit oder dem Eintragen. Ein weiterer
Versuch damit verlangt eine Bestätigung für alles davon, und ein schon geplanter beginnt nicht. Sie gilt für die Einträge, die die Person
dabei gesehen hat, so schwer sie da waren, und für das, was da schon vorbei war (`Confirmation`). Was danach kommt, deckt sie nie.

## Austesten: Auswertung der Stufen

Code: `analysis/ChallengeEvaluator.kt`, `analysis/Safety.kt`. Alles ist Vorschlag – Ergebnisse bestätigt, Urteile setzt
und den Status übernimmt der Mensch ([ADR 0012](adr/0012-challenges-therapy-phases.md)).

- **Exposition je Stufe:** die verknüpfte Mahlzeit mit dem Lebensmittel; ist sie gelöscht (z. B. durch einen Re-Import)
  oder enthält das Lebensmittel nicht mehr, eine Mahlzeit ±3 h um die gespeicherte Zeit; ohne Verknüpfung die
  Mahlzeit mit dem Lebensmittel am Plantag (mehrere: die früheste, markiert; keine: ±1 Tag, markiert).
  Ausgewertet wird auch auf Vorschlägen, damit eine Reaktion nie hinter einer fehlenden Verknüpfung verschwindet.
- **Fenster:** bis zur nächsten Stufe, höchstens die Beobachtungszeit (Standard 72 h); die letzte Stufe volle
  Beobachtungszeit. Rechnung in absoluten Millisekunden (sommerzeitfest).
- **Vorschlag (erste zutreffende Regel):** nicht erfasst · kritisches Symptom (Grad ≥ 3 oder Atemwege/Kreislauf, ab
  Schwere 1) → kritisch · Exposition während einer laufenden Reaktion → unklar · Reaktion ab Schwere 2 im Fenster →
  Reaktion (auch vor Fensterende) · ungetimter SYMPTOM-Tag oder „mehr Beschwerden“ am Abend eines späteren Fenstertags →
  Reaktion, am selben Tag → unklar · Fenster offen → läuft · ein Fenstertag nicht beobachtet → unklar · Bedarfs-/Notfallmedikation (12 h vorher
  bis Fensterende), neu begonnenes Medikament oder Extra-Dosis → unklar (kann maskieren) · nur Schwere 1 → leicht ·
  sonst keine Reaktion.
- **Zufallsrate:** dieselbe Uhrzeit ±1 h an beobachteten Tagen der 8 Wochen vor dem Start (außerhalb laufender
  Reaktionen, ganzes Vergleichsfenster beobachtet, mindestens 10 Zeitpunkte): Anteil mit Reaktionsbeginn binnen 8 h
  bzw. im ganzen Fenster. In den Testdaten etwa 27 % bzw. 66–79 %. Es zählen nur Tage aus einer Zeit, in der etwa so viele Tage erfasst
  sind wie jetzt, und ein schlechter Tag ohne Uhrzeit zählt mit, wie bei der Stufe selbst.
- **Abbruch** wird empfohlen, sobald eine Stufe eine Reaktion oder ein kritisches Symptom hat.
- **Urteilsvorschlag:** kritisch oder Reaktion in Stufe 1 → nicht verträglich; erste Reaktion in einer späteren Stufe
  nach ruhigen Stufen → dosisabhängig (bei Stufen an Folgetagen auch Aufsummieren möglich); alle Stufen ruhig, erfasst
  und beobachtet → verträglich; sonst unklar. Eine einzelne Reaktion erst nach über 8 h oder bei einer Zufallsrate ab
  50 % (8 h) ergibt „unklar“.
- **Vorbedingungen:** 3 stabile, beobachtete Tage vorher (keine Reaktion, kein nachgetragener Symptom-Tag, keine
  Episode ohne Ende in den 7 Tagen davor); keine Medikamentenänderung in den 7 Tagen vorher und keine laufende
  Anlaufzeit (regelmäßige Medikamente ohne Phase werden genannt); Lebensmittel 3 Tage vorher nicht gegessen; sonst nur
  bekannte Lebensmittel (≥ 3× in 90 Tagen, nicht als meiden/dosisabhängig/im Test markiert, nicht auffällig in einem
  einzelnen Analyse-Durchlauf ohne Verschiebungen); kein anderer Austest.
- **Störfaktoren je Stufe:** neue und verdächtige Lebensmittel (24 h vorher bis Fensterende), Auslöser- und
  Umgebungs-Tags, Aktivität bis 4 h danach, Bedarfs-/Notfallmedikation, Reaktion in den 24 h davor; für den ganzen
  Test Medikamentenänderungen, zusätzliche Portionen, nicht erfasste Tage und andere Austeste. Zu jeder Reaktion die
  konkurrierenden Expositionen der 8 h davor.
- **Sicherheit:** „nur nach ärztlicher Rücksprache“ bei einer Reaktion ab Grad 3 bis 72 h oder einem Atemwegs-/
  Kreislauf-Symptom bis 24 h nach irgendeiner Mahlzeit mit dem Lebensmittel (gesamter Datenbestand), bei einer
  verknüpften Reaktion ab Grad 3 oder einer früheren kritischen Austest-Stufe. Starten verlangt dann eine frische
  Bestätigung. Ab Grad 3 zeigt die Stufe die Notfall-Labor-Checkliste.

## Labor: Einheiten und Tryptase-Regel

Code: `analysis/LabUnits.kt`, `analysis/LabReport.kt`. Begründung in [ADR 0013](adr/0013-labs-files.md).

**Einheiten.** Gespeichert wird jeder Wert genau wie im Befund. Für Diagramm und Regel erkennt `LabUnits`
gleichbedeutende Schreibweisen (µ/μ, mcg, IE, Gpt/l, 10⁹/l, Tsd./µl, /mm³, /Tag, „Krea“ …) und rechnet innerhalb
einer Art (Masse/Volumen, Masse/Masse, Masse/mol, Masse/24 h, Zellzahl/Volumen, Aktivität, Prozent, molar) nur mit
Zehnerpotenzen um – exakt mit Dezimalzahlen. `G/l` (Giga-Zellen) ist nicht `g/l` (Gramm): Der Zähler behält seine
Groß-/Kleinschreibung. Molare Umrechnungen gibt es nicht; µg/mmol Kreatinin ist eine andere Art als µg/g. Je Test
entsteht eine Reihe pro Art, die erste in der Einheit des Tests; umgerechnete Werte sind markiert. „über/unter
Referenz“ wird je Wert in seiner eigenen Einheit bestimmt, Werte mit Vergleichszeichen nur, wenn es eindeutig ist.

**Tryptase-20 %+2-Regel** (Valent et al., Int Arch Allergy Immunol 2012; Algorithmus J Allergy Clin Immunol Pract
2019), für jeden Wert mit Kontext „akut“ des mitgelieferten Tests „Tryptase“:

- Schwelle = 1,2 × Basis + 2 ng/ml, gerechnet in ng/ml und angezeigt in der Einheit des Tests. **Erfüllt** heißt
  akut ≥ Schwelle („um mindestens 20 % + 2“).
- **Basis:** der zeitlich nächste Wert mit Kontext „Basis“ (vorher oder nachher), der nicht während oder weniger als
  24 h nach einer Reaktion abgenommen wurde. Reaktionen sind dabei Episoden (offen = 6 h), Symptome ab Schwere 2
  (mit Dauer) und live erfasste SYMPTOM-Tags; ohne Uhrzeit wird der ganze Tag geprüft, ein nachgetragener
  SYMPTOM-Tag am Tag oder Vortag zählt mit. Gibt es nur solche Basiswerte, wird der nächste genommen und markiert.
  Fiele das Ergebnis mit einem anderen zulässigen Basiswert anders aus, steht „abhängig vom Basiswert“ dabei; alle
  anderen Basiswerte sind mit ihrer Schwelle aufklappbar.
- **Grenzwerte:** „< 1,0“ und „> 200“ sind Intervalle. Erfüllt bzw. nicht erfüllt nur, wenn es für jeden möglichen
  Wert gilt, sonst „nicht eindeutig“. Ohne Basis „kein Basiswert“, mit nicht umrechenbarer Einheit (z. B. nmol/l)
  „Einheit nicht vergleichbar“.
- **Zeitpunkt** zum Beginn der verknüpften Reaktion: < 30 min früh, 0,5–2 h optimal, 2–4 h im Fenster, > 4 h außerhalb.
  Erfüllt außerhalb von 4 h → „außerhalb des Konsens-Zeitfensters“; nicht erfüllt bei früher oder später Abnahme →
  „wenig aussagekräftig“. Ohne Abnahmezeit oder Verknüpfung bleibt der Zeitpunkt unbekannt.
- **Lesart:** eine Rechenhilfe. „Erfüllt das Konsens-Kriterium für eine Mastzellaktivierung – Bewertung mit
  Ärztin/Arzt“; unter der Schwelle „schließt eine Mastzellaktivierung nicht aus; milde oder lokale Reaktionen erfasst
  die Formel oft nicht“. Laborwerte sind keine Eingabe der Auslöser-Analyse.

## Vitals: Ruhewerte und Stehtest

Code: `analysis/RestingVitals.kt`, `analysis/StandTestEvaluator.kt`. Begründung in
[ADR 0014](adr/0014-vitals-stand-test.md).

**Ruhewerte.** Je Tag und Körperlage der Median von Puls, systolischem und diastolischem Blutdruck und SpO2 aus den
Einzelmessungen, ohne Messungen während einer Reaktion: Episode bis zu ihrem Ende (offen 6 h), Symptom ab Schwere 2
bis zum Ende seiner Dauer (ohne Dauer 1 h), live erfasster SYMPTOM-Tag (1 h). Stehtest-Werte gehören nie dazu.
Trends, Tabelle und Zusammenhänge nutzen die **Hauptlage** – die Lage mit den meisten Tagen mit Ruhewert, bei
Gleichstand sitzend, dann liegend. Vitals zählen nicht zu den „beobachteten Tagen“ und sind keine Eingabe der
Auslöser- oder Tage-Analyse; die Null-Kalibrierung ist davon unberührt.

**Stehtest** (NASA-Lean-Test: angelehnt, Fersen ~15 cm vor der Wand; Schellong: frei stehend; je 10 min liegen und
stehen). Messplan für Pulsoximeter und Blutdruckgerät: im Liegen Puls in Minute 8–10, Blutdruck in Minute 8 und 10;
im Stehen Puls jede Minute, Blutdruck in Minute 1, 3, 5 und 10. Ausgewertet wird, was eingetragen ist:

- **Basis:** Mittel der letzten zwei Werte im Liegen, Puls und Blutdruck getrennt. Hinweise bei nur einem Wert, bei
  mehr als 10/min Unterschied („Ruhepuls noch nicht stabil“), bei Ruhewerten vor Minute 5 und bei einem
  Ruhe-Blutdruck ≥ 140/90 (dann ist ein Abfall ≥ 30 mmHg systolisch aussagekräftiger).
- **Puls-Befund:** Anstieg gegen die Basis in den Stehminuten 1–10. *Erfüllt* bei ≥ 30/min in mindestens zwei
  Messungen (Freeman 2011, HRS 2015, Vernino 2021; zwei Messungen nach Raj et al., CMAJ 2022). Genau eine →
  *nicht eindeutig*. Keine und Werte bis mindestens Minute 9 → *nicht erfüllt*, aber nur bei vollständigen Tests;
  abgebrochene oder kürzere Tests sind *unvollständig*. Ohne Puls im Liegen *nicht beurteilbar*. Angezeigt: „k von n
  Messungen ≥ 30“, höchster Anstieg mit Minute, höchster Puls; über 120/min als Hinweis.
- **Blutdruck-Befund:** Abfall = systolisch ≥ 20 oder diastolisch ≥ 10 mmHg unter der Basis (Freeman 2011, ESC 2018).
  *Orthostatische Hypotonie* bei Abfall in Minute 3 oder in Minute 1–2, wenn die nächste Messung ihn bestätigt;
  mindestens zwei Messungen mit Abfall nach Minute 3 → *verzögert*; ein Abfall ohne spätere Messung → *unklar*;
  *kein Abfall* nur mit Basis, einer Messung bis Minute 3 und einer späteren; sonst *nicht beurteilbar*. Minute 0
  (die Anfangsreaktion direkt nach dem Aufstehen) zählt für keinen Befund. Systolisch anhaltend < 90 mmHg (zwei
  Messungen in Folge) ist ein Hinweis; der Pulsdruck steht nur als Zahl da.
- **Gesamtergebnis:** Puls erfüllt und kein Abfall → „entspricht dem Puls-Kriterium der POTS-Konsensdefinition“;
  Puls erfüllt, Blutdruck nicht ausreichend gemessen → „Puls-Anstieg, Blutdruck fehlt“; Puls erfüllt mit Abfall →
  „Puls-Anstieg mit Blutdruckabfall“; sonst ein Abfall → „Blutdruckabfall“; danach nicht eindeutig, nicht erfüllt,
  unvollständig, nicht beurteilbar (Reihenfolge in `StandTestEvaluator.overall`).
- **Lesart:** POTS ist eine klinische Diagnose (Beschwerden seit mindestens 3 Monaten, andere Ursachen wie
  Flüssigkeitsmangel, Medikamente oder Bettruhe ausgeschlossen) – das sagt jedes Ergebnis dazu. „Nicht erfüllt“
  schließt POTS nicht aus (Tagesform, Trinkmenge, Medikamente, Tageszeit). Blutdruckabfall, Abbruch wegen
  Beschwerden, Brustschmerz oder Atemnot → „mit Ärztin/Arzt besprechen“. Schwellen für Erwachsene; für Jugendliche
  (12–19 Jahre) gilt ≥ 40/min (nur als Hinweis).
- **Rahmenbedingungen** (gelesen, nicht gespeichert): Medikamente der 24 h davor (auch nach Plan), laufende Therapiephasen, Mahlzeiten
  und Trinkmenge der 2 h davor, Reaktion in den 24 h davor oder während des Tests. Die Vorabprüfung vor einem
  geführten Test warnt bei einer Reaktion in den letzten 24 h und einer schweren (Grad ≥ 3 oder Atemwege/Kreislauf)
  in 72 h.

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
  Jahr, von dem nur 120 Tage Einträge haben (Lücken dürfen die Schwelle nicht verfälschen) – einmal mit geschätzten
  Regimen und einmal mit Therapiephasen samt Dosiswechsel und Anlaufzeit als Blockgrenzen.

## Wo es in der App steht

- **Analyse** (`/analysis`): Reiter Auslöser (Karten für „verdächtig“/„beobachten“ mit Latenzprofil, Tabelle für den
  Rest, alle Vorkommen im Seitenpanel), Gute & schlechte Tage, Zusammenhänge (Heatmap + stärkste Paare).
- **Übersicht** (`/overview`): 7 Tage gegen die Vorwoche (Mittelwerte nur, wenn beide Wochen an mindestens 5 und etwa gleich vielen
  Tagen einen Wert haben), Hinweise der Analyse, letzte Reaktionen.
- **Lebensmittel**: gegessen, zuletzt, Anteil mit Reaktion danach und Einordnung je Lebensmittel; „im Austest“, „im Versuch“.
- **Versuche** (`/trials`): was läuft, was auf Vergleichstage wartet, was geht und was nicht; je Sache alle Tage auf einen Blick, Zahlen,
  Ergebnis und eigenes Urteil. Der laufende Versuch steht oben im Tagebuch.
- **Versuche → Austest in Stufen** (`/challenges`): Assistent, Stufen mit Vorschlag, Zufallsrate und Störfaktoren, Abschluss.
- **Medikamente → Dauermedikation**: Zeitleiste, Einnahmetreue, Vorher/Nachher; Trends zeigen Phasenwechsel, Versuche und Austeste.
- **Labor & Dokumente** (`/labs`): Verlauf je Test, Tryptase-Regel; die Regel steht auch bei der verknüpften Reaktion.
- **Vitals** (`/vitals`): Ruhewerte je Lage mit Einzelmessungen, Stehtests mit Puls- und Blutdruck-Befund; Ruhepuls
  und Blutdruck auch in Trends, Tabelle und Zusammenhängen.
- API: `/api/analysis/triggers` (+ `/{key}`), `/api/analysis/days`, `/api/analysis/correlations`,
  `/api/analysis/foods`, `/api/analysis/medications`, `/api/overview`, `/api/challenges/{id}/evaluation`,
  `/api/challenges/precheck`, `/api/trials` (+ `/check`, `/{id}/report`), `/api/labs/report`, `/api/vitals/report`, `/api/stand-tests/{id}/evaluation`,
  `/api/stand-tests/precheck`. Analyse-Ergebnisse werden je Parameter und Datenstand 10 Minuten zwischengespeichert;
  Änderungen an Austesten, Laborwerten, Dateien und Stehtests zählen dabei nicht als neuer Datenstand,
  Einzelmessungen nur für die Zusammenhänge.

## Abweichungen vom ersten Entwurf

- Statt z = (O − E)/√E entscheidet das CMH-z. Der einfache z-Wert überschätzt Auffälligkeiten, wenn die
  Vergleichsrate einer Zelle zufällig bei 0 liegt (bei den Testdaten: Haferflocken z = 7,0 statt 1,5).
- Statt alle Mahlzeiten 24 h nach einer Reaktion zu verwerfen, wird nur die aktive Reaktion ausgeschlossen und der
  Rest als eigene Phase verglichen. Bei häufigen Symptomen bliebe sonst kaum etwas übrig; die Vergleichbarkeit
  bleibt durch die Schichtung erhalten.
- Vorher/Nachher (Phase 4a): t-Intervall über Wochenblöcke mit Korrelations-Korrektur statt Perzentil-Bootstrap
  (14–25 % Fehlalarme bei ~4 Blöcken je Seite) und Routinetage statt beobachteter Tage (ergebnisunabhängig).
- Energie im Vorher/Nachher (Phase 3f): urteilt nur, wenn beide Zeiträume gut und etwa gleich oft gefüllt sind; geplant war
  derselbe Vergleich ohne diese Bedingung, der bei selektivem Eintragen bis zu 43 % Fehlalarme gibt.
- Versuche (Phase 3f): etwas weniger Trennschärfe als im Entwurf (zwei Versuche 44–60 % statt 50–66 %), weil Anzeichen, die sich fast nie
  ändern, sonst zu viele Fehlalarme gaben.
- Tryptase-Regel (Phase 4b): „≥“ statt „>“ aus der Skizze, wie im Konsens („mindestens 20 % + 2“); Basis ist der
  nächste Wert ohne Reaktion in den 24 h davor, nicht einfach der nächste.
- Stehtest (Phase 4c): Puls-Kriterium erst ab zwei Messungen ≥ 30 (eine Spitze heißt „nicht eindeutig“), „entspricht“
  nur mit gemessenem Blutdruck, abgebrochene Tests nie „nicht erfüllt“, Minute 0 zählt nicht. Neu gegenüber der
  Skizze: das Gesamtergebnis „nicht eindeutig“ und der Hinweis auf eine kurze Ruhephase (Ruhewerte vor Minute 5).
- Zusammenhänge (Phase 4c): Reihen zählen erst nach dem Trend-Abzug auf 20 Werte; vorher konnten seltene Reihen als
  leere Zeilen erscheinen.

## Grenzen

- Ein Hinweis bei einer Person ist kein Beweis; Störgrößen, die nicht erfasst werden (Zyklus, Wetter, Infekte),
  können Zusammenhänge erzeugen oder verdecken. Gemeinsam gegessene Lebensmittel lassen sich nur begrenzt trennen.
- Kumulative Effekte („Fass läuft über“) erfasst das Verfahren nur grob über Tage und Korrelationen.
- SYMPTOM-Tags aus der App tragen nur die Erfassungszeit; Latenzen auf ihrer Basis sind ungenau.
- Vorher/Nachher ist ein Vorher-Nachher-Vergleich einer Person: Trends, Jahreszeiten und andere Änderungen können
  einen Unterschied erzeugen oder verdecken; mit 4 Wochen je Seite werden nur große Änderungen sichtbar.
- Ein Versuch vergleicht Selbsteinschätzungen, und die Person weiß, dass sie gerade etwas ausprobiert. Unter 5 Tagen je Seite, bei vielen
  Lücken oder dicht aufeinanderfolgenden Versuchen gibt es nur Zahlen.
- Bei häufigen Reaktionen sagt eine Reaktion im 72-h-Fenster einer Austest-Stufe wenig; die Zufallsrate zeigt, wie
  wenig.
- Die Tryptase-Regel hängt an gut erfassten Zeitpunkten: Ohne Abnahmezeit und verknüpfte Reaktion fehlt die
  Einordnung des Zeitfensters, und ein falsch als „Basis“ markierter Wert verschiebt die Schwelle.
- Ein Stehtest zu Hause ersetzt keine Kipptisch-Untersuchung. Das Ergebnis hängt an Messzeitpunkten, Gerät, Tageszeit
  und Trinkmenge; die App rechnet nur die Konsens-Regel nach. Ruhewerte erkennen Reaktionen nur über die Zeit, nicht
  über den Grund einer Messung.
