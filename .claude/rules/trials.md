---
paths:
  - "core/src/*/kotlin/com/mcas/core/service/{Trial,Challenge}*.kt"
  - "core/src/*/kotlin/com/mcas/core/service/{Trials,Challenges,StandingIntakes}.kt"
  - "core/src/*/kotlin/com/mcas/core/analysis/{Safety,TrialEvaluator}.kt"
  - "server/src/*/kotlin/com/mcas/server/api/ChallengeService.kt"
  - "server/src/*/kotlin/com/mcas/server/analysis/ChallengeEvaluator.kt"
  - "web/src/features/{trials,challenges}/**"
  - "core/src/*/kotlin/com/mcas/core/analysis/{TherapyChanges,Blocks}.kt"
  - "core/src/*/kotlin/com/mcas/core/sync/PhoneSync.kt"
  - "server/src/*/kotlin/com/mcas/server/importexport/ImportService.kt"
  - "server/src/*/kotlin/com/mcas/server/api/ReportService.kt"
  - "server/src/*/kotlin/com/mcas/server/analysis/BeforeAfter.kt"
  - "web/src/lib/trials.ts"
---

# Versuche und Austeste

- Austeste ([ADR 0012](../../docs/adr/0012-challenges-therapy-phases.md)): Urteil und Verträglichkeit setzt **nur** der Mensch
  (`apply-verdict`), „im Austest“ wird abgeleitet; `status` ≠ `verdict` (UNCLEAR übernimmt nichts); höchstens ein ACTIVE;
  Starten im Sicherheitsfall nur mit frischer Bestätigung (`safetyConfirmedAt`, Server erzwingt 409). Die Auswertung
  (`GET …/evaluation`) schreibt nie; geänderte Mahlzeit-Links müssen lebend sein und das Lebensmittel enthalten.
