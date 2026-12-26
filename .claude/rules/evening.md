---
paths:
  - "core/src/*/kotlin/com/mcas/core/service/{EveningService,UsualMeals}.kt"
  - "core/src/*/kotlin/com/mcas/core/analysis/AnalysisData.kt"
  - "web/src/features/{journal,catalog}/**"
  - "web/src/lib/evening.ts"
---

# Abendantwort und übliche Mahlzeiten

- **Alles wie immer** ([ADR 0024](../../docs/adr/0024-evening-answer-usual-meals.md)): Abendantwort = `daily_logs.thirst`/`nightRating`/
  `complaints` (−1, 0 wie immer, +1; **NULL = nicht beantwortet, nie „wie immer“**), gesetzt über `EveningService.answer`.
  - Übliche Mahlzeiten werden **echte Einträge** mit `Ids.usualMealEntryId(id, date)`, nie abgeleitet. Eine andere Mahlzeit ±2 h steht
    für die übliche (Snack nur für Snack); ein gelöschter Eintrag heißt „nicht gegessen“ und kommt nur mit `newId` wieder.
  - Eine Antwort nennt übliche Mahlzeiten mit der `rev`, die die Person sah (`SeenUsualMealInput`), und wird nie gemischt: Hat jemand
    anders geantwortet, 409 `stale`, auch mit Merge-Header.
  - `complaints != null` macht den Tag beobachtet und zum Routinetag; „mehr Beschwerden“, die keine Reaktion mit Uhrzeit erklärt, ist ein
    schlechter Tag ohne Uhrzeit (`AnalysisData.untimedFrom`). Symptomlast ohne Angabe, welche: geschätzt (`GUESSED_BURDEN`), nie weglassen.
