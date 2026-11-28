# 0011 – Öffentlich unter AGPL-3.0

- **Status:** angenommen
- **Datum:** 28.11.2026

## Kontext

Die Installation sollte ohne `docker login` möglich sein; das Image war bis dahin privat.

## Entscheidung

- Repo und GHCR-Image sind öffentlich, Lizenz AGPL-3.0-only (Wahl des Nutzers; Copyleft auch beim Betrieb als Dienst).
- Vorher geprüft: keine Geheimnisse in der gesamten Historie, Commit-Autoren nur mit noreply-Adressen, Testdaten und
  Screenshots synthetisch, CI fork-sicher (`pull_request`, Standardrechte `contents: read`, Veröffentlichen nur auf `main`).
- Dazu: `LICENSE` (auch im Image unter `/app/LICENSE`), Label `org.opencontainers.image.licenses`, `SECURITY.md` mit
  privater Meldung, Hinweis „kein Medizinprodukt“, `.gitignore` gegen Datenbanken, Backups und Exporte.

## Konsequenzen

- Installation in zwei Schritten; CI-Minuten sind kostenlos.
- Alles im Repo ist öffentlich: nie echte Gesundheitsdaten, Backups, Exporte, Tokens oder Screenshots mit echten Daten
  committen; Feedback mit echten Daten gehört nicht in öffentliche Issues.
- Das App-Repo bleibt privat.
