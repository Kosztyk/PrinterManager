#!/usr/bin/env python3
import argparse
import email
import io
import json
import logging
import os
import re
import shutil
import signal
import requests
import smtplib
import subprocess
import sys
import tempfile
import threading
import time
from dataclasses import dataclass
from datetime import datetime, timezone
from email.header import decode_header
from email.message import EmailMessage
from pathlib import Path
from typing import Iterable, List, Optional, Tuple

import imapclient
from bs4 import BeautifulSoup

DIRECT_PRINT_EXTENSIONS = {"pdf", "jpg", "jpeg", "gif", "png", "txt"}
TEXT_AS_TXT_EXTENSIONS = {"xml"}
OFFICE_TO_PDF_EXTENSIONS = {
    "doc", "docx", "odt", "rtf",
    "xls", "xlsx", "ods", "csv",
    "ppt", "pptx", "odp",
    "html", "htm", "xmlx",
}
ALL_ALLOWED_EXTENSIONS = DIRECT_PRINT_EXTENSIONS | TEXT_AS_TXT_EXTENSIONS | OFFICE_TO_PDF_EXTENSIONS

LOGGER = logging.getLogger("email2print")
STOP_EVENT = threading.Event()
STARTED_AT = datetime.now(timezone.utc).isoformat()


@dataclass
class RuntimePaths:
    config_path: Path
    state_path: Path
    log_path: Path


@dataclass
class AppConfig:
    enabled: bool
    email_account: str
    email_password: str
    smtp_username: str
    smtp_password: str
    from_address: str
    imap_server: str
    imap_port: int
    smtp_server: str
    smtp_port: int
    printer_name: str
    sleep_time: int
    confirm_subject: str
    print_email_body: bool
    security_word: str
    allowed_senders: List[str]
    allowed_attachment_types: List[str]
    detailed_confirmation: bool


