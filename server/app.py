#!/usr/bin/env python3
"""Server minimale di sincronizzazione per Studio2.

Basi:
  GET  /health                -> {"status": "ok"}
  GET  /api/v1/backup/meta    -> metadati dell'ultimo backup
  POST /api/v1/backup         -> carica un backup ZIP (application/zip)
  GET  /api/v1/backup         -> scarica l'ultimo backup ZIP

Tutte le API /api/v1/* richiedono l'header:
  Authorization: Bearer <SYNC_TOKEN>

Il server è volutamente a utente singolo: conserva l'ultimo backup
caricato con il token configurato. I file vengono scritti in modo atomico
(temp + rename) per non lasciare backup parziali.
"""
from __future__ import annotations

import hashlib
import hmac
import json
import os
import sys
import tempfile
import threading
from datetime import datetime, timezone
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

DATA_DIR = Path(os.environ.get("DATA_DIR", "/data"))
SYNC_TOKEN = os.environ.get("SYNC_TOKEN", "").strip()
HOST = os.environ.get("HOST", "0.0.0.0")
PORT = int(os.environ.get("PORT", "8080"))
MAX_BACKUP_MB = int(os.environ.get("MAX_BACKUP_MB", "512"))
MAX_BACKUP_BYTES = MAX_BACKUP_MB * 1024 * 1024
BACKUP_FILE = DATA_DIR / "backup.zip"
META_FILE = DATA_DIR / "meta.json"
LOCK = threading.Lock()


def now_iso() -> str:
    return datetime.now(timezone.utc).isoformat().replace("+00:00", "Z")


def write_json_atomic(path: Path, payload: dict) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    fd, tmp_name = tempfile.mkstemp(prefix=path.name + ".", suffix=".tmp", dir=path.parent)
    try:
        with os.fdopen(fd, "w", encoding="utf-8") as handle:
            json.dump(payload, handle, ensure_ascii=False)
            handle.flush()
            os.fsync(handle.fileno())
        os.replace(tmp_name, path)
    finally:
        try:
            os.unlink(tmp_name)
        except FileNotFoundError:
            pass


def read_meta() -> dict:
    if not BACKUP_FILE.is_file():
        return {"exists": False}
    try:
        meta = json.loads(META_FILE.read_text(encoding="utf-8"))
    except (OSError, ValueError):
        meta = {}
    stat = BACKUP_FILE.stat()
    meta.setdefault("exists", True)
    meta.setdefault("sizeBytes", stat.st_size)
    meta.setdefault("updatedAt", datetime.fromtimestamp(stat.st_mtime, timezone.utc).isoformat().replace("+00:00", "Z"))
    return meta


