"""Email notifier worker: delivers rows from `notification_outbox`.

Database triggers (Flyway V19) queue a row when an enquiry arrives, a booking is confirmed or
cancelled, or a listing is flagged/restored. This worker sends them. It is deliberately separate
from the API process so a mail outage never slows a request.

    python -m app.notifier            # runs until stopped

Rows have a channel: EMAIL goes to the mailer; SMS and WHATSAPP (rent reminders for tenants who
opted in, Flyway V23) go to the messenger.

Environment:
    DATABASE_URL     as for the API
    NOTIFY_MODE      console (default; logs the message, sends nothing) | smtp
    SMTP_HOST, SMTP_PORT (587), SMTP_USER, SMTP_PASSWORD, SMTP_STARTTLS (true), MAIL_FROM
    MESSAGING_MODE   console (default; logs SMS/WhatsApp, sends nothing) | twilio
    TWILIO_ACCOUNT_SID, TWILIO_AUTH_TOKEN
    TWILIO_SMS_FROM or TWILIO_MESSAGING_SERVICE_SID   sender for SMS
    TWILIO_WHATSAPP_FROM        WhatsApp sender, e.g. +14155238886 (no "whatsapp:" prefix needed)
    TWILIO_WHATSAPP_TEMPLATES   JSON {"RENT_DUE_SOON": "HX...", ...}: approved Content template per kind.
                                Business-initiated WhatsApp messages need one; without it the plain
                                text is sent, which WhatsApp delivers only inside a 24-hour session.
    NOTIFY_INTERVAL  seconds between polls (default 15)

Delivery is at-least-once: a crash between sending and marking a row sent re-sends that one
email. Rows are claimed with FOR UPDATE SKIP LOCKED, so several workers will not double-send.
"""
from __future__ import annotations

import logging
import os
import smtplib
import ssl
import time
import base64
import json
import urllib.error
import urllib.parse
import urllib.request
from dataclasses import dataclass, field
from email.message import EmailMessage
from typing import Protocol

log = logging.getLogger("notifier")
MAX_ATTEMPTS = 5
BATCH = 20


@dataclass(frozen=True)
class Outgoing:
    id: int
    kind: str
    to: str
    subject: str
    body: str
    attempts: int
    channel: str = "EMAIL"
    phone: str | None = None
    params: dict = field(default_factory=dict)


class Mailer(Protocol):
    def send(self, to: str, subject: str, body: str) -> None: ...


class ConsoleMailer:
    """Development mailer: writes the message to the log and sends nothing."""

    def send(self, to: str, subject: str, body: str) -> None:
        log.info("[console mail] to=%s subject=%s\n%s", to, subject, body)


class SmtpMailer:
    def __init__(self, host: str, port: int = 587, user: str | None = None, password: str | None = None,
                 starttls: bool = True, sender: str = "RentMove <no-reply@rentmove.local>", timeout: float = 15.0):
        self.host, self.port, self.user, self.password = host, port, user, password
        self.starttls, self.sender, self.timeout = starttls, sender, timeout

    def send(self, to: str, subject: str, body: str) -> None:
        msg = EmailMessage()  # raises ValueError on CR/LF in headers, so header injection fails closed
        msg["From"], msg["To"], msg["Subject"] = self.sender, to, subject
        msg.set_content(body)
        with smtplib.SMTP(self.host, self.port, timeout=self.timeout) as s:
            s.ehlo()
            if self.starttls:
                s.starttls(context=ssl.create_default_context())
                s.ehlo()
            if self.user:
                s.login(self.user, self.password or "")
            s.send_message(msg)


class Messenger(Protocol):
    def send(self, channel: str, to: str, body: str, kind: str, params: dict) -> None: ...


class ConsoleMessenger:
    """Development messenger: logs SMS/WhatsApp messages and sends nothing."""

    def send(self, channel: str, to: str, body: str, kind: str, params: dict) -> None:
        log.info("[console %s] to=%s kind=%s\n%s", channel.lower(), to, kind, body)


