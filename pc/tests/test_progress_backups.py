"""Integration tests for progress backup listing and restore-by-name.

Spawns the PC companion against a temporary library and exercises the
backups endpoints over HTTP. Run: python3 pc/tests/test_progress_backups.py
"""

import json
import socket
import subprocess
import sys
import tempfile
import time
import unittest
import urllib.error
import urllib.request
from pathlib import Path

PC_DIR = Path(__file__).resolve().parents[1]
SERVER = PC_DIR / "shadownovels.py"


def free_port() -> int:
    with socket.socket() as s:
        s.bind(("127.0.0.1", 0))
        return s.getsockname()[1]


class ProgressBackupsTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.tmp = tempfile.TemporaryDirectory()
        cls.port = free_port()
        cls.base = f"http://127.0.0.1:{cls.port}"
        cls.proc = subprocess.Popen(
            [sys.executable, str(SERVER), "--library", cls.tmp.name, "--port", str(cls.port)],
            cwd=PC_DIR,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )
        deadline = time.time() + 15
        while time.time() < deadline:
            try:
                cls.get("/api/info")
                return
            except Exception:
                time.sleep(0.1)
        raise RuntimeError("server did not start")

    @classmethod
    def tearDownClass(cls):
        cls.proc.terminate()
        cls.proc.wait(timeout=5)
        cls.tmp.cleanup()

    @classmethod
    def get(cls, path):
        with urllib.request.urlopen(cls.base + path, timeout=5) as r:
            return json.loads(r.read().decode())

    @classmethod
    def post(cls, path, payload):
        req = urllib.request.Request(
            cls.base + path,
            data=json.dumps(payload).encode(),
            headers={"Content-Type": "application/json"},
            method="POST",
        )
        try:
            with urllib.request.urlopen(req, timeout=5) as r:
                return r.status, json.loads(r.read().decode())
        except urllib.error.HTTPError as e:
            return e.code, json.loads(e.read().decode())

    @staticmethod
    def book(percent, updated_at):
        return {
            "id": "demo-book",
            "name": "Demo Book.epub",
            "percent": percent,
            "updatedAt": updated_at,
            "device": "pc",
        }

    def test_list_and_restore_roundtrip(self):
        self.assertEqual(self.get("/api/progress/backups"), {"backups": []})

        status, _ = self.post("/api/progress", {"book": self.book(0.1, 1000)})
        self.assertEqual(status, 200)
        status, _ = self.post("/api/progress", {"book": self.book(0.2, 2000)})
        self.assertEqual(status, 200)

        backups = self.get("/api/progress/backups")["backups"]
        self.assertEqual(len(backups), 1)
        first = backups[0]
        self.assertEqual(first["bookCount"], 1)
        self.assertGreater(first["savedAt"], 0)

        latest = self.get("/api/progress/backup/latest")
        self.assertEqual(latest["books"]["demo-book"]["percent"], 0.1)

        status, restored = self.post("/api/progress/restore", {"backup": first["name"]})
        self.assertEqual(status, 200)
        self.assertEqual(restored["books"]["demo-book"]["percent"], 0.1)
        # Restore republishes records as fresh PC-authored state so clients adopt it.
        self.assertEqual(restored["books"]["demo-book"]["device"], "pc")
        self.assertGreater(restored["books"]["demo-book"]["updatedAt"], 2000)

        # Restoring snapshots the pre-restore state first (rollback possible).
        after = self.get("/api/progress/backups")["backups"]
        self.assertGreaterEqual(len(after), 2)
        self.assertNotEqual(after[0]["name"], first["name"])

        # Payload-form restore still works.
        status, payload = self.post(
            "/api/progress/restore",
            {"books": {"demo-book": self.book(0.3, 3000)}},
        )
        self.assertEqual(status, 200)
        self.assertEqual(payload["books"]["demo-book"]["percent"], 0.3)

    def test_restore_rejects_traversal_and_unknown(self):
        status, _ = self.post("/api/progress/restore", {"backup": "../progress.json"})
        self.assertEqual(status, 404)
        status, _ = self.post(
            "/api/progress/restore", {"backup": "progress-20200101-000000-000.json"}
        )
        self.assertEqual(status, 404)


if __name__ == "__main__":
    unittest.main()