class StateStore:
    def __init__(self, path: Path):
        self.path = path
        self._lock = threading.RLock()
        self.path.parent.mkdir(parents=True, exist_ok=True)

    def read(self) -> dict:
        with self._lock:
            if not self.path.exists():
                return {}
            try:
                return json.loads(self.path.read_text(encoding="utf-8"))
            except Exception as exc:
                LOGGER.warning("Failed to read state file %s: %s", self.path, exc)
                return {}

    def update(self, **kwargs) -> dict:
        with self._lock:
            state = {}
            if self.path.exists():
                try:
                    state = json.loads(self.path.read_text(encoding="utf-8"))
                except Exception as exc:
                    LOGGER.warning("Failed to read state file %s: %s", self.path, exc)
            for key, value in kwargs.items():
                if value is None:
                    state.pop(key, None)
                else:
                    state[key] = value
            state["updatedAt"] = utcnow()
            self._atomic_write(state)
            return state

    def _atomic_write(self, data: dict) -> None:
        tmp = self.path.with_suffix(self.path.suffix + ".tmp")
        tmp.write_text(json.dumps(data, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
        os.replace(tmp, self.path)


def configure_logging(log_path: Path) -> None:
    log_path.parent.mkdir(parents=True, exist_ok=True)
    LOGGER.setLevel(logging.INFO)
    LOGGER.handlers.clear()

    formatter = logging.Formatter("%(asctime)s [%(levelname)s] %(message)s")

    console_handler = logging.StreamHandler(sys.stdout)
    console_handler.setFormatter(formatter)
    LOGGER.addHandler(console_handler)

    file_handler = logging.FileHandler(log_path, encoding="utf-8")
    file_handler.setFormatter(formatter)
    LOGGER.addHandler(file_handler)


def utcnow() -> str:
    return datetime.now(timezone.utc).isoformat()


def decode_mime_words(value: Optional[str]) -> str:
    if not value:
        return ""
    parts = []
    for part, encoding in decode_header(value):
        if isinstance(part, bytes):
            parts.append(part.decode(encoding or "utf-8", errors="replace"))
        else:
            parts.append(part)
    return "".join(parts)


def html_to_plain_text(html: str) -> str:
    soup = BeautifulSoup(html or "", "html.parser")
    text = soup.get_text("\n", strip=True)
    text = re.sub(r"\n{3,}", "\n\n", text)
    return text.strip()


def normalize_extensions(values: Iterable[str]) -> List[str]:
    normalized = []
    for value in values:
        ext = str(value).strip().lower().lstrip(".")
        if not ext:
            continue
        if ext == "xmlx":
            normalized.append("xmlx")
        else:
            normalized.append(ext)
    return sorted(set(normalized))


def normalize_senders(values: Iterable[str]) -> List[str]:
    return sorted({str(value).strip().lower() for value in values if str(value).strip()})


def parse_list(value) -> List[str]:
    if value is None:
        return []
    if isinstance(value, list):
        return [str(item).strip() for item in value if str(item).strip()]
    if isinstance(value, str):
        return [item.strip() for item in value.split(",") if item.strip()]
    return []


def load_config(path: Path) -> AppConfig:
    raw = json.loads(path.read_text(encoding="utf-8"))
    allowed_senders = parse_list(raw.get("allowedSenders"))
    if not allowed_senders:
        allowed_senders = parse_list(raw.get("allowedRecipients"))

    allowed_attachment_types = normalize_extensions(
        parse_list(raw.get("allowedAttachmentTypes")) or ALL_ALLOWED_EXTENSIONS
    )

    return AppConfig(
        enabled=bool(raw.get("enabled", False)),
        email_account=str(raw.get("emailAccount", "")).strip(),
        email_password=str(raw.get("emailPassword", "")),
        smtp_username=str(raw.get("smtpUsername") or raw.get("emailAccount", "")).strip(),
        smtp_password=str(raw.get("smtpPassword") or raw.get("emailPassword", "")),
        from_address=str(raw.get("fromAddress") or raw.get("emailAccount", "")).strip(),
        imap_server=str(raw.get("imapServer", "")).strip(),
        imap_port=int(raw.get("imapPort", 993) or 993),
        smtp_server=str(raw.get("smtpServer", "")).strip(),
        smtp_port=int(raw.get("smtpPort", 587) or 587),
        printer_name=str(raw.get("printerName", "")).strip(),
        sleep_time=max(int(raw.get("sleepTime", 60) or 60), 5),
        confirm_subject=str(raw.get("confirmSubject", "Your Print Job Confirmation")).strip() or "Your Print Job Confirmation",
        print_email_body=bool(raw.get("printEmailBody", False)),
        security_word=str(raw.get("securityWord", "")).strip(),
        allowed_senders=normalize_senders(allowed_senders),
        allowed_attachment_types=allowed_attachment_types,
        detailed_confirmation=bool(raw.get("detailedConfirmation", False)),
    )


def validate_config(config: AppConfig) -> None:
    missing = []
    for field_name, value in {
        "emailAccount": config.email_account,
        "emailPassword": config.email_password,
        "imapServer": config.imap_server,
        "smtpServer": config.smtp_server,
        "smtpUsername": config.smtp_username,
        "smtpPassword": config.smtp_password,
        "fromAddress": config.from_address,
        "printerName": config.printer_name,
    }.items():
        if not str(value).strip():
            missing.append(field_name)

    if missing:
        raise ValueError(f"Missing required email2print settings: {', '.join(missing)}")


def get_clamav_config() -> Optional[dict]:
    url = os.getenv("CLAMAV_URL", "").strip()
    if not url:
        return None

    timeout_raw = os.getenv("CLAMAV_TIMEOUT_SECONDS", "30").strip()
    try:
        timeout = max(int(timeout_raw or "30"), 1)
    except ValueError:
        timeout = 30

    reject_on_error = os.getenv("CLAMAV_REJECT_ON_ERROR", "true").strip().lower() != "false"
    form_field = os.getenv("CLAMAV_FORM_FIELD", "FILES").strip() or "FILES"

    return {
        "url": url,
        "timeout": timeout,
        "reject_on_error": reject_on_error,
        "form_field": form_field,
    }


def extract_clamav_error_message(payload: object, form_field: Optional[str]) -> str:
    raw = ""
    if isinstance(payload, dict):
        data = payload.get("data") if isinstance(payload.get("data"), dict) else {}
        raw = (
            str(data.get("error") or "").strip()
            or str(payload.get("error") or "").strip()
            or str(payload.get("message") or "").strip()
            or str(data.get("message") or "").strip()
        )

    if raw and "only files key" in raw.lower():
        return "The antivirus service rejected the upload format. Configure CLAMAV_FORM_FIELD=FILES."
    if raw and "only" in raw.lower() and "key" in raw.lower() and form_field:
        return "The antivirus service rejected the upload format. Configure CLAMAV_FORM_FIELD to match the scanner API."
    if raw:
        return f"The antivirus service returned an error: {raw}"
    return "The antivirus service rejected the scan request."


def parse_clamav_verdict(response_text: str, status_code: int, file_name: str, form_field: Optional[str]) -> Tuple[Optional[bool], str]:
    try:
        payload = json.loads(response_text) if response_text else {}
    except json.JSONDecodeError:
        payload = None

    if status_code < 200 or status_code >= 300:
        return None, extract_clamav_error_message(payload or {}, form_field)

    if not isinstance(payload, dict):
        return None, "The antivirus service returned an unreadable response."

    if isinstance(payload.get("success"), bool) and not payload.get("success"):
        return None, extract_clamav_error_message(payload, form_field)

    data = payload.get("data") if isinstance(payload.get("data"), dict) else {}
    results = None
    for candidate in (data.get("result"), payload.get("result"), data.get("results"), payload.get("results")):
        if isinstance(candidate, list) and candidate:
            results = candidate
            break

    if results:
        infected_findings: List[str] = []
        saw_explicit_clean = False

        for item in results:
            if not isinstance(item, dict):
                continue

            infected_value = item.get("is_infected")
            if infected_value is None:
                infected_value = item.get("isInfected")
            if infected_value is None:
                infected_value = item.get("infected")

            clean_value = item.get("is_clean")
            if clean_value is None:
                clean_value = item.get("isClean")
            if clean_value is None:
                clean_value = item.get("clean")

            viruses = item.get("viruses") if isinstance(item.get("viruses"), list) else []
            viruses = [str(v).strip() for v in viruses if str(v).strip()]
            result_name = str(item.get("name") or item.get("file") or item.get("filename") or file_name).strip() or file_name

            if infected_value is True or viruses:
                details = ", ".join(viruses) if viruses else "malware detected"
                infected_findings.append(f"{result_name} ({details})")
                continue

            if infected_value is False or clean_value is True:
                saw_explicit_clean = True

        if infected_findings:
            return False, f"Antivirus blocked this file because malware was detected: {'; '.join(infected_findings)}"
        if saw_explicit_clean:
            return True, "The file passed the antivirus scan and is safe to print."

    top_infected = payload.get("is_infected")
    if top_infected is None:
        top_infected = payload.get("isInfected")
    if top_infected is None:
        top_infected = payload.get("infected")

    top_clean = payload.get("is_clean")
    if top_clean is None:
        top_clean = payload.get("isClean")
    if top_clean is None:
        top_clean = payload.get("clean")

    if top_infected is True:
        return False, "Antivirus blocked this file because malware was detected."
    if top_infected is False or top_clean is True:
        return True, "The file passed the antivirus scan and is safe to print."

    return None, "The antivirus service returned a response that could not be verified."


def scan_bytes_with_clamav(file_name: str, payload: bytes) -> Tuple[bool, str]:
    config = get_clamav_config()
    if not config:
        return True, "Antivirus scanning is disabled."

    try:
        response = requests.post(
            config["url"],
            files={config["form_field"]: (file_name, payload, "application/octet-stream")},
            timeout=config["timeout"],
        )
    except Exception as exc:
        message = f"Antivirus scan could not confirm this file is safe. {exc}"
        if config["reject_on_error"]:
            return False, message
        LOGGER.warning("%s", message)
        return True, message

    allowed, message = parse_clamav_verdict(response.text, response.status_code, file_name, config["form_field"])
    if allowed is True:
        return True, message

    if allowed is False:
        return False, message

    unknown_message = f"Antivirus scan could not confirm this file is safe. {message}"
    if config["reject_on_error"]:
        return False, unknown_message
    LOGGER.warning("%s", unknown_message)
    return True, unknown_message


def print_file(file_path: Path, config: AppConfig) -> bool:
    try:
        subprocess.run(["lp", "-E", "-d", config.printer_name, str(file_path)], check=True)
        LOGGER.info("Sent file to printer '%s': %s", config.printer_name, file_path)
        return True
    except subprocess.CalledProcessError as exc:
        LOGGER.error("Printing failed for %s: %s", file_path, exc)
        return False


def normalize_text_like_file(source_file: Path, working_dir: Path) -> Path:
    text_file = working_dir / f"{source_file.stem}.txt"
    shutil.copy2(source_file, text_file)
    return text_file


def convert_to_pdf(source_file: Path, working_dir: Path) -> Tuple[Optional[Path], List[Path]]:
    output_dir = working_dir / "converted"
    output_dir.mkdir(parents=True, exist_ok=True)
    profile_dir = working_dir / "lo-profile"
    profile_dir.mkdir(parents=True, exist_ok=True)

    command = [
        "soffice",
        "--headless",
        "--nologo",
        "--nodefault",
        "--nolockcheck",
        "--norestore",
        f"-env:UserInstallation=file://{profile_dir}",
        "--convert-to", "pdf:writer_pdf_Export",
        "--outdir", str(output_dir),
        str(source_file),
    ]

    result = subprocess.run(command, capture_output=True, text=True)
    if result.stdout.strip():
        LOGGER.info(result.stdout.strip())
    if result.stderr.strip():
        LOGGER.warning(result.stderr.strip())

    if result.returncode != 0:
        LOGGER.error("LibreOffice conversion failed for %s", source_file)
        return None, [output_dir, profile_dir]

    expected_pdf = output_dir / f"{source_file.stem}.pdf"
    if expected_pdf.exists():
        return expected_pdf, [output_dir, profile_dir]

    candidates = [path for path in output_dir.iterdir() if path.suffix.lower() == ".pdf"] if output_dir.exists() else []
    if len(candidates) == 1:
        return candidates[0], [output_dir, profile_dir]

    LOGGER.error("LibreOffice did not produce a PDF for %s", source_file.name)
    return None, [output_dir, profile_dir]


def cleanup_paths(paths: Iterable[Path]) -> None:
    for path in paths:
        try:
            if path.is_dir():
                shutil.rmtree(path, ignore_errors=True)
            elif path.exists():
                path.unlink(missing_ok=True)
        except Exception as exc:
            LOGGER.warning("Failed to clean up %s: %s", path, exc)


def send_confirmation_email(config: AppConfig, to_email: str, log_text: str, printed_files: List[str]) -> None:
    message = EmailMessage()
    message["Subject"] = config.confirm_subject
    message["From"] = config.from_address
    message["To"] = to_email

    if config.detailed_confirmation:
        body = f"Your print job was processed:\n\n{log_text}"
    else:
        lines = [
            f"{datetime.now().strftime('%Y-%m-%d %H:%M:%S')} - Your file '{name}' was printed on printer '{config.printer_name}'"
            for name in printed_files
        ]
        body = "\n".join(lines) if lines else "No files were printed."

    message.set_content(body)

    try:
        LOGGER.info("Sending confirmation email to %s", to_email)
        with smtplib.SMTP(config.smtp_server, config.smtp_port, timeout=20) as server:
            server.starttls()
            server.login(config.smtp_username, config.smtp_password)
            server.send_message(message)
        LOGGER.info("Confirmation email sent to %s", to_email)
    except Exception as exc:
        LOGGER.error("Error sending confirmation email: %s", exc)


def process_attachment(filename: str, payload: bytes, config: AppConfig, printed_files: List[str]) -> bool:
    decoded_name = decode_mime_words(filename) or "attachment.bin"
    suffix = Path(decoded_name).suffix.lower().lstrip(".")
    normalized_suffix = "xlsx" if suffix == "xmlx" else suffix

    if config.allowed_attachment_types and suffix not in config.allowed_attachment_types:
        LOGGER.warning("Attachment '%s' type .%s is not allowed. Skipping.", decoded_name, suffix or "bin")
        return False

    if suffix and suffix not in ALL_ALLOWED_EXTENSIONS:
        LOGGER.warning("Attachment '%s' type .%s is unsupported by the worker. Skipping.", decoded_name, suffix)
        return False

    if not payload or payload.strip() == b"":
        LOGGER.warning("Attachment '%s' is empty. Skipping.", decoded_name)
        return False

    scan_allowed, scan_message = scan_bytes_with_clamav(decoded_name, payload)
    if not scan_allowed:
        LOGGER.warning("Skipping attachment '%s': %s", decoded_name, scan_message)
        return False

    working_dir = Path(tempfile.mkdtemp(prefix="email2print-"))
    source_path = working_dir / f"attachment.{normalized_suffix or 'bin'}"
    source_path.write_bytes(payload)

    printable_path = source_path
    extra_cleanup: List[Path] = []

    try:
        if suffix in TEXT_AS_TXT_EXTENSIONS:
            printable_path = normalize_text_like_file(source_path, working_dir)
        elif suffix in OFFICE_TO_PDF_EXTENSIONS:
            printable_path, extra_cleanup = convert_to_pdf(source_path, working_dir)
            if not printable_path:
                LOGGER.error("Could not convert '%s' to PDF. Skipping.", decoded_name)
                return False

        LOGGER.info("Printing attachment '%s' using path %s", decoded_name, printable_path)
        if print_file(printable_path, config):
            printed_files.append(decoded_name)
            return True
        return False
    finally:
        cleanup_paths(extra_cleanup + [working_dir])


def extract_body_text_for_security_word(msg) -> str:
    parts: List[str] = []

    for part in msg.walk():
        if part.is_multipart():
            continue
        if part.get_filename():
            continue

        content_type = part.get_content_type()
        if content_type not in {"text/plain", "text/html"}:
            continue

        payload = part.get_payload(decode=True) or b""
        charset = part.get_content_charset() or "utf-8"
        try:
            decoded = payload.decode(charset, errors="ignore")
        except LookupError:
            decoded = payload.decode("utf-8", errors="ignore")

        if content_type == "text/html":
            decoded = html_to_plain_text(decoded)

        decoded = decoded.strip()
        if decoded:
            parts.append(decoded)

    return "\n".join(parts)


def email_contains_security_word(msg, security_word: str) -> bool:
    secret = (security_word or "").strip()
    if not secret:
        return False

    body_text = extract_body_text_for_security_word(msg)
    return secret.lower() in body_text.lower()


def process_email_body(content_type: str, payload: bytes, config: AppConfig, printed_files: List[str]) -> bool:
    if not config.print_email_body:
        LOGGER.info("Skipping email body part (%s) because printEmailBody is disabled.", content_type)
        return False

    if not payload or payload.strip() == b"":
        LOGGER.warning("Email body (%s) is empty. Skipping.", content_type)
        return False

    if content_type == "text/html":
        text = html_to_plain_text(payload.decode(errors="ignore"))
        if not text:
            LOGGER.warning("HTML email body is blank after stripping tags. Skipping.")
            return False
        body_bytes = text.encode("utf-8")
    else:
        body_bytes = payload

    working_dir = Path(tempfile.mkdtemp(prefix="email2print-body-"))
    body_path = working_dir / "email-body.txt"
    body_path.write_bytes(body_bytes)

    try:
        if print_file(body_path, config):
            printed_files.append(f"EmailBody-{content_type}")
            return True
        return False
    finally:
        cleanup_paths([working_dir])


def process_email_message(msg, config: AppConfig, state_store: StateStore) -> None:
    from_addr = email.utils.parseaddr(msg.get("From"))[1].lower()
    subject = decode_mime_words(msg.get("Subject", "(No Subject)"))
    printed_files: List[str] = []

    sender_allowed = not config.allowed_senders or from_addr in config.allowed_senders
    security_override_active = False

    if not sender_allowed:
        security_override_active = email_contains_security_word(msg, config.security_word)
        if not security_override_active:
            LOGGER.warning("Sender %s is not allowed and no valid security word was found in the email body. Skipping message.", from_addr)
            return
        LOGGER.info("Sender %s is not in the allowed sender list, but the configured security word was found in the email body. Attachment printing override is active.", from_addr)

    log_stream = io.StringIO()
    stream_handler = logging.StreamHandler(log_stream)
    stream_handler.setFormatter(logging.Formatter("%(asctime)s [%(levelname)s] %(message)s"))
    LOGGER.addHandler(stream_handler)

    LOGGER.info("Processing email from: %s", from_addr)
    LOGGER.info("Subject: %s", subject)
    printed_any = False

    try:
        for part in msg.walk():
            if part.is_multipart():
                continue

            content_type = part.get_content_type()
            filename = part.get_filename()
            payload = part.get_payload(decode=True)

            if filename:
                if process_attachment(filename, payload or b"", config, printed_files):
                    printed_any = True
            elif content_type in {"text/plain", "text/html"}:
                if sender_allowed:
                    if process_email_body(content_type, payload or b"", config, printed_files):
                        printed_any = True
                elif security_override_active:
                    LOGGER.info("Security word override matched for sender %s. Skipping body printing and allowing attachments only.", from_addr)
            else:
                LOGGER.info("Skipping unsupported non-attachment MIME part: %s", content_type)

        if not printed_any:
            LOGGER.warning("No printable content found in this email.")
        else:
            state_store.update(
                lastSuccessfulPrintAt=utcnow(),
                lastProcessedFrom=from_addr,
                lastPrintedFiles=printed_files,
                lastError=None,
            )
    finally:
        stream_handler.flush()
        LOGGER.removeHandler(stream_handler)
        send_confirmation_email(config, from_addr, log_stream.getvalue(), printed_files)
        log_stream.close()


def run_mailbox_check(config: AppConfig, state_store: StateStore) -> None:
    validate_config(config)

    LOGGER.info("Starting email2print mailbox check for %s", config.email_account)
    with imapclient.IMAPClient(config.imap_server, ssl=True, port=config.imap_port) as client:
        client.login(config.email_account, config.email_password)
        client.select_folder("INBOX")
        messages = client.search(["UNSEEN"])
        LOGGER.info("Found %s unseen messages", len(messages))
        state_store.update(lastMailboxCheckAt=utcnow(), lastSeenMessageCount=len(messages), lastError=None)

        for uid, message_data in client.fetch(messages, ["RFC822"]).items():
            raw_email = message_data[b"RFC822"]
            msg = email.message_from_bytes(raw_email)
            process_email_message(msg, config, state_store)
            client.add_flags(uid, [b"\\Seen"])


def loop_forever(paths: RuntimePaths, state_store: StateStore) -> None:
    while not STOP_EVENT.is_set():
        try:
            config = load_config(paths.config_path)
            if not config.enabled:
                LOGGER.info("email2print is disabled in config. Sleeping %ss.", config.sleep_time)
                state_store.update(running=True, pid=os.getpid(), lastError=None)
                STOP_EVENT.wait(config.sleep_time)
                continue
            run_mailbox_check(config, state_store)
        except Exception as exc:
            LOGGER.error("Unexpected error during mailbox loop: %s", exc, exc_info=True)
            state_store.update(lastError=str(exc), lastMailboxCheckAt=utcnow())
            try:
                sleep_for = load_config(paths.config_path).sleep_time
            except Exception:
                sleep_for = 60
            STOP_EVENT.wait(max(sleep_for, 5))
            continue

        sleep_for = load_config(paths.config_path).sleep_time
        LOGGER.info("Sleeping %ss before next mailbox check.", sleep_for)
        STOP_EVENT.wait(sleep_for)


def run_once(paths: RuntimePaths, state_store: StateStore) -> int:
    try:
        config = load_config(paths.config_path)
        if not config.enabled:
            LOGGER.info("email2print is disabled in config. One-shot check skipped.")
            state_store.update(running=False, pid=None, lastError=None)
            return 0
        run_mailbox_check(config, state_store)
        return 0
    except Exception as exc:
        LOGGER.error("Unexpected error during one-shot mailbox check: %s", exc, exc_info=True)
        state_store.update(lastError=str(exc), lastMailboxCheckAt=utcnow())
        return 1


def install_signal_handlers(state_store: StateStore) -> None:
    def _handle_signal(signum, _frame):
        LOGGER.info("Received signal %s, shutting down email2print worker", signum)
        state_store.update(running=False, pid=None)
        STOP_EVENT.set()

    signal.signal(signal.SIGTERM, _handle_signal)
    signal.signal(signal.SIGINT, _handle_signal)


def parse_args() -> argparse.Namespace:
    parser = argparse.ArgumentParser(description="Managed email2print worker for Printamos")
    parser.add_argument("--config", required=True, help="Path to email2print.json")
    parser.add_argument("--state", required=True, help="Path to email2print-state.json")
    parser.add_argument("--log", required=True, help="Path to email2print.log")
    parser.add_argument("--mode", choices=["loop", "once"], default="loop", help="Worker mode")
    return parser.parse_args()


def main() -> int:
    args = parse_args()
    paths = RuntimePaths(
        config_path=Path(args.config),
        state_path=Path(args.state),
        log_path=Path(args.log),
    )

    configure_logging(paths.log_path)
    state_store = StateStore(paths.state_path)
    install_signal_handlers(state_store)

    state_store.update(running=True, pid=os.getpid(), lastStartedAt=STARTED_AT, lastError=None)
    LOGGER.info("email2print worker starting in %s mode", args.mode)
    LOGGER.info("Using config: %s", paths.config_path)
    LOGGER.info("Using state file: %s", paths.state_path)
    LOGGER.info("Using log file: %s", paths.log_path)

    if args.mode == "once":
        exit_code = run_once(paths, state_store)
        state_store.update(running=False, pid=None)
        return exit_code

    try:
        loop_forever(paths, state_store)
        return 0
    finally:
        state_store.update(running=False, pid=None)
        LOGGER.info("email2print worker stopped")


if __name__ == "__main__":
    raise SystemExit(main())
