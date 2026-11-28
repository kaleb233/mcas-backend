# 0006 – Was als Reaktion zählt

- **Status:** angenommen
- **Datum:** 26.11.2026

## Kontext

Reaktionen sind das Ergebnis, an dem die Analyse alles misst. Die Historie enthält nur SYMPTOM-Tags der App mit
Erfassungszeit; neue Erfassung kennt Symptome mit Beginn-Uhrzeit und Reaktionen (Episoden) mit Grad 1–4.

## Entscheidung

- Ereignisse: Symptom-Einträge ab Schwere 2 (Zeitpunkt = eingetragener Beginn), Episoden-Beginn und SYMPTOM-Tags, die
  live erfasst wurden (|Zeit − Erfassung| ≤ 2 min, gelten als „Zeit ungefähr“). Nachgetragene Tags zählen nur pro Tag.
- Bündelung (`analysis/Reactions.kt`): Eine Episode schluckt alles von 1 h vor Beginn bis 2 h nach Ende (offen = 6 h);
  sonst gehört ein Ereignis zur laufenden Reaktion, wenn es höchstens 2 h nach dem vorherigen kommt, maximal 6 h ab Beginn.
- Symptomlast eines Tages = Summe der höchsten Schwere je Organsystem; ein SYMPTOM-Tag zählt als Schwere 2 in seinem
  zugeordneten Organsystem, sonst unter „Sonstiges“.
- Aufwachzeiten mit dem alten Datumsfehler der App (22–26 h vor der Erfassung) werden nur in Lese-Sichten um 24 h
  korrigiert, gespeichert bleibt das Original.

## Konsequenzen

- Die Analyse funktioniert sofort auf der Historie; die Quellen sind in der Analyse wählbar, Tag-Reaktionen abschaltbar.
- Latenzen auf Basis von Tags sind ungenau; die Oberfläche kennzeichnet ungefähre Zeiten.
