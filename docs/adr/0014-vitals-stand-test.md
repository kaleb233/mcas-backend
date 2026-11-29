# 0014 – Vitals und Stehtest: Ruhewerte abgeleitet, zwei Befunde statt Urteil

- **Status:** angenommen
- **Datum:** 29.11.2026

## Kontext

Phase 4c bringt Einzelmessungen (Puls, Blutdruck, SpO2 mit Körperlage) und einen Stehtest zur POTS-Abklärung
(NASA-Lean-Test oder Schellong). Grundsatzfragen: Wie liegen Stehtest-Werte neben den Einzelmessungen, ohne die
Ruhewerte zu verfälschen? Wie wird ein Stehtest ausgewertet, ohne zu diagnostizieren
([ADR 0008](0008-safety-rules.md), Muster der Tryptase-Regel aus [ADR 0013](0013-labs-files.md))? Wie sicher ist
ein Test, den die App anleitet? Und wie kommen Vitals in die Analyse, ohne ihre Kalibrierung zu stören
([ADR 0007](0007-analysis-method.md))? Ein unabhängiges Review (Konsens-Literatur, Browser-Verhalten, Code) hat den
Entwurf vor der Umsetzung geprüft; seine zwei Blocker (kein „erfüllt“ ohne Blutdruck, abgebrochene Tests nie „nicht
erfüllt“) sind eingearbeitet.

## Entscheidung

**Datenmodell**
- `vital_entries`: eine Messung mit Datum, Zeit, Lage (SUPINE/SITTING/STANDING), Puls, Blutdruck (nur als Paar,
  systolisch über diastolisch) und SpO2, mindestens ein Wert.
- `stand_tests`: Protokoll, Modus (geführt/nachgetragen), Status (vollständig/abgebrochen, mit Stehminute und Grund)
  und die Messwerte als **ein JSON-Dokument** (`readings`, wie die Austest-Stufen) statt `vital_entries.standTestId`
  aus der Skizze: Der Test wird als Ganzes gespeichert und bearbeitet, und seine Werte mischen sich nie in die
  Ruhewerte. Je Phase und Minute höchstens ein Wert; Minuten 1–30 im Liegen, 0–30 im Stehen.
- **Beschwerden im Stehtest sind feste Codes im Dokument** (Schwindel, Sehstörung, Herzklopfen, Übelkeit, Schwitzen,
  Zittern, Kopfdruck, Schwäche, Rötung, blau-rote Füße, Brustschmerz, Atemnot), keine Symptom-Einträge: Sonst
  zählten vom Test ausgelöste Beschwerden als Reaktionen, und Kreislauf-Symptome lösten Sicherheitsfenster der
  Austests aus.

**Ruhewerte**
- Je Tag und Lage der Median der Messungen, ohne Messungen während einer Reaktion (Episode bis zu ihrem Ende, offen
  6 h; Symptom ab Schwere 2 bis zum Ende seiner Dauer, ohne Dauer 1 h; live erfasste Symptom-Tags). Abgeleitet bei
  jedem Lesen, nie gespeichert.
- Trends, Tabelle und Zusammenhänge nutzen die **Hauptlage**: die mit den meisten Messtagen, bei Gleichstand sitzend.

**Auswertung des Stehtests – zwei Befunde, ein Gesamtergebnis**
- Basis: Mittel der letzten zwei Werte im Liegen, Puls und Blutdruck getrennt.
- Puls: Anstieg ≥ 30/min in Stehminute 1–10, in **mindestens zwei Messungen** (CMAJ 2022, statt einer einzelnen
  Spitze). Eine Messung → „nicht eindeutig“. „Nicht erfüllt“ nur für vollständige Tests mit Werten bis mindestens
  Minute 9; abgebrochene oder kürzere Tests sind „unvollständig“.
- Blutdruck: Abfall = systolisch ≥ 20 oder diastolisch ≥ 10 mmHg. Bis Minute 3 orthostatische Hypotonie (ein Abfall
  in Minute 1–2 nur, wenn die nächste Messung ihn bestätigt), danach ≥ 2 Messungen „verzögert“, ein Abfall ohne
  Folgemessung „unklar“, „kein Abfall“ nur mit Messung bis Minute 3 und einer späteren. Minute 0 (die Anfangsreaktion
  direkt nach dem Aufstehen) zählt für keinen Befund.
