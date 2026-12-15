# Deploying RentMove (staging / demo on AWS)

This guide gets a **staging or demo** deployment online: one EC2 host running Docker Compose, with the option
of RDS and S3. It is **not** a production go-live. Real-money payments, legal review of agreements, stamping and
the other gates in [PRODUCTION-GROUNDWORK.md](PRODUCTION-GROUNDWORK.md) still apply. Keep Razorpay on **test** keys
and tell visitors it is a demo.

> The Dockerfiles, `docker-compose.prod.yml` and `frontend/nginx.conf` were written without being built in the
> authoring environment (no Docker there). CI builds all three images on every push; run
> `docker compose -f docker-compose.prod.yml --env-file .env.prod up -d --build` once locally to see them work.

## What runs

| Container | What it is | Published? |
|---|---|---|
| `web` | nginx serving the Angular build; routes `/api` to `backend` and `/insights` to `insights`; rate-limits `/insights/events` | port 80 |
| `backend` | Spring Boot API | no |
| `insights` | FastAPI analytics and draft-agreement service | no |
| `notifier` | worker that emails queued notifications | no |
| `db` | PostgreSQL 16 (PostGIS image, same as local dev) | no |

## Public demo (one small server, demo data, nightly reset)

For a demo that anyone with the link can try, such as for recruiters, run the stack with the overlay in `deploy/demo/`:

- **Demo data.** The API seeds the sample owner, tenant and admin accounts, and the login page offers one-click sign-in as each.
- **HTTPS.** Caddy terminates HTTPS for `DEMO_HOST` and renews the Let's Encrypt certificate itself. Without a domain, the setup script uses `rentmove.<ip-with-dashes>.sslip.io`, which resolves to the server's IP.
- **Visitor addresses.** nginx takes the visitor's address from Caddy, so per-IP rate limits and the audit log see each visitor separately.
- **No real messages.** Emails and texts are only logged, never sent.
- **Memory caps.** Each service has a limit, so the stack fits a 2 GB server (AWS Lightsail $12 plan, Hetzner CX22 and similar).
- **Nightly reset.** `deploy/demo/reset-demo.sh` runs every night at 03:00 India time. It drops the database, deletes uploaded files and restarts the API, which re-seeds a fresh demo.

Setup, on a fresh Ubuntu 24.04 or Amazon Linux 2023 server (2 GB RAM, e.g. EC2 `t3.small`) with ports 22, 80 and 443 open:

```bash
curl -fsSL https://raw.githubusercontent.com/vvarjun/RentMove/main/deploy/demo/setup-server.sh -o setup.sh
less setup.sh    # read it first
bash setup.sh
```

The script:

1. installs Docker from the distribution's packages (on Amazon Linux, the Compose plugin comes from Docker's GitHub release, checksum verified);
2. adds 2 GB of swap for the image builds;
3. clones the repository to `/opt/rentmove` and writes `.env.prod` with fresh secrets;
4. builds and starts everything, and schedules the reset.

Run it again to deploy a newer `main`; it keeps the existing secrets.

The demo uses the default profile, not `prod`: long-term agreements and the sandbox eSign stay enabled so they can be shown. The `prod` profile refuses to start with demo data.

## 1. One host with Docker Compose

1. Launch an EC2 instance (Ubuntu 24.04, 2 vCPU / 2-4 GB RAM is enough for a demo). Attach a security group that allows
   **80/443 from anywhere** and **22 from your IP only**. Never open 5432.
2. Install Docker and the Compose plugin, then clone your repo.
3. `cp .env.prod.example .env.prod` and fill it in. Generate secrets with `openssl rand -base64 48`.
   `JWT_SECRET` is shared by `backend` and `insights`. Keep `.env.prod` out of git (it is in `.gitignore`).
4. `docker compose -f docker-compose.prod.yml --env-file .env.prod up -d --build`
5. Create the first admin (there is no sign-up path for admins): register normally, then
   `docker compose -f docker-compose.prod.yml exec db psql -U rentmove -d rentmove -c "UPDATE app_users SET role='ADMIN' WHERE email='you@example.com'"`
   and log in again. A **Moderation** link appears in the nav.

## 2. HTTPS

Do not serve a login page over plain HTTP. Two simple options:
* **ALB + ACM certificate** in front of the instance (target group = port 80), redirect 80 to 443 on the ALB; or
* **Caddy** on the host, proxying 443 to the `web` container, which obtains certificates automatically.

