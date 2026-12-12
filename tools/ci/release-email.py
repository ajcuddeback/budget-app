#!/usr/bin/env python3
"""Email a published release's notes and its signed APK to the owner's household.

CI ONLY: run by the `notify` job of .github/workflows/release-apk.yml, after the APK is attached
to the Release. Never run on a developer machine or the owner's server.

    python3 -I tools/ci/release-email.py               send, reading the environment below
    python3 -I tools/ci/release-email.py --selfcheck   prove the message and the fallbacks, offline

Environment (all required unless a default is given):
    SMTP_HOST, SMTP_USERNAME, SMTP_PASSWORD   the mail account that sends (secrets)
    SMTP_PORT                                 465 (implicit TLS, default) or 587 (STARTTLS)
    RELEASE_EMAIL_TO                          comma-separated recipients (a secret: the repository
                                              is public, and these are people's addresses)
    RELEASE_EMAIL_FROM                        the From address (default: SMTP_USERNAME)
    VERSION, TAG, RELEASE_URL                 which release this is
    NOTES_FILE                                the Release's notes (its CHANGELOG section)
    APK_FILE                                  the signed APK; its .sha256 must sit beside it
    MAX_ATTACHMENT_BYTES                      attach the APK only up to this size (default 18 MB:
                                              base64 grows it by a third, and Gmail caps a whole
                                              message at 25 MB)

Security (ADR-0065):
- TLS always, with certificate and host checks; there is no plaintext mode to fall back to.
- Nothing prints a secret or a recipient: the log names only how many people were sent to, and a
  failure prints the error's type and SMTP code, never its text, which can echo addresses.
- Header values are checked for line breaks, so no value can add a header or a recipient.
- If the server refuses the message with the APK (Gmail refuses every .apk attachment, and some
  servers refuse large mail), it is sent again without the APK, with the download link and the
  checksum instead, so the notes always arrive. Only a refusal of the plain message fails the job.
"""

import os
import re
import smtplib
import ssl
import sys
from email.message import EmailMessage
from email.utils import formataddr, getaddresses, make_msgid

DEFAULT_MAX_ATTACHMENT_BYTES = 18 * 1024 * 1024
VERSION_RE = re.compile(r"^[0-9]+\.[0-9]+\.[0-9]+$")
# A deliberately plain shape: no display names, no quoting, no comments.
ADDRESS_RE = re.compile(r"^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\.[A-Za-z]{2,}$")


class ConfigError(Exception):
    """A missing or malformed setting. The message never contains a secret's value."""


def _single_line(name, value):
    if "\r" in value or "\n" in value:
        raise ConfigError(f"{name} must be one line")
    return value


def parse_recipients(raw):
    _single_line("RELEASE_EMAIL_TO", raw)
    addresses = [addr.strip() for _, addr in getaddresses([raw]) if addr.strip()]
    if not addresses:
        raise ConfigError("RELEASE_EMAIL_TO names no recipient")
    for addr in addresses:
        if not ADDRESS_RE.match(addr):
            # The address itself is not echoed: the log is public on a public repository.
            raise ConfigError("RELEASE_EMAIL_TO holds something that is not a plain address")
    # Keep the order, drop repeats.
    return list(dict.fromkeys(addresses))


