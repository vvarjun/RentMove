#!/usr/bin/env zsh
# Starts a Cloudflare quick tunnel to the RentMove UI and prints its public URL.
#
#   ./scripts/demo-tunnel.sh            # start once (foreground)
#   ./scripts/demo-tunnel.sh --restart  # run forever, restarting the tunnel if it drops
#
# The URL is random and changes every time cloudflared starts, so re-share it after a
# restart. Keep the API (8080) and UI (4200) running first. Start the API with
# DEMO_DATA=true FORWARD_HEADERS_STRATEGY=native so rate limits see each visitor's address. Use test-mode Razorpay only,
# never upload real documents, and stop the tunnel when the demo ends.

set -u

PORT="${PORT:-4200}"
LOG="${TUNNEL_LOG:-/tmp/cloudflared.log}"
URL_FILE="${TUNNEL_URL_FILE:-/tmp/rentmove-tunnel-url.txt}"

if ! command -v cloudflared >/dev/null 2>&1; then
  echo "cloudflared is not installed. Run: brew install cloudflared" >&2
  exit 1
fi

if ! curl -fsS -o /dev/null "http://localhost:${PORT}/"; then
  echo "The UI is not answering on http://localhost:${PORT}. Start it first: cd frontend && npm start" >&2
  exit 1
fi

pkill -f "cloudflared tunnel --url http://localhost:${PORT}" 2>/dev/null
sleep 1

start_once() {
  : > "$LOG"
  cloudflared tunnel --url "http://localhost:${PORT}" >>"$LOG" 2>&1 &
  local pid=$!
  local url=""
  for _ in $(seq 1 30); do
    url=$(grep -o "https://[a-z0-9-]*\.trycloudflare\.com" "$LOG" | head -1)
    [ -n "$url" ] && break
    sleep 1
  done
  if [ -z "$url" ]; then
    echo "Tunnel did not report a URL. Check $LOG" >&2
    kill "$pid" 2>/dev/null
    return 1
  fi
  echo "$url" > "$URL_FILE"
  echo "Public URL: $url"
  echo "Saved to:  $URL_FILE"
  echo "Waiting for the tunnel to stay up. Press Ctrl+C to stop."
  wait "$pid"
}

if [ "${1:-}" = "--restart" ]; then
  while true; do
    start_once || true
    echo "Tunnel stopped; restarting in 5s (the public URL will change)."
    sleep 5
  done
else
  start_once
fi