Set `CORS_ORIGIN` to the final `https://` origin. Razorpay webhooks (if you enable live mode later) need that public HTTPS URL.

## 3. Managed pieces (recommended once the demo works)

* **RDS PostgreSQL 16** instead of the `db` container: put it in private subnets, allow 5432 only from the instance's
  security group, set `DB_URL`/`DATABASE_URL` to the RDS endpoint, and remove the `db` service. The app does not use
  PostGIS. Flyway's V7 migration runs `CREATE EXTENSION btree_gist`, so the migration user must be allowed to (the RDS master user is).
  Turn on automated backups.
* **S3 for executed agreements:** create a private bucket (block all public access, default encryption), set
  `APP_AGREEMENT_BUCKET`/`APP_AGREEMENT_REGION`, and give the instance an **IAM role** with only
  `s3:PutObject` and `s3:GetObject` on that bucket. Do not put access keys in `.env.prod`.
* **S3 for listing photos:** create a second private bucket (block all public access, default encryption), set
  `PHOTOS_BUCKET`/`PHOTOS_REGION`, and add `s3:PutObject` and `s3:GetObject` on `arn:aws:s3:::<bucket>/photos/*` to the
  instance role. The API keeps serving photos at `/api/uploads/files/<name>` (so stored URLs, nginx headers and the
  database do not change) and sends `Cache-Control: public, max-age=31536000, immutable`. Photos not yet in the bucket are
  read from the `uploads` volume, so switch first and then copy the old ones across, live:
  `scripts/ops/migrate-photos-to-s3.sh /var/lib/docker/volumes/<project>_uploads/_data <bucket>` (re-runnable, deletes nothing).
  Keep the volume until the script reports matching counts. Putting CloudFront in front of nginx for `/api/uploads/files/*`
  would take the image traffic off the API; it is not set up here.
* **Email:** set `NOTIFY_MODE=smtp` with Amazon SES SMTP credentials (`SMTP_HOST=email-smtp.<region>.amazonaws.com`, port 587)
  and a verified sender in `MAIL_FROM`. New SES accounts start in a sandbox that only sends to verified addresses.
  With `NOTIFY_MODE=console` messages are written to the notifier's log and nothing is sent.
* **Secrets:** move values from `.env.prod` into SSM Parameter Store or Secrets Manager once more than one person deploys.

## 4. Operating it

* Logs: `docker compose -f docker-compose.prod.yml logs -f backend insights notifier`
* Update: `git pull && docker compose -f docker-compose.prod.yml --env-file .env.prod up -d --build` (Flyway applies new migrations on start).
* Backup and restore test: see section 6 (`scripts/ops/backup-db.sh`, `scripts/ops/restore-test.sh`).
* Notification backlog: `SELECT kind, recipient_email, attempts, last_error FROM notification_outbox WHERE sent_at IS NULL;` (rows stop retrying after 5 attempts).
* Anonymous analytics events are rate-limited by nginx (10 requests/second per IP, burst 20). Change it in `frontend/nginx.conf`.

## 5. Photos and personal documents

* Listing photos are **public by design**. The upload endpoint checks the file's real type (magic bytes) and then fully decodes JPEG, PNG and GIF
  (with a 10,000 px / 40 MP cap), so a renamed HTML or SVG file, a signature followed by junk, or a truncated file is refused.
  WebP is checked structurally (RIFF size and chunk header) because the JDK cannot decode it. nginx serves `/api/uploads/files/` with
  `nosniff`, `Content-Security-Policy: default-src 'none'; sandbox` and a rate limit, so an uploaded file can never run as script.
