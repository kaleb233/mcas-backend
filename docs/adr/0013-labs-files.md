# 0013 – Labor und Dateien: Werte wie im Befund, Dateien content-adressiert

- **Status:** angenommen
- **Datum:** 29.11.2026

## Kontext

Phase 4b bringt Laborwerte mit der Tryptase-Regel, Arztbriefe und Fotos. Drei Grundsatzfragen: Wie werden Einheiten
gespeichert, die von Labor zu Labor anders geschrieben werden? Wie liegen Dateien neben der SQLite-Datenbank
(Backups, Löschen, sicheres Ausliefern)? Wie rechnet die Tryptase-Regel, ohne zu diagnostizieren
([ADR 0008](0008-safety-rules.md))? Ein unabhängiges Review (Ktor- und JDK-Quellen, Browser-Verhalten, Literatur zur
Tryptase-Regel) hat den Entwurf vor der Umsetzung geprüft.

## Entscheidung

**Laborwerte**
- Wert, Vergleichszeichen („< 1,0“), Text-Ergebnis („negativ“), Einheit und Referenz werden **genau wie im Befund**
  gespeichert (Wahl des Nutzers). Gleichbedeutende Schreibweisen und reine Vorsätze (µg/l = ng/ml, G/l = /nl,
  kU/l = U/ml, mg/dl → mg/l) werden nur für Diagramm und Tryptase-Regel umgerechnet – exakt, weil jeder Faktor eine
  Zehnerpotenz ist. Molare Umrechnungen (nmol/l ↔ ng/ml) brauchen Molmassen und werden nie gemacht; solche Werte
  bilden eine eigene Reihe, ebenso jede unbekannte Einheit.
- Katalog mit Seeds wie die Symptome (UUIDv5, `seedKey`, lokalisierter Name). Die Seeds tragen keine
  Referenzbereiche, weil sie laborabhängig sind; die Referenz steht je Wert und wird aus dem letzten Wert vorbelegt.
- Ein Befund gehört zu vielen Werten: `lab_results.attachmentId` statt `attachments.labResultId` aus der Skizze.

**Tryptase-Regel**
- Konsens-Kriterium (Valent et al. 2012, Algorithmus 2019): akuter Wert **≥** 1,2 × Basis + 2 ng/ml – „um mindestens
  20 % + 2 ng/ml“; die Skizze hatte „>“.
- Basis ist der zeitlich nächste Wert mit Kontext „Basis“, der nicht während oder weniger als 24 h nach einer
  Reaktion abgenommen wurde; gibt es nur solche, der nächste mit Hinweis. Würde ein anderer Basiswert das Ergebnis
  ändern, steht „abhängig vom Basiswert“ dabei. Werte an einer Bestimmungsgrenze sind Intervalle: Was sich nicht
  entscheiden lässt, heißt „nicht eindeutig“.
- Zeitpunkt zum Beginn der verknüpften Reaktion: 0,5–2 h optimal, bis 4 h im Fenster, sonst ein Hinweis
  („außerhalb des Konsens-Zeitfensters“, „wenig aussagekräftig“).
- Wortwahl: „erfüllt das Konsens-Kriterium für eine Mastzellaktivierung – Bewertung mit Ärztin/Arzt“; unter der
  Schwelle „schließt eine Mastzellaktivierung nicht aus“. Nie „positiv“, „negativ“ oder „bestätigt“. Kontext und
  Verknüpfung mit einer Reaktion setzt nie das System, es schlägt sie nur vor.

**Dateien**
- Content-adressiert unter `/data/files/<aa>/<sha256>`, gleiche Inhalte teilen eine Datei. Typ, Größe und Hash
  bestimmt der Server aus dem Inhalt (JPEG, PNG, WebP, HEIC/HEIF, PDF); alles, was ein Browser als Seite ausführen
  könnte (SVG, HTML, XML, Text), wird abgelehnt. 25 MB je Datei (Wahl des Nutzers, `MCAS_MAX_FILE_MB`).
- Upload in **einem** Schritt (Datei mit Kontext, Metadaten danach per PUT) – bei zwei Schritten blieben nach
  abgebrochenen Dialogen Dateien ohne Eintrag liegen.
- **Backups bleiben Datenbank-Kopien, Dateien sind nicht geschützt** (Wahl des Nutzers): Löschen entfernt die Datei
  sofort, außer ein anderer lebender Anhang hat denselben Inhalt. Die Zeile bleibt als Tombstone
  ([ADR 0004](0004-tombstones-changelog-baserev.md) gilt für Zeilen, nicht für Datei-Inhalte). Die Datei wird erst
  nach dem Commit des Tombstones und erneut geprüft unter der Schreibsperre entfernt – ein Absturz dazwischen
  hinterlässt höchstens eine Datei ohne Eintrag, nie einen Eintrag ohne Datei.
- „Aufräumen“ läuft nur von Hand und entfernt Dateien, die weder ein lebender Anhang noch ein aufbewahrtes Backup
  kennt. So bleibt das automatische Sicherheits-Backup vor einem Wiederherstellen vollständig.
- Hashes aus der Datenbank gelten als nicht vertrauenswürdig (ein wiederhergestelltes Backup kann alles enthalten):
  Pfade entstehen nur aus geprüften 64-stelligen Hashes und bleiben immer innerhalb der Ablage.
- Ausliefern mit dem vom Server erkannten Content-Type, `nosniff`, `Content-Disposition`, ETag und privatem Cache.
  Die CSP wird je Antwort gesetzt: PDFs ohne CSP (mit `sandbox` bleibt der PDF-Betrachter von Chrome leer,
  `object-src`/`default-src` schützen dort nichts), Bilder und Downloads mit `default-src 'none'; …; sandbox`.
- **Vorschaubilder serverseitig** (Wahl des Nutzers) mit ImageIO, als abgeleitete Daten in `/data/cache`. Das
  Dekodieren fremder Bilder ist abgesichert: Pixelgrenzen aus dem Dateikopf (progressive JPEGs strenger, weil libjpeg
  dort das ganze Bild im nativen Speicher hält), Prüfung der PNG-Chunk-Längen, ein Dekodiervorgang gleichzeitig und
  eine „in Arbeit“-Markierung, damit ein Bild, das den Server zum Absturz brachte, nie wieder versucht wird.
- Fotos werden nie ausgewertet. Originale bleiben unverändert, auch ihre Metadaten (z. B. Aufnahmeort).

## Konsequenzen

- Ein älteres Backup kann Anhänge ohne Datei zeigen („Datei nicht mehr vorhanden“). Gegen Plattenausfall muss
  `/data` als Ganzes gesichert werden; der Gesamtexport enthält die Dateien in derselben Struktur wie `/data/files`.
- Die Tryptase-Regel rechnet nur mit dem mitgelieferten Test „Tryptase“ und mit Einheiten der Art Masse/Volumen.
- HEIC lässt sich speichern, aber im Browser nicht ansehen; WebP bekommt keine Server-Vorschau.
- Ob ein PDF im Browser-Betrachter öffnet, lässt sich in der headless CI nicht prüfen; der CI-Smoke-Test prüft dafür
  die Vorschaubilder im echten Image.
