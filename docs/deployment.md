# Deployment

## Minimal (LAN / VPN)

```yaml
services:
  mcas:
    image: ghcr.io/kaleb233/mcas-backend:latest
    container_name: mcas-tracker
    restart: unless-stopped
    ports:
      - "8420:8420"
    volumes:
      - ./data:/data
    environment:
      TZ: Europe/Berlin
```

The image is private (private repository). Log in once with a GitHub personal access token that has
`read:packages`:

```bash
docker login ghcr.io -u kaleb233
```

Images are published for `linux/amd64` and `linux/arm64`.

## Access from outside

The server speaks plain HTTP on one port. Two good options:

1. **WireGuard / Tailscale (recommended):** keep the port closed to the internet and connect through the VPN.
   HTTP inside the tunnel is fine because the tunnel is encrypted.
2. **Reverse proxy with HTTPS**, for example Caddy:

   ```caddyfile
   mcas.example.org {
       reverse_proxy mcas-tracker:8420
   }
   ```

   Then set in the compose file:

   ```yaml
   environment:
     MCAS_TRUST_PROXY: "true"
     MCAS_SECURE_COOKIES: "true"
   ```

Health data is sensitive: do not expose the port directly without TLS.

## Permissions

The container starts as root only to fix the owner of `/data`, then runs the server as `PUID:PGID`
(default `1000:1000`). Set both to your own user's ids if `./data` should belong to someone else.
Running with `user: "1000:1000"` in the compose file also works; then `./data` must already be writable.

## Data, backups, restore

- `data/mcas.db` – SQLite database (WAL mode; `-wal`/`-shm` files next to it are normal)
- `data/backups/` – `mcas-YYYYMMDD-HHMMSS-<kind>.db`, kinds: `auto` (nightly), `manual`, `pre-import`, `pre-restore`
- Retention for `auto`: 14 daily, 8 weekly, 12 monthly; the newest 20 other backups are kept.

Each backup file is a complete, consistent SQLite database. To restore, use *Settings → Backups* in the web
app (a safety backup is made first), or stop the container and copy a backup over `data/mcas.db`
(delete `mcas.db-wal` and `mcas.db-shm` as well).

Keep `./data` on a local disk, not on an NFS/SMB share (SQLite locking).

## Updates

```bash
docker compose pull && docker compose up -d
```

Schema migrations run automatically on start. Stop the old container before starting a new one – two
servers must never use the same data directory at the same time.

## Environment variables

| Variable | Default | Meaning |
|---|---|---|
| `TZ` / `MCAS_TZ` | `UTC` | time zone for day boundaries and the backup schedule |
| `PUID` / `PGID` | `1000` | owner of the data directory |
| `MCAS_PORT` | `8420` | HTTP port |
| `MCAS_HOST` | `0.0.0.0` | bind address |
| `MCAS_DATA_DIR` | `/data` | data directory |
| `MCAS_BACKUP_TIME` | `03:30` | nightly backup time (local) |
| `MCAS_AUTO_BACKUPS` | `true` | enable nightly backups |
| `MCAS_TRUST_PROXY` | `false` | honour `X-Forwarded-For/Proto/Host` |
| `MCAS_SECURE_COOKIES` | auto | `true` = cookie only over HTTPS |
| `MCAS_MAX_UPLOAD_MB` | `512` | max upload size (import, backup restore) |
| `MCAS_BASE_URL` | – | public URL (used for device pairing QR codes in a later phase) |
| `JAVA_OPTS` | `-XX:MaxRAMPercentage=50 …` | JVM options |
