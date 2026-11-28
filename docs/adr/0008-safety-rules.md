# 0008 – Sicherheitsregeln für Hinweise

- **Status:** angenommen
- **Datum:** 26.11.2026

## Kontext

Hinweise auf Auslöser können schaden, wenn sie als Gewissheit gelesen werden. Austests nach schweren Reaktionen sind
gefährlich. Das Werkzeug ist kein Medizinprodukt.

## Entscheidung

- Die Analyse setzt nie den Verträglichkeits-Status; das tut der Mensch (künftig nach einem bestätigten Austest).
- Lag im Fenster eines Kandidaten eine Reaktion ab Grad 3 oder mit Atemwegs-/Kreislauf-Symptomen, steht überall
  „mit Arzt besprechen – Re-Test nur unter ärztlicher Aufsicht“, unabhängig von den gewählten Quellen.
- Keine „schützend“-Listen; Rohzahlen vor Verhältnissen; ohne Signal heißt es „Zusatzrisiko bis X % nicht ausgeschlossen“.
- Ab Grad 3 zeigt die Reaktion eine Notfall-Labor-Checkliste (Tryptase-Zeitfenster).
- README und App-Texte: kein Medizinprodukt, ersetzt keine ärztliche Beratung, bei Anaphylaxie-Zeichen 112.
- Dieselben Regeln gelten für die geplante KI ([ai.md](../ai.md)).

## Konsequenzen

- Ehrliche, defensive Darstellung; etwas mehr Text in der Oberfläche.
- Neue Funktionen (Austesten, KI, Berichte) müssen diese Regeln übernehmen.
