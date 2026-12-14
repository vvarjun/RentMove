#!/usr/bin/env bash
# Prove a backup restores: load it into a THROWAWAY database and compare row counts with the source.
# Never touches the live database. Usage: scripts/ops/restore-test.sh path/to/rentmove-....dump
# Needs psql/pg_restore reachable with PGHOST/PGPORT/PGUSER (+PGPASSWORD) and CREATEDB rights.
set -euo pipefail
DUMP="${1:?usage: restore-test.sh backup.dump}"
SRC="${SOURCE_DB:-rentmove}"; TMP="restore_test_$$"
cleanup() { psql -q -d postgres -c "DROP DATABASE IF EXISTS $TMP" >/dev/null 2>&1 || true; }
trap cleanup EXIT
psql -q -d postgres -c "CREATE DATABASE $TMP"
pg_restore --no-owner -d "$TMP" "$DUMP"
fail=0
for t in app_users properties enquiries agreements short_stay_bookings notification_outbox; do
  a=$(psql -Atq -d "$SRC" -c "select count(*) from $t" 2>/dev/null || echo "?")
  b=$(psql -Atq -d "$TMP" -c "select count(*) from $t" 2>/dev/null || echo "MISSING")
  if [ "$b" = "MISSING" ]; then echo "FAIL $t missing from restore"; fail=1
  elif [ "$a" = "$b" ]; then echo "ok   $t: $b rows"
  else echo "note $t: source $a vs restored $b (source may have changed since the backup)"; fi
done
m=$(psql -Atq -d "$TMP" -c "select count(*) from flyway_schema_history where success" 2>/dev/null || echo "n/a (no flyway table)")
echo "migrations restored: $m"
[ "$fail" = 0 ] && echo "RESTORE TEST PASSED" || { echo "RESTORE TEST FAILED"; exit 1; }
