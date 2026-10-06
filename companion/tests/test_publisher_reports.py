import sqlite3
import sys
import tempfile
import time
import threading
import urllib.request
import json
import unittest
from pathlib import Path
from contextlib import closing

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from publisher_reports import ReportStore, make_server


class ReportStoreTest(unittest.TestCase):
    def setUp(self):
        self.directory = tempfile.TemporaryDirectory()
        self.path = Path(self.directory.name) / "reports.sqlite"
        self.store = ReportStore(self.path)

    def tearDown(self):
        self.directory.cleanup()

    def test_accepts_only_explicit_fields_and_returns_receipt(self):
        receipt = self.store.accept({"message": "Ответ", "reason": "Причина", "app_version": "0.2.0"})
        self.assertTrue(receipt)
        with closing(sqlite3.connect(self.path)) as connection, connection:
            row = connection.execute("SELECT receipt, message, reason, app_version FROM reports").fetchone()
        self.assertEqual((receipt, "Ответ", "Причина", "0.2.0"), row)

    def test_rejects_extra_sensitive_fields_and_bad_shapes(self):
        for payload in ({"message": "Ответ", "reason": "Причина", "app_version": "0.2.0", "token": "secret"}, [], {"message": "Ответ", "reason": "", "app_version": "0.2.0"}, {"message": "x" * 16001, "reason": "Причина", "app_version": "0.2.0"}):
            with self.assertRaises(ValueError):
                self.store.accept(payload)

    def test_expires_old_reports(self):
        with closing(sqlite3.connect(self.path)) as connection, connection:
            connection.execute("INSERT INTO reports VALUES (?, ?, ?, ?, ?)", ("old", int(time.time()) - 31 * 86400, "Ответ", "Причина", "0.2.0"))
        self.store.accept({"message": "Новый ответ", "reason": "Причина", "app_version": "0.2.0"})
        with closing(sqlite3.connect(self.path)) as connection, connection:
            self.assertEqual(0, connection.execute("SELECT COUNT(*) FROM reports WHERE receipt = 'old'").fetchone()[0])

    def test_http_returns_receipt_and_rejects_secret_fields(self):
        server = make_server(("127.0.0.1", 0), self.store)
        thread = threading.Thread(target=server.serve_forever, daemon=True)
        thread.start()
        try:
            payload = {"message": "Ответ", "reason": "Причина", "app_version": "0.2.0"}
            address = f"http://127.0.0.1:{server.server_port}/v1/reports"
            request = urllib.request.Request(address, json.dumps(payload).encode(), {"Content-Type": "application/json"})
            with urllib.request.urlopen(request) as response:
                self.assertEqual(201, response.status)
                self.assertTrue(json.loads(response.read())["receipt"])
            payload["token"] = "secret"
            request = urllib.request.Request(address, json.dumps(payload).encode(), {"Content-Type": "application/json"})
            with self.assertRaises(urllib.error.HTTPError) as failure:
                urllib.request.urlopen(request)
            self.assertEqual(400, failure.exception.code)
            failure.exception.close()
        finally:
            server.shutdown()
            server.server_close()
            thread.join()
