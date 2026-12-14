#!/usr/bin/env bash
# End-to-end smoke test for the RentMove rental-ops flow.
# Requires: backend running (default http://localhost:8080), curl, jq.
# Usage: BASE=http://localhost:8081 ./scripts/smoke-flow.sh
set -uo pipefail
BASE=${BASE:-http://localhost:8080}
TS=$(date +%s)
OWNER="owner${TS}@test.local"
TENANT="tenant${TS}@test.local"
PASS="password123"
FAIL=0

step(){ echo; echo "=== $* ==="; }
check(){ local name="$1" code="$2" body="$3"; if [[ "$code" =~ ^2 ]]; then echo "OK   $name ($code)"; else echo "FAIL $name ($code)"; echo "$body" | head -c 800; echo; FAIL=1; fi; }
req(){ local method="$1" path="$2" token="$3" data="${4:-}"; local args=(-s -w '\n%{http_code}' -X "$method" "$BASE$path" -H 'Content-Type: application/json'); [[ -n "$token" ]] && args+=(-H "Authorization: Bearer $token"); [[ -n "$data" ]] && args+=(-d "$data"); local out; out=$(curl "${args[@]}"); CODE=$(echo "$out" | tail -n1); BODY=$(echo "$out" | sed '$d'); }

START=$(date -u -v-45d +%Y-%m-%d 2>/dev/null || date -u -d '45 days ago' +%Y-%m-%d)
TODAY=$(date -u +%Y-%m-%d)
DUE=$(date -u -v-1d +%Y-%m-%d 2>/dev/null || date -u -d 'yesterday' +%Y-%m-%d)

step "register owner"
req POST /api/auth/register "" "{\"name\":\"Owner ${TS}\",\"email\":\"$OWNER\",\"password\":\"$PASS\",\"role\":\"OWNER\"}"
check "register owner" "$CODE" "$BODY"; OTOK=$(echo "$BODY" | jq -r .token)

step "register tenant"
req POST /api/auth/register "" "{\"name\":\"Tenant ${TS}\",\"email\":\"$TENANT\",\"password\":\"$PASS\",\"role\":\"USER\"}"
check "register tenant" "$CODE" "$BODY"; TTOK=$(echo "$BODY" | jq -r .token)

step "create rent property"
req POST /api/properties "$OTOK" '{"title":"E2E Riverside Flat","description":"Two bedroom flat near backwaters","city":"Kochi","locality":"Marine Drive","state":"Kerala","category":"RENT","propertyType":"APARTMENT","price":18000,"areaSqft":1100,"imageUrl":"https://example.com/flat.jpg"}'
check "create property" "$CODE" "$BODY"; PROP=$(echo "$BODY" | jq -r .id)

step "public search"
req GET "/api/properties?city=Kochi&category=RENT" ""
check "public search" "$CODE" "$BODY"

step "create agreement"
req POST /api/agreements "$OTOK" "{\"propertyId\":$PROP,\"tenantEmail\":\"$TENANT\",\"rentAmount\":18000,\"depositAmount\":36000,\"billingDay\":5,\"startDate\":\"$START\",\"termType\":\"LONG_TERM\",\"notes\":\"Smoke test agreement\"}"
check "create agreement" "$CODE" "$BODY"; AGR=$(echo "$BODY" | jq -r .id)

step "send agreement"
req POST "/api/agreements/$AGR/send" "$OTOK"
check "send agreement" "$CODE" "$BODY"

step "tenant accepts agreement"
req POST "/api/agreements/$AGR/accept" "$TTOK"
check "accept agreement" "$CODE" "$BODY"
echo "$BODY" | jq '{id,status,commissionPercent,commissionAmount,commissionStatus}'

step "tenant invoice list"
req GET /api/invoices "$TTOK"
check "tenant invoices" "$CODE" "$BODY"
echo "$BODY" | jq '[.[]|{id,invoiceNumber,dueDate,amount,amountPaid,status,overdue}]'
INV=$(echo "$BODY" | jq -r '[.[]|select(.status!="PAID")][0].id')

step "owner invoice list"
req GET /api/invoices "$OTOK"
check "owner invoices" "$CODE" "$BODY"

step "tenant pays first invoice partially then fully"
req POST "/api/invoices/$INV/pay" "$TTOK" '{"amount":5000,"method":"UPI","reference":"UPI-E2E-1","note":"part payment"}'
check "partial pay" "$CODE" "$BODY"
req POST "/api/invoices/$INV/pay" "$TTOK" '{"method":"CARD","reference":"CARD-E2E-1","note":"balance"}'
check "full pay" "$CODE" "$BODY"
echo "$BODY" | jq '{id,amount,amountPaid,balance,status}'

step "owner creates utility bill"
req POST /api/bills "$OTOK" "{\"agreementId\":$AGR,\"billType\":\"ELECTRICITY\",\"provider\":\"KSEB\",\"billNumber\":\"KSEB-${TS}\",\"periodStart\":\"$START\",\"periodEnd\":\"$TODAY\",\"dueDate\":\"$DUE\",\"amount\":1450,\"note\":\"Smoke electricity\"}"
check "create bill" "$CODE" "$BODY"; BILL=$(echo "$BODY" | jq -r .id)

step "tenant pays bill"
req POST "/api/bills/$BILL/pay" "$TTOK" '{"method":"UPI","reference":"UPI-BILL-E2E"}'
check "pay bill" "$CODE" "$BODY"
echo "$BODY" | jq '{id,billType,amount,status}'

step "tenant enables auto-debit mandate"
req POST "/api/agreements/$AGR/mandate" "$TTOK" '{"method":"UPI_AUTOPAY","maxAmount":25000}'
check "enable mandate" "$CODE" "$BODY"
echo "$BODY" | jq '{id,autoDebitEnabled,mandateMethod,mandateReference}'

step "run auto-debit"
req POST /api/payments/auto-debit/run "$TTOK"
check "auto debit" "$CODE" "$BODY"
echo "$BODY" | jq '{paid,total,attempts}'

step "owner settles commission"
req POST "/api/agreements/$AGR/commission/settle" "$OTOK"
check "settle commission" "$CODE" "$BODY"
echo "$BODY" | jq '{commissionPercent,commissionAmount,commissionStatus}'

step "subscription before premium"
req GET /api/subscription "$OTOK"
check "subscription view" "$CODE" "$BODY"
echo "$BODY" | jq '{plan,premium,price,expiresAt}'

step "subscribe premium"
req POST /api/subscription/subscribe "$OTOK" '{"plan":"PREMIUM"}'
check "subscribe premium" "$CODE" "$BODY"
echo "$BODY" | jq '{plan,premium,price,startedAt,expiresAt}'

step "owner dashboard (premium)"
req GET /api/dashboard/owner "$OTOK"
check "owner dashboard" "$CODE" "$BODY"
echo "$BODY" | jq '{premium,totals,outlook}'

step "tenant dashboard"
req GET /api/dashboard/tenant "$TTOK"
check "tenant dashboard" "$CODE" "$BODY"
echo "$BODY" | jq '{totals}'

step "payments ledger (owner)"
req GET /api/payments "$OTOK"
check "owner payments" "$CODE" "$BODY"
echo "$BODY" | jq '[.[]|{type,amount,method,status,direction,propertyTitle}]'

echo; if [[ $FAIL -eq 0 ]]; then echo "ALL CHECKS PASSED"; else echo "SOME CHECKS FAILED"; exit 1; fi
