---
paths:
  - "core/src/*/kotlin/com/mcas/core/analysis/{RestingVitals,StandTestEvaluator}.kt"
  - "core/src/*/kotlin/com/mcas/core/service/Vital*.kt"
  - "server/src/*/kotlin/com/mcas/server/api/StandTestService.kt"
  - "web/src/features/vitals/**"
  - "web/src/lib/vitals.ts"
---

# Vitals und Stehtest

- Vitals ([ADR 0014](../../docs/adr/0014-vitals-stand-test.md)): Ruhewerte = Median je Tag und Lage ohne Messungen während
  einer Reaktion (Symptom ohne Dauer 1 h), abgeleitet, nie gespeichert; Trends/Tabelle/Zusammenhänge nutzen die
  Hauptlage (meiste Tage, Gleichstand sitzend). Vitals nie in Auslöser-/Tage-Analyse oder „beobachtete Tage“.
- Stehtest: Werte als JSON-Dokument (nie `vital_entries`); Beschwerden nur als feste Codes
  (`StandTestEvaluator.SYMPTOMS`), **nie** als Symptom-Einträge (wären sonst Reaktionen). Zwei Befunde: Puls ≥ 30 in
  ≥ 2 Messungen der Stehminuten 1–10; Blutdruck-Abfall ≥ 20/10. „Entspricht dem Puls-Kriterium“ nur mit gemessenem
  Blutdruck ohne Abfall; abgebrochene/kurze Tests nie „nicht erfüllt“; Minute 0 zählt nicht. Wortwahl nie
  „positiv/negativ/normal/unauffällig“, kein POTS-Badge; Sicherheits-Checkliste nur im Browser (Bestätigung, keine Sperre).
- Geführter Stehtest: Zeit immer aus `Date.now()`-Differenzen (`lib/vitals.clockAt`), nie Ticks zählen – Browser
  drosseln Hintergrund-Tabs und gesperrte Bildschirme. Ton nur per Oszillator (CSP sperrt `data:`-Audio),
  `AudioContext` im Klick erzeugen; Wake Lock gibt es nur im sicheren Kontext. Im E2E die Zeit per
  `page.clock.install` + `fastForward` vorspulen (Uhr läuft danach normal weiter – Anzeigen mit Regex prüfen).
