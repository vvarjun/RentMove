#!/usr/bin/env bash
# Puts the public demo back to its seeded state: a fresh database, no uploaded files, then the API re-creates the
# demo accounts and listings on start-up. Run nightly from cron (see docs/DEPLOY.md, "Public demo").
set -euo pipefail
cd "$(dirname "$0")/../.."
dc() { docker compose -f docker-compose.prod.yml -f deploy/demo/docker-compose.demo.yml --env-file "${ENV_FILE:-.env.prod}" "$@"; }

dc stop backend insights notifier
dc exec -T db psql -U rentmove -d postgres -v ON_ERROR_STOP=1 \
  -c 'DROP DATABASE IF EXISTS rentmove WITH (FORCE)' -c 'CREATE DATABASE rentmove'
dc run --rm --no-deps --user root --entrypoint sh backend -c 'rm -rf /data/uploads/* /app/private-agreements/*'
dc up -d backend insights notifier
# nginx looks up the backend's address only when it starts, and the restarted containers may have new ones.
dc restart web
echo "$(date -u +%FT%TZ) demo reset"