- „Entspricht dem Puls-Kriterium“ **nur mit gemessenem Blutdruck ohne Abfall**; fehlt er, heißt es „Puls-Anstieg,
  Blutdruck fehlt“. Ein Abfall wird immer gezeigt.
- Wortwahl: „entspricht dem Puls-Kriterium der POTS-Konsensdefinition; ob POTS vorliegt, beurteilt eine Ärztin oder
  ein Arzt (Beschwerden seit mindestens 3 Monaten, andere Ursachen ausgeschlossen)“. „Nicht erfüllt“ steht immer mit
  „schließt POTS nicht aus“. Blutdruckabfall, Abbruch wegen Beschwerden, Brustschmerz oder Atemnot → „mit Ärztin/Arzt
  besprechen“. Nie „positiv“, „negativ“, „normal“ oder „unauffällig“, kein „POTS“-Etikett in Listen.
- Schwellen für Erwachsene; für Jugendliche (12–19 Jahre, ≥ 40/min) nur ein Hinweis.
- Rahmenbedingungen werden aus dem Tagebuch gelesen, nicht gespeichert: Medikamente der 24 h davor, laufende
  Therapiephasen, Mahlzeiten und Trinkmenge der 2 h davor, Reaktion in den 24 h davor oder während des Tests.

**Sicherheit und geführter Test**
- **Bestätigung statt Sperre** (wie [ADR 0012](0012-challenges-therapy-phases.md)), aber nur im Browser: zweite
  Person dabei, Liege daneben, nach früherer Ohnmacht, Herzerkrankung, kürzlicher schwerer Reaktion, akuter
  Erkrankung oder Flüssigkeitsmangel nur nach ärztlicher Rücksprache. Der Server bekommt das fertige Dokument; seine
  Vorabprüfung warnt bei einer Reaktion in den letzten 24 h und einer schweren (Grad ≥ 3 oder Atemwege/Kreislauf) in
  72 h. Abbruch-Zeichen stehen vor dem Start da, „Abbrechen & hinlegen“ ist immer sichtbar, Brustschmerz oder Atemnot
  zeigen einen Hinweis auf den Notfallplan und 112.
- Die Uhr rechnet aus absoluten Zeiten (`Date.now()`), damit gesperrte Bildschirme und gedrosselte Hintergrund-Tabs
  nur die Anzeige verzögern; der Ton entsteht per Oszillator (die CSP sperrt `data:`-Audio), der Audio-Kontext beim
  Klick auf „Start“. Wake Lock nur im sicheren Kontext, sonst ein Hinweis. Der Entwurf liegt mit Schema-Version in
  `localStorage` und wird erst nach erfolgreichem Speichern gelöscht; nach einem Neuladen „Fortsetzen“ oder „als
  nachgetragen speichern“.

**Analyse**
- Vitals gehen in Trends, Tabelle und „Zusammenhänge“ ein (Wahl des Nutzers), **nicht** in Auslöser- und
  Tage-Analyse und nicht in „beobachtete Tage“ – die Null-Kalibrierung bleibt unberührt.
- Ruhepuls ist eine Ergebnis-Reihe der Zusammenhänge (damit „Trinkmenge am Vortag → Ruhepuls“ geprüft wird),
  systolischer Blutdruck eine Merkmals-Reihe. Reihen zählen erst nach dem Trend-Abzug (≥ 20 Werte).
- Zwei Cache-Versionen: Einzelmessungen ändern nur die der Zusammenhänge, Stehtests keine.

## Konsequenzen

- Ein Stehtest ist kein Ersatz für eine Kipptisch-Untersuchung; die App zeigt Zahlen und die Konsens-Regel, nie eine
  Diagnose.
- Wer Einzelmessungen nur während Reaktionen macht, bekommt keine Ruhewerte – das ist gewollt.
- Ruhewerte und Stehtest-Befunde sind abgeleitet: Eine Methodenänderung wirkt rückwirkend auf alle Tests.
- Ohne Wake Lock (HTTP) kann der Bildschirm sperren; die Uhr stimmt danach wieder, nur der Ton kam verspätet.
