---
paths:
  - "core/src/*/kotlin/com/mcas/core/analysis/**"
  - "core/src/*/kotlin/com/mcas/core/service/{DayService,FindingsService}.kt"
  - "core/src/*/kotlin/com/mcas/core/contract/FindingsContract.kt"
  - "server/src/*/kotlin/com/mcas/server/analysis/**"
  - "web/src/features/{analysis,overview,trends}/**"
  - "docs/analysis.md"
---

# Reaktionen und Analyse

Die Methodik steht verbindlich in `docs/analysis.md`. Auslöser und Tage rechnet `core`, auf dem Server und am Handy ([ADR 0026](../../docs/adr/0026-analysis-in-core.md)):
erst alles lesen, dann ohne Datenbank rechnen. Nach einer gewollten Änderung der Methode `UPDATE_GOLDEN=1` für `FindingsContract`, der Unterschied
gehört in den PR.

## Reaktionen (Basis der Analyse)

- Ereignisse: Symptom-Einträge ab Schwere 2 (`timestamp` = Beginn, nicht Erfassung), Episoden-Beginn und SYMPTOM-Tags,
  die live erfasst wurden (|timestamp − createdAt| ≤ 2 min, gelten als „Zeit ungefähr“). Nachgetragene SYMPTOM-Tags
  zählen nur auf Tagesebene.
- `EpisodeSummaryDto.critical` = `Safety.critical` des Clusters der Episode (`Rules.discussWithDoctor`); Clients zeigen
  den Arzt-Hinweis, wenn `critical` oder ihre eigene Rechnung zutrifft (ältere Server senden das Feld nicht).
- Cluster (`Reactions.cluster`): Episoden schlucken Ereignisse von 1 h vor Beginn bis 2 h nach Ende (offen = 6 h);
  sonst gehört ein Ereignis zur laufenden Reaktion, wenn es ≤ 2 h nach dem vorherigen kommt, max. 6 h ab Beginn.
- Symptomlast eines Tages = Σ über Organsysteme der Max-Schwere. Ein SYMPTOM-Tag zählt als Schwere 2 im Organsystem
  seines `symptomDefId`, ohne Zuordnung unter OTHER.
- Nacht-Normalisierung nur in Lese-Sichten: Aufwach-Zeit 22–26 h vor `createdAt` → +24 h (Alt-Bug der App).

## Analyse

- Vergleich in Zellen Uhrzeit-Slot × ~4-Wochen-Block × Phase (kurz nach Reaktion ja/nein); kleine Zellen werden je
  Slot/Phase gepoolt. Mahlzeiten während einer aktiven Reaktion zählen nicht. Blockgrenzen aus `TherapyChanges`:
  Therapiephasen (Start, Dosiswechsel, Absetzen, Ende der Anlaufzeit), für Medikamente ohne Phase geschätzte Regime.
- Entscheidung: CMH-z gegen das 95. Perzentil des Maximums über Tages-Verschiebungen (nur über **beobachtete** Tage
  verschieben – sonst verschlucken Lücken Reaktionen und die Schwelle fällt). `verdächtig` = z > Schwelle, O ≥ 3, n ≥ 5.
- Null-Kalibrierung ist ein Test (`AnalysisTest`, auch mit Phasen): Änderungen an der Methode müssen ihn bestehen (≤ 10 % Fehlalarme).
- Vorher/Nachher (`BeforeAfter`): 4 Wochen je Seite auf Routinetagen, gepooltes t-Intervall mit Korrelations-Korrektur,
  laufende Fenster ohne Einordnung; Kalibrierung in `TherapyTest` (≤ 10 %). Wortwahl „nach“, nie „durch“. Energie zählt an allen
  Tagen mit Wert, wird aber nur eingeordnet, wenn beide Fenster etwa gleich oft gefüllt sind (`equallyFilled`): Ob sie eingetragen
  wird, kann vom Befinden abhängen, und dann täuscht der Vergleich (ohne die Grenze bis 43 % Fehlalarme).
- Nie den Verträglichkeits-Status automatisch setzen; keine „schützend“-Listen; Grad ≥ 3 / Atemwege / Kreislauf im
  Fenster → „mit Arzt besprechen“ (unabhängig von den gewählten Quellen).
- **Nur Zeiten vergleichen, in denen etwa gleich viele Tage erfasst sind** (`Stretches`): Fehlende Tage sind die ruhigen, und was in einer
  Zeit ohne sie gegessen wurde, sähe wie ein Auslöser aus (9–23 % Fehlalarme statt 3–6 %). Gilt für jede neue Auswertung, die Tage über
  die Zeit vergleicht; Mittelwerte zweier Zeiträume nur, wenn beide etwa gleich gut gefüllt sind (`BeforeAfter.equallyFilled`).
- Austest-, Labor-, Datei-, Stehtest- und Profil-Writes zählen nicht zur Analyse-Cache-Version (`FindingsService.IGNORED_TABLES`);
  `vital_entries` zählt nur für die Zusammenhänge (`version(withVitals = true)`); Phasen schon (Blockgrenzen).
- Analyse-Ergebnisse sind gecacht (Schlüssel: Parameter + höchste `rev` + Epoche, 10 min); Tests rufen Engines direkt.
