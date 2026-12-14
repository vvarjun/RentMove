#!/usr/bin/env bash
# Poll the deployment and alert if anything is wrong. Run from cron every 5 minutes:
#   */5 * * * * BASE_URL=https://yourdomain ALERT_WEBHOOK=https://hooks.slack.com/... /opt/rentmove/scripts/ops/healthcheck.sh
# ALERT_WEBHOOK takes any Slack-compatible incoming webhook. Without it, problems are printed and the exit code is 1.
set -uo pipefail
BASE="${BASE_URL:-http://localhost}"; problems=()
code() { curl -s -o /dev/null -m 10 -w '%{http_code}' "$1" || echo 000; }
[ "$(code "$BASE/api/properties?size=1")" = "200" ] || problems+=("backend /api/properties not 200")
[ "$(code "$BASE/insights/health")" = "200" ]       || problems+=("insights /health not 200")
[ "$(code "$BASE/")" = "200" ]                       || problems+=("web front page not 200")
used=$(df --output=pcent / | tail -1 | tr -dc 0-9)
[ "${used:-0}" -lt "${DISK_LIMIT:-85}" ] || problems+=("disk ${used}% full")
if [ -n "${DATABASE_URL:-}" ] || [ -n "${PGDATABASE:-}" ]; then
  stuck=$(psql ${DATABASE_URL:+"$DATABASE_URL"} -Atq -c "select count(*) from notification_outbox where sent_at is null and created_at < now() - interval '15 minutes'" 2>/dev/null || echo "?")
  [ "$stuck" = "0" ] || problems+=("$stuck notifications unsent for 15+ minutes (is the notifier running?)")
fi
if [ ${#problems[@]} -gt 0 ]; then
  msg="RentMove ALERT on $(hostname): $(IFS=';'; echo "${problems[*]}")"
  echo "$msg" >&2
  [ -n "${ALERT_WEBHOOK:-}" ] && curl -s -m 10 -X POST -H 'Content-Type: application/json' --data "$(python3 -c 'import json,sys;print(json.dumps({"text":sys.argv[1]}))' "$msg")" "$ALERT_WEBHOOK" >/dev/null
  exit 1
fi
echo "healthy"