def build_message(*, version, tag, release_url, notes, sender, recipients, apk_path, sha256_line,
                  attach):
    """Return the message. With attach=False the APK is left out and the body says where it is."""
    if not VERSION_RE.match(version):
        raise ConfigError("VERSION is not MAJOR.MINOR.PATCH")
    _single_line("TAG", tag)
    _single_line("RELEASE_URL", release_url)
    if not release_url.startswith("https://"):
        raise ConfigError("RELEASE_URL must be https")

    apk_name = os.path.basename(apk_path)
    download_url = release_url.replace("/releases/tag/", "/releases/download/", 1) + "/" + apk_name
    checksum = sha256_line.split()[0] if sha256_line.split() else ""
    if not re.fullmatch(r"[0-9a-f]{64}", checksum):
        raise ConfigError("the .sha256 file does not hold a SHA-256")

    msg = EmailMessage()
    msg["Subject"] = f"Budget Owl {version} is out"
    msg["From"] = formataddr(("Budget Owl releases", sender))
    msg["To"] = ", ".join(recipients)
    msg["Message-ID"] = make_msgid(domain=sender.rsplit("@", 1)[-1])

    if attach:
        how = f"The Android app is attached: {apk_name}."
    else:
        how = f"Download the Android app:\n{download_url}"
    body = "\n".join([
        f"Budget Owl {version} has been released.",
        "",
        how,
        "",
        "Before installing, you can check the file's SHA-256 is:",
        checksum,
        "",
        "Phones that use Obtainium will offer the update on their own.",
        "Upgrade the server before the phone app.",
        "",
        "What's new",
        "----------",
        "",
        notes.strip() or "See the release page.",
        "",
        f"Release page: {release_url}",
        "",
    ])
    msg.set_content(body)

    if attach:
        with open(apk_path, "rb") as fh:
            msg.add_attachment(fh.read(), maintype="application",
                               subtype="vnd.android.package-archive", filename=apk_name)
    return msg


def deliver(msg, *, host, port, username, password, smtp_factory=None):
    context = ssl.create_default_context()
    if smtp_factory is not None:
        server = smtp_factory(host, port)
    elif port == 465:
        server = smtplib.SMTP_SSL(host, port, context=context, timeout=60)
    else:
        server = smtplib.SMTP(host, port, timeout=60)
    with server:
        if smtp_factory is None and port != 465:
            server.ehlo()
            # STARTTLS is required, never optional: starttls() raises if the server lacks it.
            server.starttls(context=context)
            server.ehlo()
        server.login(username, password)
        refused = server.send_message(msg)
    return refused


def send(settings, *, smtp_factory=None, log=print):
    """Send with the APK when it fits, and fall back to the link if the server refuses it."""
    size = os.path.getsize(settings["apk_path"])
    attach = size <= settings["max_attachment_bytes"]
    if not attach:
        log(f"The APK is {size} bytes, over the {settings['max_attachment_bytes']}-byte limit: "
            "sending the download link instead.")

    common = {k: settings[k] for k in ("version", "tag", "release_url", "notes", "sender",
                                       "recipients", "apk_path", "sha256_line")}
    server = {k: settings[k] for k in ("host", "port", "username", "password")}

    if attach:
        try:
            refused = deliver(build_message(**common, attach=True), **server,
                              smtp_factory=smtp_factory)
            return report(refused, settings["recipients"], "with the APK attached", log)
        except (smtplib.SMTPDataError, smtplib.SMTPSenderRefused,
                smtplib.SMTPRecipientsRefused) as err:
            code = getattr(err, "smtp_code", None)
            log(f"The mail server refused the message with the APK (SMTP {code}); "
                "sending it again with the download link instead.")

    refused = deliver(build_message(**common, attach=False), **server, smtp_factory=smtp_factory)
    return report(refused, settings["recipients"], "with the download link", log)


def report(refused, recipients, how, log):
    delivered = len(recipients) - len(refused or {})
    log(f"Release email sent {how} to {delivered} of {len(recipients)} recipients.")
    if refused:
        # Not which ones: their addresses stay out of the public log.
        log(f"::warning::The mail server refused {len(refused)} recipient(s).")
    return delivered


def safe_error(err):
    """Name a mail failure without its text: SMTP errors often echo addresses back."""
    code = getattr(err, "smtp_code", None)
    return f"Sending the release email failed: {type(err).__name__}" + (f" (SMTP {code})" if code else "")


