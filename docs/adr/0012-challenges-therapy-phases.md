# 0012 – Austesten und Therapiephasen: Vorschlag statt Automatik

- **Status:** angenommen
- **Datum:** 28.11.2026

## Kontext

Phase 4a soll aus Hinweisen der Analyse Gewissheit machen (strukturierte Austests) und zeigen, was nach einer
Medikamentenänderung passiert (Therapiephasen). Beides berührt die Sicherheitsregeln aus
[ADR 0008](0008-safety-rules.md) und die Methodik aus [ADR 0007](0007-analysis-method.md): Ein Austest nach einer
schweren Reaktion ist gefährlich, und ein Vorher/Nachher-Vergleich wirkt leicht wie ein Wirksamkeitsnachweis.
Ein unabhängiges Design-Review mit Simulationen auf den Testdaten hat die Entwürfe vor der Umsetzung geprüft.

## Entscheidung

**Austesten**
- Das System schlägt vor, der Mensch entscheidet: Stufen-Ergebnisse werden vorgeschlagen und bestätigt, das Urteil
  setzt der Mensch, die Verträglichkeit des Lebensmittels ändert sich nur über „Als Status übernehmen“
  (`POST /api/challenges/{id}/apply-verdict`). „im Austest“ wird abgeleitet, nie in `tolerance` geschrieben.
- `status` (PLANNED/ACTIVE/DONE/ABORTED) und `verdict` (TOLERATED/DOSE_DEPENDENT/NOT_TOLERATED/UNCLEAR) sind getrennt;
  „abgebrochen“ ist nur ein Status. UNCLEAR übernimmt nichts in den Katalog.
- **Sicherheit: Bestätigung statt Sperre** (Wahl des Nutzers). Gab es nach dem Lebensmittel eine Reaktion ab Grad 3
  (bis 72 h), ein Atemwegs-/Kreislauf-Symptom (bis 24 h), eine verknüpfte Reaktion ab Grad 3 oder eine schwere
  Austest-Stufe, verlangt der Server zum Starten eine ausdrückliche, frische Bestätigung („mit Ärztin/Arzt
  besprochen, unter ärztlicher Aufsicht“), gespeichert als `safetyConfirmedAt`. Die Fenster decken jedes
  Analysefenster bis 24 h ab, damit der Assistent nie laxer ist als die „mit Arzt besprechen“-Markierung.
  „Kritisch“ bleibt wie in ADR 0008 (Grad ≥ 3 oder jedes Atemwegs-/Kreislauf-Symptom).
- Abbruch wird ab einer Reaktion mit Schwere 2 im Stufenfenster empfohlen (wie geplant). Weil bei häufigen Reaktionen
  in einem 72-h-Fenster schon zufällig meist eine beginnt, zeigt jede Stufe die **Zufallsrate** zur gleichen Uhrzeit
  aus den 8 Wochen davor; ein Urteilsvorschlag aus einer einzelnen späten Reaktion lautet „unklar“.
- Fehlend ist nicht „keine Reaktion“: Ein nicht vollständig erfasster Tag im Fenster macht den Vorschlag „unklar“.
- Höchstens ein aktiver Austest gleichzeitig. Austest-Mahlzeiten bleiben Teil der Auslöser-Analyse.

**Therapiephasen**
- Phasen ersetzen für ihr Medikament die geschätzten Regime; ohne Phase wird weiter geschätzt. Start, Dosiswechsel,
  Absetzen und das Ende der Anlaufzeit sind Blockgrenzen der Analyse. Weil die Grenzen nicht von Reaktionen
  abhängen, bleibt der Tages-Verschiebetest gültig; die Null-Kalibrierung läuft zusätzlich mit Phasen.
- Vorher/Nachher: je 4 ganze Wochen (Wahl des Nutzers) vor der Änderung und nach der Anlaufzeit, nur auf
  **Routinetagen** (Check-in und ≥ 2 Mahlzeiten – unabhängig von Symptomen). Entschieden wird mit einem gepoolten
  t-Intervall über Wochenblöcke, verbreitert um den Faktor, den die beobachtete Tag-zu-Tag-Korrelation für die
  Blocklage ergibt. Der geplante Perzentil-Bootstrap gab mit ~4 Blöcken je Seite 14–25 % Fehlalarme.
- Die Anlaufzeit steht in der Phase (vorbelegt nach Medikamentenart) und ist kein Regler in der Auswertung: In den
  Testdaten sieht eine Anlaufzeit von 14 Tagen zufällig „wirksam“ aus.
- Lesart: „nach“, nie „durch“; Hinweis auf Regression zur Mitte (Vorher-Fenster über dem 75. Perzentil der
  4-Wochen-Mittel davor) und auf geringe Trennschärfe.

## Konsequenzen

- Gemessene Fehlalarmrate des Vorher/Nachher-Vergleichs ohne Effekt: 3,7–7,6 % (Kalibrierungstest ≤ 10 %). Die
  Trennschärfe ist mit 4 Wochen gering (Halbierung der Reaktionen in ~9–17 % erkannt) – „kein klarer Unterschied“
  heißt meist zu wenig Aussagekraft.
- Häufiger Sicherheitshinweis bei Menschen mit vielen Atemwegs-/Kreislauf-Symptomen (bewusst so gewählt).
- Ein echter N-of-1-Nachweis bräuchte Wechsel An/Aus/An in Absprache mit Ärztin/Arzt; Vorher/Nachher zeigt nur,
  was nach einer Änderung geschah.
- Neuer Spaltentyp `ColType.JSON` für geordnete Dokumente (Austest-Stufen), wiederverwendbar ab Phase 4c.