class SyncHandler(BaseHTTPRequestHandler):
    server_version = "StudioSync/1.0"

    # ── Helpers ────────────────────────────────────────────────────────────
    def send_json(self, status: int, payload: dict) -> None:
        body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(body)

    def send_error_json(self, status: int, message: str) -> None:
        self.send_json(status, {"error": message})

    def is_authorized(self) -> bool:
        header = self.headers.get("Authorization", "")
        prefix = "Bearer "
        if not header.startswith(prefix):
            return False
        supplied = header[len(prefix):].strip()
        return bool(SYNC_TOKEN) and hmac.compare_digest(supplied.encode(), SYNC_TOKEN.encode())

    def require_auth(self) -> bool:
        if self.is_authorized():
            return True
        self.send_error_json(HTTPStatus.UNAUTHORIZED, "Token mancante o non valido")
        return False

    def do_GET(self) -> None:  # noqa: N802
        path = self.path.split("?", 1)[0]
        if path == "/health":
            self.send_json(HTTPStatus.OK, {"status": "ok"})
            return
        if path == "/api/v1/backup/meta":
            if not self.require_auth():
                return
            with LOCK:
                self.send_json(HTTPStatus.OK, read_meta())
            return
        if path == "/api/v1/backup":
            if not self.require_auth():
                return
            with LOCK:
                if not BACKUP_FILE.is_file():
                    self.send_error_json(HTTPStatus.NOT_FOUND, "Nessun backup caricato sul server")
                    return
                size = BACKUP_FILE.stat().st_size
                sha256 = hashlib.sha256(BACKUP_FILE.read_bytes()).hexdigest()
                self.send_response(HTTPStatus.OK)
                self.send_header("Content-Type", "application/zip")
                self.send_header("Content-Length", str(size))
                self.send_header("X-Backup-Sha256", sha256)
                self.send_header("Cache-Control", "no-store")
                self.end_headers()
                with BACKUP_FILE.open("rb") as source:
                    while True:
                        chunk = source.read(64 * 1024)
                        if not chunk:
                            break
                        self.wfile.write(chunk)
            return
        self.send_error_json(HTTPStatus.NOT_FOUND, "Endpoint non trovato")

    def do_POST(self) -> None:  # noqa: N802
        path = self.path.split("?", 1)[0]
        if path != "/api/v1/backup":
            self.send_error_json(HTTPStatus.NOT_FOUND, "Endpoint non trovato")
            return
        if not self.require_auth():
            return
        raw_length = self.headers.get("Content-Length")
        if raw_length is None:
            self.send_error_json(HTTPStatus.LENGTH_REQUIRED, "Content-Length mancante")
            return
        try:
            length = int(raw_length)
        except ValueError:
            self.send_error_json(HTTPStatus.BAD_REQUEST, "Content-Length non valido")
            return
        if length <= 0:
            self.send_error_json(HTTPStatus.BAD_REQUEST, "Backup vuoto")
            return
        if length > MAX_BACKUP_BYTES:
            self.send_error_json(HTTPStatus.REQUEST_ENTITY_TOO_LARGE, "Backup troppo grande")
            return

        DATA_DIR.mkdir(parents=True, exist_ok=True)
        fd, tmp_name = tempfile.mkstemp(prefix="upload.", suffix=".zip", dir=DATA_DIR)
        digest = hashlib.sha256()
        try:
            remaining = length
            with os.fdopen(fd, "wb") as target:
                while remaining > 0:
                    chunk = self.rfile.read(min(64 * 1024, remaining))
                    if not chunk:
                        raise ConnectionError("Upload interrotto")
                    target.write(chunk)
                    digest.update(chunk)
                    remaining -= len(chunk)
                target.flush()
                os.fsync(target.fileno())
            if Path(tmp_name).stat().st_size == 0:
                raise ValueError("Backup vuoto")
            with LOCK:
                os.replace(tmp_name, BACKUP_FILE)
                meta = {
                    "exists": True,
                    "updatedAt": now_iso(),
                    "sizeBytes": length,
                    "sha256": digest.hexdigest(),
                }
                write_json_atomic(META_FILE, meta)
                self.send_json(HTTPStatus.OK, meta)
        except (ConnectionError, OSError, ValueError) as exc:
            try:
                os.unlink(tmp_name)
            except FileNotFoundError:
                pass
            self.send_error_json(HTTPStatus.BAD_REQUEST, f"Upload non riuscito: {exc}")

    def log_message(self, fmt: str, *args) -> None:  # noqa: A003
        sys.stderr.write("%s - %s\n" % (self.address_string(), fmt % args))


def main() -> None:
    if not SYNC_TOKEN:
        print("ERRORE: imposta la variabile d'ambiente SYNC_TOKEN.", file=sys.stderr)
        raise SystemExit(2)
    DATA_DIR.mkdir(parents=True, exist_ok=True)
    server = ThreadingHTTPServer((HOST, PORT), SyncHandler)
    print(f"Studio sync server in ascolto su http://{HOST}:{PORT} (dati: {DATA_DIR})", file=sys.stderr)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()


if __name__ == "__main__":
    main()