def _http_post(url: str, form: dict, auth: tuple[str, str], timeout: float = 15.0) -> tuple[int, str]:
    data = urllib.parse.urlencode(form).encode()
    req = urllib.request.Request(url, data=data, method="POST")
    token = base64.b64encode(f"{auth[0]}:{auth[1]}".encode()).decode()
    req.add_header("Authorization", f"Basic {token}")
    req.add_header("Content-Type", "application/x-www-form-urlencoded")
    try:
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return r.status, r.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as e:
        return e.code, e.read().decode("utf-8", "replace")


class TwilioMessenger:
    """Twilio Programmable Messaging (SMS) and WhatsApp. Raises on any non-2xx answer so the row is retried."""

    API = "https://api.twilio.com/2010-04-01/Accounts/{sid}/Messages.json"

    def __init__(self, account_sid: str, auth_token: str, sms_from: str | None = None,
                 messaging_service_sid: str | None = None, whatsapp_from: str | None = None,
                 whatsapp_templates: dict[str, str] | None = None, http=_http_post):
        self.sid, self.token = account_sid, auth_token
        self.sms_from, self.service = sms_from, messaging_service_sid
        self.whatsapp_from = whatsapp_from
        self.templates = whatsapp_templates or {}
        self.http = http

    def send(self, channel: str, to: str, body: str, kind: str, params: dict) -> None:
        if channel == "SMS":
            if not (self.sms_from or self.service):
                raise RuntimeError("SMS needs TWILIO_SMS_FROM or TWILIO_MESSAGING_SERVICE_SID")
            form = {"To": to, "Body": body}
            form.update({"MessagingServiceSid": self.service} if self.service else {"From": self.sms_from})
        elif channel == "WHATSAPP":
            if not self.whatsapp_from:
                raise RuntimeError("WhatsApp needs TWILIO_WHATSAPP_FROM")
            sender = self.whatsapp_from if self.whatsapp_from.startswith("whatsapp:") else "whatsapp:" + self.whatsapp_from
            form = {"To": "whatsapp:" + to, "From": sender}
            template = self.templates.get(kind)
            if template:
                form.update({"ContentSid": template, "ContentVariables": json.dumps(params or {})})
            else:
                form["Body"] = body
        else:
            raise ValueError(f"unsupported channel {channel!r}")
        status, text = self.http(self.API.format(sid=self.sid), form, (self.sid, self.token))
        if not 200 <= status < 300:
            try:
                detail = json.loads(text).get("message", text)
            except ValueError:
                detail = text
            raise RuntimeError(f"Twilio {status}: {str(detail)[:300]}")


class OutboxStore(Protocol):
    def claim(self, limit: int, max_attempts: int) -> list[Outgoing]: ...
    def mark_sent(self, row_id: int) -> None: ...
    def mark_failed(self, row_id: int, error: str) -> None: ...


class PostgresOutbox:
    """Holds one transaction open per batch so the SKIP LOCKED claim lasts until results are written."""

    def __init__(self, url: str):
        self._url = url
        self._conn = None

    def _connect(self):
        import psycopg
        from psycopg.rows import dict_row
        return psycopg.connect(self._url, row_factory=dict_row, connect_timeout=5)

    def claim(self, limit: int, max_attempts: int) -> list[Outgoing]:
        self.close()
        self._conn = self._connect()
        rows = self._conn.execute(
            """SELECT id, kind, recipient_email, subject, body, attempts, channel, recipient_phone, params
               FROM notification_outbox
               WHERE sent_at IS NULL AND attempts < %s ORDER BY id LIMIT %s FOR UPDATE SKIP LOCKED""",
            (max_attempts, limit)).fetchall()
        return [Outgoing(r["id"], r["kind"], r["recipient_email"], r["subject"], r["body"], r["attempts"],
                         r["channel"], r["recipient_phone"], r["params"] or {}) for r in rows]

    def mark_sent(self, row_id: int) -> None:
        self._conn.execute("UPDATE notification_outbox SET sent_at = now(), last_error = NULL, attempts = attempts + 1 "
                           "WHERE id = %s", (row_id,))

    def mark_failed(self, row_id: int, error: str) -> None:
        self._conn.execute("UPDATE notification_outbox SET attempts = attempts + 1, last_error = %s WHERE id = %s",
                           (error[:500], row_id))

    def close(self) -> None:
        if self._conn is not None:
            try:
                self._conn.commit()
            finally:
                self._conn.close()
                self._conn = None