def settings_from_env(env):
    def need(name):
        value = env.get(name, "")
        if not value.strip():
            raise ConfigError(f"{name} is not set (see docs/guides/release-email.md)")
        return value.strip()

    port_raw = env.get("SMTP_PORT", "").strip() or "465"
    if port_raw not in ("465", "587"):
        raise ConfigError("SMTP_PORT must be 465 or 587")
    max_raw = env.get("MAX_ATTACHMENT_BYTES", "").strip() or str(DEFAULT_MAX_ATTACHMENT_BYTES)
    if not max_raw.isdigit():
        raise ConfigError("MAX_ATTACHMENT_BYTES must be a whole number")

    username = need("SMTP_USERNAME")
    sender = (env.get("RELEASE_EMAIL_FROM", "").strip() or username)
    _single_line("RELEASE_EMAIL_FROM", sender)
    if not ADDRESS_RE.match(sender):
        raise ConfigError("RELEASE_EMAIL_FROM (or SMTP_USERNAME) is not a plain address")

    apk_path = need("APK_FILE")
    with open(need("NOTES_FILE"), encoding="utf-8") as fh:
        notes = fh.read()
    with open(apk_path + ".sha256", encoding="utf-8") as fh:
        sha256_line = fh.read()

    return {
        "host": _single_line("SMTP_HOST", need("SMTP_HOST")),
        "port": int(port_raw),
        "username": username,
        "password": need("SMTP_PASSWORD"),
        "sender": sender,
        "recipients": parse_recipients(need("RELEASE_EMAIL_TO")),
        "version": need("VERSION"),
        "tag": need("TAG"),
        "release_url": need("RELEASE_URL"),
        "notes": notes,
        "apk_path": apk_path,
        "sha256_line": sha256_line,
        "max_attachment_bytes": int(max_raw),
    }


# --------------------------------------------------------------------------------- self-check

