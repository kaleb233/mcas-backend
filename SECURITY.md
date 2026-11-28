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
