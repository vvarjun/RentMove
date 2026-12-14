"""Email notifier worker: delivers rows from `notification_outbox`.

Database triggers (Flyway V19) queue a row when an enquiry arrives, a booking is confirmed or
cancelled, or a listing is flagged/restored. This worker sends them. It is deliberately separate
from the API process so a mail outage never slows a request.

    python -m app.notifier            # runs until stopped

Environment:
    DATABASE_URL     as for the API
    NOTIFY_MODE      console (default; logs the message, sends nothing) | smtp
    SMTP_HOST, SMTP_PORT (587), SMTP_USER, SMTP_PASSWORD, SMTP_STARTTLS (true), MAIL_FROM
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
from dataclasses import dataclass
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
            """SELECT id, kind, recipient_email, subject, body, attempts FROM notification_outbox
               WHERE sent_at IS NULL AND attempts < %s ORDER BY id LIMIT %s FOR UPDATE SKIP LOCKED""",
            (max_attempts, limit)).fetchall()
        return [Outgoing(r["id"], r["kind"], r["recipient_email"], r["subject"], r["body"], r["attempts"]) for r in rows]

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


def dispatch_once(store: OutboxStore, mailer: Mailer, batch: int = BATCH, max_attempts: int = MAX_ATTEMPTS) -> tuple[int, int]:
    """Send one batch. Returns (sent, failed). A failure on one row never stops the others."""
    sent = failed = 0
    try:
        for item in store.claim(batch, max_attempts):
            try:
                mailer.send(item.to, item.subject, item.body)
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


def run_forever() -> None:
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(name)s %(message)s")
    url = os.environ.get("DATABASE_URL", "postgresql://rentmove:rentmove_dev@localhost:5432/rentmove")
    interval = float(os.environ.get("NOTIFY_INTERVAL", "15"))
    mailer, store = mailer_from_env(), PostgresOutbox(url)
    log.info("notifier started (mode=%s, interval=%ss)", os.environ.get("NOTIFY_MODE", "console"), interval)
    while True:
        try:
            sent, failed = dispatch_once(store, mailer)
            if sent or failed:
                log.info("batch done: sent=%d failed=%d", sent, failed)
        except Exception:  # noqa: BLE001 - e.g. database restarting; try again next tick
            log.exception("dispatch cycle failed")
        time.sleep(interval)


if __name__ == "__main__":
    run_forever()
