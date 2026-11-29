# 0015 – Arztbericht und Notfallausweis: Druckseiten im Browser, Profil selbst eingetragen

- **Status:** angenommen
- **Datum:** 29.11.2026

## Kontext

Phase 4d bündelt die gesammelten Daten für zwei Anlässe: einen **Arztbericht** für einen Zeitraum (Termin) und
einen **Notfallausweis** (Alltag, Notaufnahme, Reisen). Grundsatzfragen:

- Wo entsteht das Dokument: im Server (PDF-Bibliothek, eigene Schriften und Layout in Kotlin) oder im Browser?
- Was steht im Bericht, und wie bleibt er bei der Wortwahl der Sicherheitsregeln ([ADR 0008](0008-safety-rules.md),
  [0012](0012-challenges-therapy-phases.md)–[0014](0014-vitals-stand-test.md))?
- Woher kommen Diagnosen, Dosen und Notfallplan, und was darf die App dabei vorschlagen?
- Wie passt ein Ausweis auf eine Scheckkarte, ohne still etwas wegzulassen?

Ein unabhängiges Review (Code, Druckverhalten der Browser, Sicherheitsregeln) hat den Entwurf vor der Umsetzung
geprüft; seine Punkte (Schreibweg des Profils, Kartenmaß, Dunkelmodus, Bereitschaft vor dem Drucken,
Vorschaubilder statt Originale, Foto-Filter, feste Daten im E2E) sind eingearbeitet.

## Entscheidung

**Druckseiten im Browser statt Server-PDF** (Wahl des Nutzers)
- `/print/report` und `/print/card` liegen außerhalb des App-Rahmens (eigene Anmelde-Prüfung), weil Navigation und
  Kopfleiste das Papier verschieben würden. „Drucken“ öffnet den Druckdialog des Browsers, „Als PDF speichern“ macht
  daraus eine Datei.
- Eigene Druck-CSS: Papier ist immer schwarz auf weiß (`color-scheme: light`, unabhängig vom Dunkelmodus der App),
  Farbe nur als Schmuck (der rote Balken der Karte mit `print-color-adjust: exact`). Schlichte Blöcke und `<table>`
  statt Flex/Grid, Zeilen und Karten mit `break-inside: avoid`, Überschriften mit `break-after: avoid`. `@page` steht
  je Druckseite in einem eigenen `<style>` (Bericht A4 mit Rändern, Ausweis A4 ohne Ränder).
- Das Wochen-Diagramm nutzt den SVG-Renderer mit festem Maß und ohne Animation (ein Canvas wird beim Drucken unscharf
  oder bleibt leer). „Drucken“ ist erst aktiv, wenn Schriften geladen und Bilder dekodiert sind (`data-ready`).
- Der Druckauftrag (Zeitraum, Abschnitte, Fotos, Anliegen) liegt in `localStorage`, nicht in der URL, weil Chrome
  die URL in die Fußzeile druckt. Die Anliegen sind persönlich und werden beim Abmelden gelöscht.
- Kein PDF-Paket im Server: kein zweiter Layout- und Schriften-Code, die Browser drucken gut. Der Preis: Das Ergebnis
  hängt etwas vom Browser ab; die Druckseiten sagen deshalb, was im Dialog einzustellen ist.

**Ein Server-Endpunkt rechnet den Bericht**
- `GET /api/reports/doctor?from&to` liefert alles in einem Stand (`DoctorReportDto`), schreibt nie und ist
  serverseitig testbar; der Browser wählt nur Abschnitte und Fotos. Später können App und KI denselben Endpunkt
  nutzen.
- Inhalt (nur Zusammenstellung, keine neuen Auswertungen):
  - Kennzahlen, Wochenreihe und Ruhewerte der Hauptlage
  - Symptome je Organsystem
  - Episoden und kritische Reaktionen ohne Episode mit Akut-Medikation (Bei-Bedarf- und Notfall-Medikamente von
    30 min vor Beginn bis 2 h nach Ende) und Tryptase-Regel
  - Einnahmen je Medikament (auch ohne Therapiephase) und Therapiephasen mit Einnahmetreue im Zeitraum
  - Laborwerte wie im Befund
  - Auslöser-Hinweise und Austeste
  - Lebensmittel nach eigener Einstufung
  - Stehtests
  - Fotos: nur Metadaten; gedruckt werden die Server-Vorschaubilder ohne EXIF/GPS
- **Auslöser-Hinweise: „verdächtig“ und „beobachten“** (Wahl des Nutzers). „Beobachten“ steht in einer eigenen,
  nachrangigen Tabelle mit der Zufallsrate. Beide kommen aus dem Standard-Analysezeitraum mit den
  Standard-Einstellungen, nicht aus dem Berichtszeitraum: Evidenz sammelt sich über Monate, ein Monat allein ergäbe
  fast nur „nicht beurteilbar“. Der Bericht nennt den Analysezeitraum.
- Austeste zeigen nur das vom Menschen gesetzte Urteil, nie den Vorschlag der Auswertung, mit dem Hinweis „selbst
  durchgeführt“.