def selfcheck():
    import tempfile

    failures = []

    def expect(name, cond):
        print(f"  {'ok' if cond else 'FAILED'}: {name}")
        if not cond:
            failures.append(name)

    def raises(fn, exc=ConfigError):
        try:
            fn()
        except exc:
            return True
        return False

    class FakeSMTP:
        """Records what was sent; refuses messages with an attachment when told to."""

        sent = []
        refuse_attachments = False

        def __init__(self, host, port):
            self.host, self.port = host, port

        def __enter__(self):
            return self

        def __exit__(self, *exc):
            return False

        def login(self, username, password):
            self.username = username

        def send_message(self, msg):
            if FakeSMTP.refuse_attachments and any(True for _ in msg.iter_attachments()):
                raise smtplib.SMTPDataError(552, b"5.7.0 This message was blocked")
            FakeSMTP.sent.append(msg)
            return {}

    with tempfile.TemporaryDirectory() as tmp:
        apk = os.path.join(tmp, "budget-owl-1.2.3.apk")
        with open(apk, "wb") as fh:
            fh.write(b"PK\x03\x04 not really an apk")
        digest = "ab" * 32
        with open(apk + ".sha256", "w", encoding="utf-8") as fh:
            fh.write(f"{digest}  budget-owl-1.2.3.apk\n")
        notes = os.path.join(tmp, "notes.md")
        with open(notes, "w", encoding="utf-8") as fh:
            fh.write("### What's new\n\n- **Bills link themselves.**\n")

        env = {
            "SMTP_HOST": "smtp.example.com", "SMTP_USERNAME": "releases@example.com",
            "SMTP_PASSWORD": "not-a-real-password", "RELEASE_EMAIL_TO": "a@example.com, b@example.org",
            "VERSION": "1.2.3", "TAG": "v1.2.3",
            "RELEASE_URL": "https://github.com/ajcuddeback/budget-app/releases/tag/v1.2.3",
            "NOTES_FILE": notes, "APK_FILE": apk,
        }
        settings = settings_from_env(env)
        expect("defaults: port 465, sender is the username",
               settings["port"] == 465 and settings["sender"] == "releases@example.com")
        expect("two recipients parsed", settings["recipients"] == ["a@example.com", "b@example.org"])

        logs = []
        FakeSMTP.sent, FakeSMTP.refuse_attachments = [], False
        send(settings, smtp_factory=FakeSMTP, log=logs.append)
        msg = FakeSMTP.sent[-1]
        atts = list(msg.iter_attachments())
        body = msg.get_body(("plain",)).get_content()
        expect("one message, APK attached", len(FakeSMTP.sent) == 1 and len(atts) == 1
               and atts[0].get_filename() == "budget-owl-1.2.3.apk")
        expect("subject names the version", msg["Subject"] == "Budget Owl 1.2.3 is out")
        expect("body carries the notes, checksum and release page",
               "Bills link themselves" in body and digest in body and env["RELEASE_URL"] in body)
        expect("both recipients on To", "a@example.com" in msg["To"] and "b@example.org" in msg["To"])
        expect("the log names no recipient and no password",
               not any("example.org" in line or "a@example" in line or "not-a-real" in line
                       for line in logs))

        logs = []
        FakeSMTP.sent, FakeSMTP.refuse_attachments = [], True
        send(settings, smtp_factory=FakeSMTP, log=logs.append)
        msg = FakeSMTP.sent[-1]
        body = msg.get_body(("plain",)).get_content()
        expect("a refused attachment is resent as a link",
               len(FakeSMTP.sent) == 1 and not list(msg.iter_attachments())
               and "/releases/download/v1.2.3/budget-owl-1.2.3.apk" in body)
        expect("the fallback is logged", any("refused the message with the APK" in l for l in logs))

        FakeSMTP.sent, FakeSMTP.refuse_attachments = [], False
        small = dict(settings, max_attachment_bytes=4)
        send(small, smtp_factory=FakeSMTP, log=lambda _: None)
        expect("an APK over the limit is sent as a link",
               not list(FakeSMTP.sent[-1].iter_attachments()))

        class Unreachable(FakeSMTP):
            def send_message(self, msg):
                raise smtplib.SMTPDataError(554, b"rejected")
        expect("a refusal of the plain message fails the job",
               raises(lambda: send(settings, smtp_factory=Unreachable, log=lambda _: None),
                      smtplib.SMTPDataError))

        class AllRefused(FakeSMTP):
            def send_message(self, msg):
                raise smtplib.SMTPRecipientsRefused(
                    {"a@example.com": (550, b"5.1.1 <a@example.com> mailbox unavailable")})
        try:
            send(settings, smtp_factory=AllRefused, log=lambda _: None)
            leaked = None
        except smtplib.SMTPException as err:
            leaked = safe_error(err)
        expect("a refusal of every recipient fails without naming them",
               leaked is not None and "example" not in leaked)

        import io
        import contextlib
        stderr = io.StringIO()
        real_send = globals()["send"]
        globals()["send"] = lambda _settings: real_send(_settings, smtp_factory=AllRefused,
                                                         log=lambda _: None)
        try:
            saved = dict(os.environ)
            os.environ.update(env)
            with contextlib.redirect_stderr(stderr):
                rc = main(["release-email.py"])
        finally:
            globals()["send"] = real_send
            os.environ.clear()
            os.environ.update(saved)
        expect("main fails the job and prints no address",
               rc == 1 and "example" not in stderr.getvalue() and "failed" in stderr.getvalue())

        expect("a header-injecting recipient is refused",
               raises(lambda: parse_recipients("a@example.com\r\nBcc: x@evil.test")))
        expect("a recipient that is not a plain address is refused",
               raises(lambda: parse_recipients("not an address")))
        expect("no recipient is refused", raises(lambda: parse_recipients(" , ")))
        expect("an unset secret is refused",
               raises(lambda: settings_from_env(dict(env, SMTP_PASSWORD=""))))
        expect("a plaintext port is refused",
               raises(lambda: settings_from_env(dict(env, SMTP_PORT="25"))))
        expect("a malformed version is refused",
               raises(lambda: build_message(**{k: settings[k] for k in (
                   "tag", "release_url", "notes", "sender", "recipients", "apk_path",
                   "sha256_line")}, version="1.2.3\nBcc: x@evil.test", attach=False)))
        expect("a release URL that is not https is refused",
               raises(lambda: build_message(**{k: settings[k] for k in (
                   "version", "tag", "notes", "sender", "recipients", "apk_path",
                   "sha256_line")}, release_url="http://example.com/x", attach=False)))

    return 1 if failures else 0


def main(argv):
    if argv[1:] == ["--selfcheck"]:
        return selfcheck()
    if argv[1:]:
        print(__doc__, file=sys.stderr)
        return 2
    try:
        settings = settings_from_env(os.environ)
    except (ConfigError, OSError) as err:
        print(f"::error::{err}", file=sys.stderr)
        return 1
    try:
        send(settings)
    except (smtplib.SMTPException, OSError) as err:
        print(f"::error::{safe_error(err)}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
