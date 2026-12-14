#!/usr/bin/env bash
# Dump the RentMove database to a compressed custom-format file and keep the newest N.
# Usage: scripts/ops/backup-db.sh [backup_dir]    (run on the Docker host, from the repo root)
# With compose: set COMPOSE="docker compose -f docker-compose.prod.yml --env-file .env.prod"
# Direct mode (no Docker): set PGHOST/PGPORT/PGUSER/PGDATABASE (and PGPASSWORD) and DIRECT=1.
set -euo pipefail
DIR="${1:-./backups}"; KEEP="${KEEP:-14}"; mkdir -p "$DIR"
OUT="$DIR/rentmove-$(date -u +%Y%m%dT%H%M%SZ).dump"
if [ "${DIRECT:-0}" = "1" ]; then
  pg_dump --format=custom --no-owner -d "${PGDATABASE:-rentmove}" -f "$OUT"
else
  ${COMPOSE:-docker compose -f docker-compose.prod.yml --env-file .env.prod} exec -T db \
    pg_dump -U rentmove --format=custom --no-owner rentmove > "$OUT"
fi
[ -s "$OUT" ] || { echo "backup is empty, failing" >&2; rm -f "$OUT"; exit 1; }
if command -v pg_restore >/dev/null; then pg_restore --list "$OUT" >/dev/null || { echo "backup is not a readable dump" >&2; exit 1; }; fi
ls -1t "$DIR"/rentmove-*.dump | tail -n +"$((KEEP+1))" | xargs -r rm --
echo "backup written: $OUT ($(du -h "$OUT" | cut -f1))"
[ -n "${S3_BUCKET:-}" ] && aws s3 cp "$OUT" "s3://$S3_BUCKET/db-backups/" && echo "copied to s3://$S3_BUCKET/db-backups/"
exit 0
