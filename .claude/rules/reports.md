---
paths:
  - "core/src/*/kotlin/com/mcas/core/service/ProfileService.kt"
  - "server/src/*/kotlin/com/mcas/server/api/ReportService.kt"
  - "web/src/features/reports/**"
  - "web/src/lib/reports.ts"
---

# Profil, Arztbericht und Notfallausweis

- Profil ([ADR 0015](../../docs/adr/0015-doctor-report-emergency-card.md)): genau eine Zeile mit fester ID
  `UUIDv5(Seeds.NAMESPACE, "profile:singleton")`, Upsert per `PUT /api/profile` mit `baseRev` (0 = noch keins). Alles
  trägt die Person ein: **nie** Diagnosen vorschlagen (auch nicht aus Analyse, Tryptase oder Stehtest), Übernahme aus
  dem Katalog nur per Knopf und **nie mit Dosis**. Nicht im App-Import, aber in Gesamtexport und Backup. Grenzen
  und erlaubte Werte nur aus `Rules.Profile` (auch die App bearbeitet das Profil).
- Arztbericht (`GET /api/reports/doctor`): stellt nur zusammen, rechnet nichts Neues und schreibt nie. Auslöser-Hinweise
  („verdächtig“ + nachrangig „beobachten“) aus dem Standard-Analysezeitraum, Austeste nur mit dem Urteil des Menschen,
  kein Vorher/Nachher, Tagebuch-Notizen nur mit Häkchen. Wortwahl wie in der Web-App („nach“, nie „durch“) – ein Vitest
  prüft `reports`, `profile` und `card`.
- Notfallausweis: nie still kürzen – auf der Karte nur ganze Einträge, sonst „+N → Beiblatt / see sheet“, plus
  Überlauf-Prüfung im DOM; das Beiblatt hat alles. Überschriften über `i18n.getFixedT('de'/'en')`. Druckauftrag des
  Berichts in `localStorage` (`mcas.report.job`, nie in der URL), beim Abmelden löschen.
- Druckseiten (`/print/*`, außerhalb von `AppLayout`): eigene CSS-Klassen mit Präfix (`.mcas-paper`, `.mcas-ec-*`) –
  `.mcas-card` ist die Karten-Klasse der ganzen App (ein Konflikt ließ alle Karten auf 85,6 mm schrumpfen). `@page`
  je Druckseite als eigenes `<style>`; Papier immer schwarz auf weiß (Dunkelmodus egal); Diagramme mit
  `renderer="svg"`, fester Breite, ohne Animation; `data-ready` erst nach `document.fonts.ready` + `img.decode()`.
  Im E2E `page.pdf({ preferCSSPageSize: true })` (nur Chromium; A4 kommt als 594,96 × 841,92 pt). Mantine-`Switch`:
  das unsichtbare Input liegt über dem Label – im E2E `getByRole('switch', { name }).check()`.