- **Versuche** ([ADR 0025](../../docs/adr/0025-trials.md)): etwas (Lebensmittel, neues Mittel, andere Dosis, Weglassen, Alltag) von einem Tag bis
  zu einem anderen, höchstens einer zur Zeit (409 `trial_overlap`). Die Tage sind abgeleitet (`Trials`), gespeichert wird nur, was anders
  war (`skippedDates`); ein Versuchs-Lebensmittel zählt als gegessen, ohne Mahlzeit und ohne einen Tag erfasst zu machen.
  - Mit einem Mittel steht der Versuch **neben** der Dauermedikation und ändert nie eine Phase: Dosis, Uhrzeiten und Rhythmus stehen in ihm,
    die Einnahmen eines Tages leitet `StandingIntakes` aus Phasen, Versuchen und Notizen ab. Wer Phasen liest, um zu sagen, was genommen
    wird, muss Versuche dazunehmen (Dauermedikation, Beiblatt zum Ausweis, Arztbericht).
  - Er gilt von `Trial.begins` bis `Trial.ends`: Heute begonnen oder beendet heißt **ab jetzt** (`beginsAt`, `endsAt`), sonst zählen ganze
    Tage. Vorbei ist er, wenn `isOver` es sagt, nicht erst, wenn der letzte Tag um ist.
  - Geprüft (`checkDays`, `confirmed`) wird, was dazukommt: beim Start alles, beim Berichtigen neue Tage, eine andere Sache und ein neuer
    Beginn, im Abgleich nichts (`WriteContext.pushed`), sonst käme eine Zeile nicht an. Was aus einer Berichtigung folgt (`corrected`),
    rechnet `EntryService.change(…, follows)` an der Zeile aus, wie sie nach dem Mergen ist. Dabei auch nichts weglassen: `skippedDates`
    behält jeden Tag, und erst beim Lesen zählen nur die des Versuchs. Ohne `TrialInput.start` ist es nur eine Zeile.
  - Was eine Ärztin oder ein Arzt wissen muss, sagt nur `Safety`, für Versuche **und** Austeste. Es zählt, wann etwas war (`Moment`), nicht
    der Beginn der Reaktion: ein Symptom in seinem Augenblick, Grad ≥ 3 solange die Reaktion dauert. Gleicher Name im Katalog = dieselbe Sache.
  - Eine Bestätigung kommt als `safetyConfirmed` und nur, wenn die Person es **jetzt** sagt: Wer etwas anderes speichert, schickt keine mit
    (die alte bleibt). Sie gilt für genau diese Sache und für das, was die Person gesehen hat: Formulare schicken `ChallengeSafetyDto.known`
    als `safetyConfirmedFor` zurück; gibt es inzwischen mehr, kommt 409 `safety_confirmation_required` mit allem in `details`, und sie fragen
    noch einmal (`useConfirmation`: ein Haken gilt nur für die Gründe daneben). Gedeckt ist nie etwas Späteres (`Safety.Confirmation`) und
    nie etwas, das nicht dastand. Nicht an Uhren oder `updatedAt` hängen: Beides hat Lücken gerissen (ADR 0025).
  - Was gegen einen Versuch spricht, müssen Handy und Server beide wissen, sonst fragt eine Seite nicht oder das Falsche. Austeste kommen
    deshalb als Liste zum Handy (`Challenges`, `SyncPageDto.challenges`), nur zum Lesen, und beide rechnen dafür in der Zone des Servers
    (`SyncZone`; auf Reisen hat das Handy eine andere). Hinweise und Fragen am Handy gehen nach beiden Uhren (`Safety.clocks`), sonst fehlt
    einer. Wer in `Safety` etwas dazunimmt, das nicht abgeglichen wird, muss es auch dorthin bringen.
  - Vorausgeplant und davor etwas Schweres mit derselben Sache, das niemand besprochen hat = `held`: zählt nirgends, die Person sagt ihn ab
    oder plant ihn neu. Wer Versuche auswertet oder zeichnet, lässt solche weg. Das wird **gespeichert, nie beim Lesen ausgerechnet**:
    `TrialService.holdBack` folgt jedem Schreiben in eine der Tabellen `HELD_BY` (`EntryService.follow`), bis der erste Tag vorbei ist, und
    **setzt es nur, hebt es nie auf** – Handy und Server wissen nicht dasselbe und überstimmten sich sonst. Es gilt für einen Beginn, nicht
    für die Zeile: Im Abgleich hängt es an Sache und Beginn (kommen die von verschiedenen Seiten, zählt die mit der Sache), die Bestätigung
    an der Sache (`SyncTable.attached`, nie eine Frage). Wer an
    `EntryService` vorbei in diese Tabellen schreibt, ruft es selbst auf (Import, `PhoneSync`); was ein Handy schickt, wird erst beurteilt,
    wenn alles da ist (`EntryService.settle`).
  - Eine Gruppe (gleiche Sache) kann mehrere Zustände haben: `trialId` sagt, um welchen es geht (läuft vor wartet vor geplant vor dem
    neuesten). Auf zwei Geräten gestartet, zählen gemeinsame Tage einmal (`together`).
  - Eingeordnet wird erst, wenn die Tage danach vorbei sind; „wartend“ und „läuft“ gibt es deshalb nie zugleich. Ändert sich der
    Vergleich, muss `TrialEvaluatorTest` halten (≤ 10 % Fehlalarme), und `docs/analysis.md` nennt die neuen Zahlen. Welche Tage zählen,
    sagt `TrialSpan.days(sign)`: Eine Nacht gehört zum Abend davor. Nur mit der Energie verglichen (`signs`) sagt es die Oberfläche.
  - Das Ergebnis sagt „anders als sonst“, nie warum. „Kein klarer Unterschied“ steht nie ohne „heißt noch nicht, dass du es verträgst“.
    Nach einer Reaktion ab Grad 3 oder mit Atemwegen/Kreislauf lädt nichts zum Wiederholen ein.
  - Ein Versuch mit einem Mittel ist keine Therapieumstellung (`TherapyChange.trial`): kein Vorher/Nachher, eine Blockgrenze erst ab 7 Tagen,
    und führt er direkt in eine Änderung oder läuft da noch, sind seine Tage weder „Vorher“ noch „Nachher“ (`leadingTo`).
