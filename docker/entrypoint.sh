#!/bin/sh
# Starts the server as an unprivileged user. PUID/PGID (default 1000) let the data volume
# belong to your own user on the host, like linuxserver.io images.
set -eu

PUID="${PUID:-1000}"
PGID="${PGID:-1000}"
DATA="${MCAS_DATA_DIR:-/data}"

mkdir -p "$DATA"

if [ "$(id -u)" = "0" ]; then
  if [ "$(stat -c %u "$DATA")" != "$PUID" ] || [ "$(stat -c %g "$DATA")" != "$PGID" ]; then
    chown -R "$PUID:$PGID" "$DATA"
  fi
  exec setpriv --reuid="$PUID" --regid="$PGID" --clear-groups /app/bin/mcas-server "$@"
fi

exec /app/bin/mcas-server "$@"
