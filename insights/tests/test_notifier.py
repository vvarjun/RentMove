import json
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


# ---------- SMS / WhatsApp ----------
from app.notifier import ConsoleMessenger, TwilioMessenger, messenger_from_env  # noqa: E402


class RecordingMessenger:
    def __init__(self, fail=False):
        self.fail, self.out = fail, []

    def send(self, channel, to, body, kind, params):
        if self.fail:
            raise ConnectionError("provider down")
        self.out.append((channel, to, body, kind, params))


def phone_row(i, channel="SMS"):
    return Outgoing(i, "RENT_DUE_SOON", None, "RENT_DUE_SOON", "RentMove: rent due", 0, channel, "+919876543210",
                    {"1": "Anu", "2": "Rs. 100.00"})


def test_rows_are_routed_by_channel():
    store, mailer, messenger = FakeStore([row(1), phone_row(2, "SMS"), phone_row(3, "WHATSAPP")]), RecordingMailer(), RecordingMessenger()
    assert dispatch_once(store, mailer, messenger=messenger) == (3, 0)
    assert [m[0] for m in mailer.out] == ["a@example.com"]
    assert [(m[0], m[1], m[3]) for m in messenger.out] == [("SMS", "+919876543210", "RENT_DUE_SOON"),
                                                         ("WHATSAPP", "+919876543210", "RENT_DUE_SOON")]
    assert messenger.out[0][4] == {"1": "Anu", "2": "Rs. 100.00"}


def test_messenger_failure_is_recorded_and_does_not_stop_email():
    store, mailer = FakeStore([phone_row(1), row(2)]), RecordingMailer()
    assert dispatch_once(store, mailer, messenger=RecordingMessenger(fail=True)) == (1, 1)
    assert store.sent == [2] and "provider down" in store.failed[1]


def test_phone_rows_default_to_console_messenger(caplog):
    caplog.set_level("INFO")
    assert dispatch_once(FakeStore([phone_row(1)]), RecordingMailer()) == (1, 0)
    assert "[console sms] to=+919876543210" in caplog.text


class FakeHttp:
    def __init__(self, status=201, text='{"sid":"SM1"}'):
        self.status, self.text, self.calls = status, text, []

    def __call__(self, url, form, auth):
        self.calls.append((url, form, auth))
        return self.status, self.text


def test_twilio_sms_uses_from_or_messaging_service():
    http = FakeHttp()
    TwilioMessenger("AC1", "tok", sms_from="+15550001111", http=http).send("SMS", "+919876543210", "hi", "K", {})
    url, form, auth = http.calls[0]
    assert url == "https://api.twilio.com/2010-04-01/Accounts/AC1/Messages.json" and auth == ("AC1", "tok")
    assert form == {"To": "+919876543210", "Body": "hi", "From": "+15550001111"}
    http = FakeHttp()
    TwilioMessenger("AC1", "tok", messaging_service_sid="MG1", http=http).send("SMS", "+919876543210", "hi", "K", {})
    assert http.calls[0][1] == {"To": "+919876543210", "Body": "hi", "MessagingServiceSid": "MG1"}


def test_twilio_whatsapp_uses_the_template_for_the_kind_else_plain_text():
    http = FakeHttp()
    m = TwilioMessenger("AC1", "tok", whatsapp_from="+14155238886",
                        whatsapp_templates={"RENT_OVERDUE": "HXabc"}, http=http)
    m.send("WHATSAPP", "+919876543210", "text", "RENT_OVERDUE", {"1": "Anu", "5": "8"})
    form = http.calls[0][1]
    assert form["To"] == "whatsapp:+919876543210" and form["From"] == "whatsapp:+14155238886"
    assert form["ContentSid"] == "HXabc" and json.loads(form["ContentVariables"]) == {"1": "Anu", "5": "8"}
    assert "Body" not in form
    m.send("WHATSAPP", "+919876543210", "plain", "RENT_DUE_SOON", {})
    assert http.calls[1][1]["Body"] == "plain" and "ContentSid" not in http.calls[1][1]


def test_twilio_errors_raise_with_the_provider_message():
    m = TwilioMessenger("AC1", "tok", sms_from="+1", http=FakeHttp(400, '{"code":21211,"message":"Invalid To number"}'))
    with pytest.raises(RuntimeError, match="Twilio 400: Invalid To number"):
        m.send("SMS", "+910000000000", "hi", "K", {})
    with pytest.raises(RuntimeError, match="TWILIO_WHATSAPP_FROM"):
        TwilioMessenger("AC1", "tok", http=FakeHttp()).send("WHATSAPP", "+91", "x", "K", {})
    with pytest.raises(RuntimeError, match="TWILIO_SMS_FROM"):
        TwilioMessenger("AC1", "tok", http=FakeHttp()).send("SMS", "+91", "x", "K", {})


def test_messenger_from_env(monkeypatch):
    for k in ("MESSAGING_MODE", "TWILIO_ACCOUNT_SID", "TWILIO_AUTH_TOKEN", "TWILIO_WHATSAPP_TEMPLATES"):
        monkeypatch.delenv(k, raising=False)
    assert isinstance(messenger_from_env(), ConsoleMessenger)
    monkeypatch.setenv("MESSAGING_MODE", "twilio")
    with pytest.raises(RuntimeError, match="TWILIO_ACCOUNT_SID"):
        messenger_from_env()
    monkeypatch.setenv("TWILIO_ACCOUNT_SID", "AC1")
    monkeypatch.setenv("TWILIO_AUTH_TOKEN", "tok")
    monkeypatch.setenv("TWILIO_WHATSAPP_TEMPLATES", '{"RENT_OVERDUE": "HX1"}')
    m = messenger_from_env()
    assert isinstance(m, TwilioMessenger) and m.templates == {"RENT_OVERDUE": "HX1"}
    monkeypatch.setenv("TWILIO_WHATSAPP_TEMPLATES", "[1]")
    with pytest.raises(RuntimeError, match="JSON object"):
        messenger_from_env()
    monkeypatch.setenv("MESSAGING_MODE", "pigeon")
    with pytest.raises(RuntimeError, match="unknown MESSAGING_MODE"):
        messenger_from_env()
