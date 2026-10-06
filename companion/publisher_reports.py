import argparse
import json
import sqlite3
import time
import uuid
import threading
from contextlib import closing
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path


class ReportStore:
    def __init__(self, path):
        self.path = str(path)
        with closing(sqlite3.connect(self.path)) as connection, connection:
            connection.execute("CREATE TABLE IF NOT EXISTS reports (receipt TEXT PRIMARY KEY, created INTEGER NOT NULL, message TEXT NOT NULL, reason TEXT NOT NULL, app_version TEXT NOT NULL)")

    def accept(self, payload):
        if not isinstance(payload, dict) or set(payload) != {"message", "reason", "app_version"}:
            raise ValueError("Invalid report fields")
        for field, limit in (("message", 16000), ("reason", 2000), ("app_version", 32)):
            value = payload[field]
            if not isinstance(value, str) or not value.strip() or len(value) > limit:
                raise ValueError("Invalid report value")
            value.encode("utf-8")
        receipt = uuid.uuid4().hex
        with closing(sqlite3.connect(self.path, timeout=10)) as connection, connection:
            connection.execute("DELETE FROM reports WHERE created < ?", (int(time.time()) - 30 * 86400,))
            connection.execute("INSERT INTO reports VALUES (?, ?, ?, ?, ?)", (receipt, int(time.time()), payload["message"], payload["reason"], payload["app_version"]))
        return receipt

    def prune(self):
        with closing(sqlite3.connect(self.path, timeout=10)) as connection, connection:
            connection.execute("DELETE FROM reports WHERE created < ?", (int(time.time()) - 30 * 86400,))

    def delete(self, receipt):
        with closing(sqlite3.connect(self.path)) as connection, connection:
            connection.execute("DELETE FROM reports WHERE receipt = ?", (receipt,))


def make_server(address, store):
    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *_):
            pass

        def respond(self, status, payload):
            body = json.dumps(payload, ensure_ascii=False).encode("utf-8")
            self.send_response(status)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            self.wfile.write(body)

        def do_POST(self):
            if self.path != "/v1/reports":
                self.respond(404, {"error": "Not found"})
                return
            try:
                self.connection.settimeout(10)
                length = int(self.headers.get("Content-Length", "0"))
                if length <= 0 or length > 96 * 1024 or self.headers.get("Content-Encoding") or self.headers.get("Transfer-Encoding"):
                    self.respond(413, {"error": "Invalid size or encoding"})
                    return
                if self.headers.get("Content-Type", "").split(";")[0].strip() != "application/json":
                    self.respond(415, {"error": "JSON required"})
                    return
                raw = self.rfile.read(length)
                if len(raw) != length:
                    raise ValueError("Incomplete request")
                receipt = store.accept(json.loads(raw.decode("utf-8")))
                self.respond(201, {"receipt": receipt})
            except (ValueError, UnicodeError):
                self.respond(400, {"error": "Invalid report"})
            except (OSError, sqlite3.Error):
                self.respond(503, {"error": "Temporarily unavailable"})

    return ThreadingHTTPServer(address, Handler)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--database", required=True)
    parser.add_argument("--host", default="127.0.0.1")
    parser.add_argument("--port", type=int, default=8091)
    parser.add_argument("--delete-receipt")
    args = parser.parse_args()
    path = Path(args.database).resolve()
    path.parent.mkdir(parents=True, exist_ok=True)
    store = ReportStore(path)
    path.chmod(0o600)
    store.prune()
    if args.delete_receipt:
        store.delete(args.delete_receipt)
        return
    stop = threading.Event()
    def expire():
        while not stop.wait(3600):
            store.prune()
    threading.Thread(target=expire, daemon=True).start()
    server = make_server((args.host, args.port), store)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        stop.set()
        server.server_close()


if __name__ == "__main__":
    main()
