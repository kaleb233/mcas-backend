---
paths:
  - "core/src/*/kotlin/com/mcas/core/service/{ScheduleService,SchedulePlan,StandingIntakes}.kt"
  - "core/src/*/kotlin/com/mcas/core/analysis/{Adherence,TherapyChanges,Regimens}.kt"
  - "server/src/*/kotlin/com/mcas/server/api/ScheduleSuggestions.kt"
  - "server/src/*/kotlin/com/mcas/server/analysis/{Therapy,BeforeAfter}.kt"
  - "web/src/features/{catalog,journal,reactions}/**"
  - "web/src/lib/standing.ts"
---

# Therapiephasen und Dauermedikation

- Therapiephasen: keine Überlappung je Medikament (409 `schedule_overlap`), Dosiswechsel über `POST …/change` (atomar).
  Lebensmittel/Medikamente mit Austest bzw. Phase sind „in use“ und kommen nach Handy-Löschung archiviert zurück.
- **Dauermedikation** ([ADR 0023](../../docs/adr/0023-standing-medication.md)): Einnahmen werden aus Phasen und Notizen abgeleitet
  (`StandingIntakes`), **nie gespeichert**, und machen keinen Tag „erfasst“ oder „beobachtet“. `countsFrom`/`countsUntil` sind
  Zeitpunkte (0 = zählt nur mit Eintrag bzw. nicht ausgeschaltet); `paused` heißt „bis auf Weiteres aus“, nicht beendet.
  - Phasen als Ganzes ändert nur `SchedulePlan` (Grundlage: höchste `rev` der Phasen des Medikaments). Dieselbe Anfrage noch
    einmal ändert nichts, weil dasselbe herauskommt; `SchedulePlanTest` prüft das mit Zufallsfolgen.
  - Notiz = `intake_exceptions` mit `Ids.intakeId(medicationDefId, date, time)`; hängt am Medikament, nicht an der Phase. Beim
    Ändern immer `StandingIntakeDto.notedTime` und `rev` schicken. Zurücksetzen heißt `taken = true` ohne Dosis, nie löschen;
    gelöscht wird sie nur mit der Phase (`ScheduleService.delete`) oder dem Medikament. `taken` und `dose` werden nie gemergt.
  - Im Tagesverlauf steht jede Einnahme an ihrer Uhrzeit (`useStandingDay`), grau und mit „zählt dann von selbst“, solange sie noch kommt. Nichts
    Eingerichtetes darf heute fehlen: Einrichten zählt ab dem Beginn von heute, nach einem Eintrag von heute erst zwei Stunden danach
    (`countsSince` in Web und App), und was nur mit Eintrag zählt, steht darüber, bis es eingetragen ist (`withoutEntry`). Aus- und wieder
    Einschalten gelten ab jetzt.
  - `countsFrom` auf 0 setzen nimmt auch, was die Phase bisher gezählt hat, und lässt sich nicht zurücknehmen: Formulare sagen das
    vorher. Zusammenfassungen über mehrere Tage nennen jede geplante Dosis einzeln, sonst verschwindet eine Dosisänderung.
  - Wer Einnahmen zählt oder zeigt, nimmt `IntakeRecord` bzw. `standing` dazu, nicht nur `medication_entries`. Ein Eintrag an
    einem Tag, der von selbst zählt, ist eine Extra-Dosis.
  - Nie eine Dosis oder Änderung vorschlagen; Ändern, Pausieren und Beenden zeigen „Änderungen mit Ärztin/Arzt besprechen“.
