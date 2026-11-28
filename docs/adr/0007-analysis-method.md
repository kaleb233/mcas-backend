# 0007 – Analyse-Methodik: geschichteter Vergleich und Tages-Verschiebetest

- **Status:** angenommen
- **Datum:** 26.11.2026

## Kontext

Ein naiver Vergleich „Mahlzeiten mit X gegen Mahlzeiten ohne X“ macht die Tageszeit zum Störfaktor und erzeugt bei
vielen Kandidaten Zufallstreffer. Ein Statistik-Review vor der Umsetzung hat das auf den Testdaten gezeigt: Haferflocken
landeten zufällig auf „verdächtig“, und die ursprünglichen Schwellen gaben in 36 % der Null-Läufe einen Fehlalarm.

## Entscheidung

Vollständig beschrieben in [analysis.md](../analysis.md). Kurz:

- Vergleich in Zellen Uhrzeit-Slot × ~4-Wochen-Block (neuer Block bei Medikamentenwechsel) × Phase (kurz nach einer
  Reaktion ja/nein); Mahlzeiten während einer aktiven Reaktion zählen nicht; kleine Zellen werden gepoolt.
- Entscheidung per geschichtetem Cochran-Mantel-Haenszel-z gegen das 95. Perzentil des Maximums über Verschiebungen
  aller Reaktionen um ganze **beobachtete** Tage.
- Kategorien verdächtig / beobachten / kein Signal / nicht beurteilbar / zu wenig Daten.

Abweichungen vom freigegebenen Entwurf, jeweils mit Grund:

1. CMH-z statt (O − E)/√E – der einfache Wert überschätzt Auffälligkeiten, wenn eine Vergleichsrate zufällig 0 ist
   (Haferflocken z = 7,0 statt 1,5).
2. Die 24 h nach einer Reaktion sind eine eigene Schicht statt ausgeschlossen – sonst bliebe bei häufigen Symptomen
   kaum etwas übrig.
3. Verschoben wird nur über beobachtete Tage – Lücken ohne Einträge würden sonst Reaktionen „verschlucken“ und die
   Schwelle senken.

## Konsequenzen

- Gemessene Fehlalarmrate in 300 Null-Läufen: 3,7 % (Auslöser) und 3,3 % (Tage); der Test `AnalysisTest` sichert
  dauerhaft ≤ 10 % ab, auch über einen Zeitraum mit langen Lücken.
- Auf den Testdaten werden Tomate und Käse erkannt, Haferflocken nicht.
- „beobachten“ ist nicht familienweise abgesichert; bei wenig Daten bleibt vieles „nicht beurteilbar“.
- Jede Änderung an der Methode muss den Null-Test bestehen.
