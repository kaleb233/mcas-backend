---
paths:
  - "server/src/*/kotlin/com/mcas/server/files/**"
  - "server/src/*/kotlin/com/mcas/server/api/{LabService,AttachmentService}.kt"
  - "server/src/*/kotlin/com/mcas/server/analysis/Lab*.kt"
  - "web/src/features/labs/**"
  - "web/src/lib/labs.ts"
---

# Labor und Dateien

- Laborwerte ([ADR 0013](../../docs/adr/0013-labs-files.md)): Wert, Vergleichszeichen, Text, Einheit und Referenz **genau wie
  im Befund**; umgerechnet wird nur in `LabUnits` für Diagramm und Tryptase-Regel (Zehnerpotenzen, nie molar). Ein Befund
  → viele Werte über `lab_results.attachmentId`. Tryptase-Regel: akut ≥ 1,2 × Basis + 2 ng/ml, Basis = nächster
  Basiswert ohne Reaktion in den 24 h davor; Wortwahl „erfüllt das Konsens-Kriterium“, nie Diagnose.
- Dateien: `/data/files/<aa>/<sha256>`, Typ/Größe/Hash immer vom Server (JPEG, PNG, WebP, HEIC/HEIF, PDF – nie SVG,
  HTML, Text). Pfade **nur** über `FileStore` aus geprüften Hashes (Hashes aus der DB sind nicht vertrauenswürdig).
  Upload in einem Schritt; Löschen: Tombstone committen, dann im zweiten `db.write` die Datei entfernen, wenn kein
  lebender Anhang sie noch nutzt. Backups enthalten nur die DB (Entscheidung des Nutzers); „Aufräumen“ nur von Hand
  und nie für Dateien, die ein aufbewahrtes Backup kennt. `/data/cache` (Vorschaubilder) ist abgeleitet.
- Bilder dekodieren nur über `Thumbnails` (Pixelgrenzen, PNG-Chunk-Prüfung, `Semaphore(1)`, „pending“-Marker) –
  `-XX:+ExitOnOutOfMemoryError` beendet sonst bei einem präparierten Bild den Server.
