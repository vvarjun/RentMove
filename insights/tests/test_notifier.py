import email
import socketserver
import threading

import pytest

from app.notifier import (ConsoleMailer, Outgoing, SmtpMailer, dispatch_once, mailer_from_env)


class FakeStore:
    def __init__(self, rows):
        self.rows, self.sent, self.failed, self.closed, self.claim_args = rows, [], {}, False, None

    def claim(self, limit, max_attempts):
        self.claim_args = (limit, max_attempts)
        return self.rows

    def mark_sent(self, row_id): self.sent.append(row_id)
    def mark_failed(self, row_id, error): self.failed[row_id] = error
    def close(self): self.closed = True


def row(i, to="a@example.com", subject="Hi", body="Body"):
    return Outgoing(i, "ENQUIRY_RECEIVED", to, subject, body, 0)


class RecordingMailer:
    def __init__(self, fail_for=()):
        self.fail_for, self.out = set(fail_for), []

    def send(self, to, subject, body):
        if to in self.fail_for:
            raise ConnectionError("smtp down")
        self.out.append((to, subject, body))


def test_successful_batch_marks_all_sent_and_closes_the_store():
    store, mailer = FakeStore([row(1), row(2, "b@example.com")]), RecordingMailer()
    assert dispatch_once(store, mailer) == (2, 0)
    assert store.sent == [1, 2] and store.failed == {} and store.closed
    assert [m[0] for m in mailer.out] == ["a@example.com", "b@example.com"]


def test_one_failure_does_not_stop_the_rest_and_is_recorded():
    store = FakeStore([row(1, "bad@example.com"), row(2, "ok@example.com")])
    assert dispatch_once(store, RecordingMailer(fail_for=["bad@example.com"])) == (1, 1)
    assert store.sent == [2] and "ConnectionError: smtp down" in store.failed[1] and store.closed


def test_batch_size_and_attempt_limit_are_passed_to_the_store():
    store = FakeStore([])
    dispatch_once(store, RecordingMailer(), batch=7, max_attempts=3)
    assert store.claim_args == (7, 3) and store.closed


def test_store_is_closed_even_if_claim_blows_up():
    class Boom(FakeStore):
        def claim(self, limit, max_attempts): raise RuntimeError("db gone")
    store = Boom([])
    with pytest.raises(RuntimeError):
        dispatch_once(store, RecordingMailer())
    assert store.closed


# ---- mailer selection
def test_default_mailer_is_console(monkeypatch):
    monkeypatch.delenv("NOTIFY_MODE", raising=False)
    assert isinstance(mailer_from_env(), ConsoleMailer)


def test_smtp_mode_requires_a_host(monkeypatch):
    monkeypatch.setenv("NOTIFY_MODE", "smtp")
    monkeypatch.delenv("SMTP_HOST", raising=False)
    with pytest.raises(RuntimeError, match="SMTP_HOST"):
        mailer_from_env()


def test_unknown_mode_is_rejected(monkeypatch):
    monkeypatch.setenv("NOTIFY_MODE", "carrier-pigeon")
    with pytest.raises(RuntimeError, match="unknown"):
        mailer_from_env()


# ---- a real SMTP conversation against a minimal local server
class _Handler(socketserver.StreamRequestHandler):
    def handle(self):
        w = lambda s: (self.wfile.write((s + "\r\n").encode()), self.wfile.flush())  # noqa: E731
        w("220 test ESMTP")
        while True:
            line = self.rfile.readline().decode().strip()
            cmd = line.upper()
            if cmd.startswith(("EHLO", "HELO")):
                w("250 test")
            elif cmd.startswith(("MAIL FROM", "RCPT TO")):
                w("250 OK")
                if cmd.startswith("RCPT TO"):
                    self.server.rcpts.append(line)
            elif cmd == "DATA":
                w("354 go ahead")
                data = b""
                while not data.endswith(b"\r\n.\r\n"):
                    data += self.rfile.readline()
                self.server.messages.append(data[:-5])
                w("250 queued")
            elif cmd == "QUIT":
                w("221 bye")
                return
            elif not line:
                return
            else:
                w("250 OK")


@pytest.fixture
def smtp_server():
    srv = socketserver.ThreadingTCPServer(("127.0.0.1", 0), _Handler)
    srv.daemon_threads, srv.messages, srv.rcpts = True, [], []
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    yield srv
    srv.shutdown()
    srv.server_close()


def test_smtp_mailer_delivers_a_correct_message(smtp_server):
    port = smtp_server.server_address[1]
    SmtpMailer("127.0.0.1", port, starttls=False, sender="RentMove <no-reply@rentmove.test>").send(
        "owner@example.com", "New enquiry on Sea view home", "Hello,\n\nIs it free?")
    msg = email.message_from_bytes(smtp_server.messages[0])
    assert msg["To"] == "owner@example.com" and msg["From"] == "RentMove <no-reply@rentmove.test>"
    assert msg["Subject"] == "New enquiry on Sea view home"
    assert "Is it free?" in msg.get_payload(decode=True).decode()
    assert any("owner@example.com" in r for r in smtp_server.rcpts)


def test_header_injection_in_subject_or_recipient_is_refused(smtp_server):
    mailer = SmtpMailer("127.0.0.1", smtp_server.server_address[1], starttls=False)
    with pytest.raises(ValueError):
        mailer.send("owner@example.com", "Hi\r\nBcc: attacker@example.com", "x")
    with pytest.raises(ValueError):
        mailer.send("owner@example.com\r\nBcc: attacker@example.com", "Hi", "x")
    assert smtp_server.messages == []


def test_unreachable_smtp_server_raises_so_the_row_is_retried():
    with pytest.raises(OSError):
        SmtpMailer("127.0.0.1", 1, starttls=False, timeout=1).send("a@example.com", "s", "b")