def dispatch_once(store: OutboxStore, mailer: Mailer, batch: int = BATCH, max_attempts: int = MAX_ATTEMPTS,
                  messenger: Messenger | None = None) -> tuple[int, int]:
    """Send one batch. Returns (sent, failed). A failure on one row never stops the others."""
    sent = failed = 0
    messenger = messenger or ConsoleMessenger()
    try:
        for item in store.claim(batch, max_attempts):
            try:
                if item.channel == "EMAIL":
                    mailer.send(item.to, item.subject, item.body)
                else:
                    messenger.send(item.channel, item.phone, item.body, item.kind, item.params)
            except Exception as e:  # noqa: BLE001 - any send problem is recorded and retried later
                failed += 1
                store.mark_failed(item.id, f"{type(e).__name__}: {e}")
                log.warning("notification %s (%s) failed: %s", item.id, item.kind, e)
            else:
                sent += 1
                store.mark_sent(item.id)
    finally:
        close = getattr(store, "close", None)
        if close:
            close()
    return sent, failed


def mailer_from_env() -> Mailer:
    mode = os.environ.get("NOTIFY_MODE", "console").lower()
    if mode == "console":
        return ConsoleMailer()
    if mode == "smtp":
        host = os.environ.get("SMTP_HOST")
        if not host:
            raise RuntimeError("NOTIFY_MODE=smtp needs SMTP_HOST")
        return SmtpMailer(host=host, port=int(os.environ.get("SMTP_PORT", "587")), user=os.environ.get("SMTP_USER"),
                          password=os.environ.get("SMTP_PASSWORD"),
                          starttls=os.environ.get("SMTP_STARTTLS", "true").lower() == "true",
                          sender=os.environ.get("MAIL_FROM", "RentMove <no-reply@rentmove.local>"))
    raise RuntimeError(f"unknown NOTIFY_MODE {mode!r} (use console or smtp)")


def messenger_from_env() -> Messenger:
    mode = os.environ.get("MESSAGING_MODE", "console").lower()
    if mode == "console":
        return ConsoleMessenger()
    if mode == "twilio":
        sid, token = os.environ.get("TWILIO_ACCOUNT_SID"), os.environ.get("TWILIO_AUTH_TOKEN")
        if not sid or not token:
            raise RuntimeError("MESSAGING_MODE=twilio needs TWILIO_ACCOUNT_SID and TWILIO_AUTH_TOKEN")
        raw = os.environ.get("TWILIO_WHATSAPP_TEMPLATES") or "{}"
        try:
            templates = json.loads(raw)
        except ValueError as e:
            raise RuntimeError("TWILIO_WHATSAPP_TEMPLATES must be a JSON object") from e
        if not isinstance(templates, dict):
            raise RuntimeError("TWILIO_WHATSAPP_TEMPLATES must be a JSON object")
        return TwilioMessenger(sid, token, sms_from=os.environ.get("TWILIO_SMS_FROM") or None,
                               messaging_service_sid=os.environ.get("TWILIO_MESSAGING_SERVICE_SID") or None,
                               whatsapp_from=os.environ.get("TWILIO_WHATSAPP_FROM") or None,
                               whatsapp_templates=templates)
    raise RuntimeError(f"unknown MESSAGING_MODE {mode!r} (use console or twilio)")


def run_forever() -> None:
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s %(message)s")
    url = os.environ.get("DATABASE_URL", "postgresql://rentmove:rentmove_dev@localhost:5432/rentmove")
    interval = float(os.environ.get("NOTIFY_INTERVAL", "15"))
    mailer, messenger, store = mailer_from_env(), messenger_from_env(), PostgresOutbox(url)
    log.info("notifier started (mail=%s, messaging=%s, interval=%ss)", os.environ.get("NOTIFY_MODE", "console"),
             os.environ.get("MESSAGING_MODE", "console"), interval)
    while True:
        try:
            sent, failed = dispatch_once(store, mailer, messenger=messenger)
            if sent or failed:
                log.info("batch done: sent=%d failed=%d", sent, failed)
        except Exception:  # noqa: BLE001 - e.g. database restarting; try again next tick
            log.exception("dispatch cycle failed")
        time.sleep(interval)


if __name__ == "__main__":
    run_forever()
