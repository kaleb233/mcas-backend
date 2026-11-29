# Sicherheit / Security

## Lücken melden / Reporting a vulnerability

Bitte Sicherheitslücken **nicht** als öffentliches Issue melden. Nutze stattdessen auf GitHub
*Security → Report a vulnerability* (private Meldung an den Maintainer). Eine kurze Beschreibung, betroffene Version
und – wenn möglich – Schritte zum Nachstellen helfen.

Please do **not** open a public issue for security problems. Use *Security → Report a vulnerability* on GitHub to
report privately, with a short description, the affected version and, if possible, steps to reproduce.

## Unterstützte Versionen / Supported versions

Nur die jeweils neueste Version (`ghcr.io/kaleb233/mcas-backend:latest`) bekommt Fehlerbehebungen.
Only the latest release receives fixes.

## Betrieb / Deployment

Der Server ist für eine Person gedacht und sollte nicht ungeschützt im Internet stehen: am besten nur über VPN
(WireGuard/Tailscale) erreichbar oder hinter einem Reverse Proxy mit HTTPS – siehe [docs/deployment.md](docs/deployment.md).
The server is meant for a single person; keep it behind a VPN or an HTTPS reverse proxy.

## Hochgeladene Dateien / Uploaded files

Fotos und Dokumente werden am Inhalt erkannt (JPEG, PNG, WebP, HEIC/HEIF, PDF); SVG, HTML, XML und Text werden
abgelehnt. Ausgeliefert wird mit dem vom Server erkannten Content-Type, `X-Content-Type-Options: nosniff` und einer
strengen Content-Security-Policy (Bilder und Downloads mit `sandbox`). Dateipfade entstehen nur aus geprüften
SHA-256-Hashes. Vorschaubilder werden mit Pixel- und Speichergrenzen erzeugt.

Photos and documents are recognized by their content (JPEG, PNG, WebP, HEIC/HEIF, PDF); SVG, HTML, XML and text are
rejected. Files are served with the server-detected content type, `nosniff` and a strict CSP (images and downloads are
sandboxed). File paths are only built from validated SHA-256 hashes; thumbnails are made with pixel and memory limits.