* The platform stores **no identity documents**. Do not add KYC or ID uploads until a privacy, security and legal review is done
  (India's DPDP Act applies). Executed agreements go to the private S3 bucket or private volume, never to `uploads`.

## 6. Operations

All scripts live in `scripts/ops/`.

| Need | How |
|---|---|
| Backup | `scripts/ops/backup-db.sh ./backups` (keeps 14; `S3_BUCKET=name` also copies to S3). Cron daily: `15 2 * * * cd /opt/rentmove && scripts/ops/backup-db.sh` |
| Restore test | `scripts/ops/restore-test.sh backups/<file>.dump` restores into a throwaway database, compares row counts, then drops it. Run it monthly and after any schema change, and record the date. A backup you have not restored is not yet a backup. |
| Alerting | `scripts/ops/healthcheck.sh` checks the site, API, insights service, disk and stuck notifications. Cron every 5 minutes with `ALERT_WEBHOOK` set to a Slack-style webhook. Add an external uptime monitor too (UptimeRobot, Better Stack or CloudWatch Synthetics) because a dead host cannot alert about itself. |
| Load test | `python3 scripts/ops/loadtest.py https://staging.example.com --users 50 --seconds 60` from another machine. Read-only requests. Fails on over 1% errors or p95 over 1.5 s. Record the result for the instance size you chose. |

**AWS WAF** (if you use an ALB, which section 2 recommends): create a Web ACL, attach it to the ALB, and add the managed rule groups
`AWSManagedRulesCommonRuleSet`, `AWSManagedRulesKnownBadInputsRuleSet` and `AWSManagedRulesSQLiRuleSet`, plus a rate-based rule
(for example 2000 requests per 5 minutes per IP). Start in **Count** mode for a few days, check the sampled requests for false
positives (large photo uploads can trip body-size rules), then switch to Block. nginx rate limits are a second layer, not a WAF.

**CloudWatch alarms** worth creating: ALB `HTTPCode_Target_5XX_Count`, ALB `UnHealthyHostCount`, EC2 `StatusCheckFailed`,
CPU above 80% for 10 minutes, and disk (needs the CloudWatch agent). Send them to an SNS topic that emails you.

## 7. What is still not covered

* None of the above has been run against a real AWS deployment from this repository. The scripts were tested locally
  (backup, restore, load-test logic and the SQL against Postgres); nginx, Docker, WAF rules, alarms and the load result on your
  instance size are for you to run and confirm.
* No autoscaling or multi-host redundancy. No Content-Security-Policy on the app pages (Razorpay Checkout loads third-party script).
* Public demo data and mock payments are visible to anyone with the URL. Do not take real money or collect real personal documents.

## 8. Digio eSign (optional)

See "Live Aadhaar eSign with Digio" in the README. Put `DIGIO_*` values in the server environment (never in git), make `/api/webhooks/digio` reachable over HTTPS from the internet, and keep the 128-bit-plus webhook secret private. Migration V21 adds `agreement_digio_requests` and `digio_webhook_events`.

## 9. SMS and WhatsApp rent reminders (optional)

Off by default. A tenant only gets them after adding an Indian mobile number and ticking SMS and/or WhatsApp under
**Settings** (the consent time is stored). Email reminders continue regardless.

1. **Twilio account.** Set `MESSAGING_MODE=twilio`, `TWILIO_ACCOUNT_SID`, `TWILIO_AUTH_TOKEN` on the notifier. With
   `MESSAGING_MODE=console` phone messages are only written to the notifier's log.
2. **SMS to Indian numbers needs DLT registration** (TRAI): register RentMove as a principal entity, a sender ID
   (header) and one content template per message on a DLT portal, then link them in Twilio (or use a Messaging Service,
   `TWILIO_MESSAGING_SERVICE_SID`). Unregistered SMS to Indian numbers is blocked by the operators. The texts RentMove
   sends are in `RentReminderPlan.shortMessage` / `shortManual`; register them with their variable parts (amount,
   property, dates, days) as template variables. Then set `RENT_REMINDERS_SMS=true` on the backend.
3. **WhatsApp** needs a WhatsApp Business sender approved in Twilio (`TWILIO_WHATSAPP_FROM`) and, because reminders are
   business-initiated, one approved Content template per kind in `TWILIO_WHATSAPP_TEMPLATES` (JSON: kind to `HX...` SID).
   Every message carries the same numbered variables: `{{1}}` tenant's first name, `{{2}}` amount, `{{3}}` property,
   `{{4}}` due date, `{{5}}` days overdue (0 if not overdue). Kinds: `RENT_DUE_SOON`, `RENT_DUE_TODAY`, `RENT_OVERDUE`,
   `RENT_REMINDER_MANUAL`. A kind without a template is sent as plain text, which WhatsApp only delivers inside a
   24-hour customer session. Then set `RENT_REMINDERS_WHATSAPP=true` on the backend.
4. Check delivery: `SELECT channel, recipient_phone, attempts, last_error FROM notification_outbox WHERE channel <> 'EMAIL' ORDER BY id DESC LIMIT 20;`

Only Twilio is built in. Another provider (for example MSG91) is a new class next to `TwilioMessenger` in
`insights/app/notifier.py`. The Twilio calls are covered by tests with a fake HTTP client; they have not been run
against a live Twilio account.

