#!/usr/bin/env bash
# Clear short-stay test bookings and Razorpay test orders for a fresh local demo.
# This does NOT delete users, properties, agreements, invoices or payments.
set -euo pipefail
if [[ "${CONFIRM_RESET:-}" != "yes" ]]; then
  echo "Refusing to delete data without confirmation."
  echo "Run: CONFIRM_RESET=yes $0"
  exit 1
fi
DB_CONTAINER="${DB_CONTAINER:-rentmove-db-1}"
DB_NAME="${DB_NAME:-rentmove}"
DB_USER="${DB_USER:-rentmove}"
docker exec -i "$DB_CONTAINER" psql -v ON_ERROR_STOP=1 -U "$DB_USER" -d "$DB_NAME" <<'SQL'
BEGIN;
DELETE FROM short_stay_test_orders;
DELETE FROM short_stay_bookings;
ALTER SEQUENCE short_stay_bookings_id_seq RESTART WITH 1;
ALTER SEQUENCE short_stay_test_orders_id_seq RESTART WITH 1;
COMMIT;
SQL
echo "Short-stay test bookings and test orders cleared."