- **Kein Vorher/Nachher im Bericht:** Mit 4 Wochen je Seite erkennt es nur große Änderungen und wäre auf Papier leicht
  als Wirkungsnachweis zu lesen. Therapiephasen mit Daten und Einnahmetreue reichen.
- Freitext-Notizen aus dem Tagebuch nur mit eigenem Häkchen (standardmäßig aus).
- Wortwahl wie in der App: „nach“, nie „durch“; „Hinweis, kein Nachweis“; „erfüllt das Konsens-Kriterium“,
  „entspricht dem Puls-Kriterium“. Der Kopf sagt „Selbst erfasste Daten – kein Medizinprodukt; Auswertungen sind
  Hinweise, keine Diagnosen“. Ein Vitest prüft die Texte von Bericht, Profil und Ausweis auf „positiv“, „negativ“,
  „normal“, „unauffällig“ und „durch“.

**Profil: alles selbst eingetragen**
- Tabelle `profile` mit genau einer Zeile und fester ID (`UUIDv5(Seeds.NAMESPACE, "profile:singleton")`, auch für die
  künftige App). Listen (Diagnosen, Unverträglichkeiten, Notfallmedikation, Kontakte, Ärztinnen/Ärzte) sind
  JSON-Dokumente.
- `GET` liefert ohne gespeicherte Zeile ein leeres Profil mit `rev = 0`; `PUT` braucht `baseRev` (sonst 409 `stale`)
  und legt beim ersten Mal an. Das Profil ist in Gesamtexport und Backup, nicht im App-Import und nicht im
  Analyse-Cache.
- **Die App schlägt keine Diagnosen vor**, auch nicht aus Analyse, Tryptase-Regel oder Stehtest. Den Status
  „gesichert“ oder „Verdacht“ setzt die Person; auf dem Ausweis steht „V. a. / suspected“.
- „Aus Katalog übernehmen“ nur per Knopf:
  - Notfall-Medikamente übernehmen **nur den Namen**, nie die Standard-Dosis; die Dosis kommt aus dem ärztlichen Plan.
  - „Meiden“-Lebensmittel werden Unverträglichkeiten der Art Lebensmittel, nicht schwer.
  - Ein später gelöschtes Medikament macht das Profil nicht unspeicherbar.
- Der Notfallplan wird wörtlich aus dem ärztlichen Plan übernommen, mit „von“ und „Stand“; die App hat keine Vorlage.
- Bearbeitet wird das Profil unter Berichte → Notfallausweis, nicht unter Einstellungen wie in der Roadmap skizziert:
  Es dient vor allem dem Ausweis, und die Vorschau steht daneben.

**Ausweis: Karte + A6-Beiblatt, zweisprachig** (Wahl des Nutzers)
- Ein A4-Blatt ohne Browser-Ränder. Darauf:
  - die Karte, 85,6 × 54 mm in echten Millimetern, Vorder- und Rückseite nebeneinander mit Falz in der Mitte
  - darunter das Beiblatt im A6-Format
  - eine 50-mm-Prüflinie und der Hinweis „bei 100 % drucken, nicht ‚An Seite anpassen‘“
- Überschriften auf Deutsch und Englisch über feste Übersetzungen, unabhängig von der Sprache der Oberfläche; Inhalte
  wie eingetragen.
- Karte vorne: Name, Geburtsdatum, bis zu 2 Diagnosen, „Notruf / Emergency: 112“, erster Notfallkontakt.
- Karte hinten: bis zu 3 Notfall-Medikamente mit Dosis, bis zu 4 Arzneimittel- und Hilfsstoff-Unverträglichkeiten
  (schwere zuerst), erste Ärztin bzw. erster Arzt, Stand, „selbst erstellt“.
- **Nie still gekürzt:** Die Karte zeigt nur ganze Einträge, der Rest steht als „+N → Beiblatt / see sheet“ da. Passt
  ein langer Text trotzdem nicht, warnt die Seite (Überlauf-Prüfung im DOM).
- Das Beiblatt enthält alles: auch Hilfsstoffe aus dem Medikamenten-Katalog, laufende Therapiephasen,
  Narkose/Kontrastmittel, Blutgruppe (optional) und „Selbst erstellt – keine ärztliche Bescheinigung“. Es wächst und
  geht auf Seite 2 weiter, statt abzuschneiden. Lebensmittel und „Sonstiges“ (z. B. Latex) stehen nur hier.

## Konsequenzen

- Das Druckergebnis hängt vom Browser ab: Kopf- und Fußzeilen sowie die Skalierung stellt die Person im Druckdialog
  ein. Die CI prüft nur Chromium (Kartenmaß, eine A4-Seite für den Ausweis, mehrere für den Bericht).
- Der Ausweis ist selbst erstellt und keine ärztliche Bescheinigung; einen ärztlich ausgestellten Notfallausweis oder
  Notfallplan ersetzt er nicht.
- Auslöser-Hinweise im Bericht können sich mit neuen Daten auch für einen vergangenen Berichtszeitraum ändern, weil
  sie aus dem Analysezeitraum stammen.
- Ein Profil je Installation (Single-User).
