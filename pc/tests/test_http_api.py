"""HTTP-level PC API tests (spec #44 / backlog #6).

Runs the real Handler against a temp library on an ephemeral loopback port
(loopback is token-trusted, matching operator use): upload + dedupe,
progress restore (payload + by backup), delete cascade, fonts, hidden-dir
listing, and the history endpoints. Live-server verification of the auth
matrix itself lives in test_pairing_token.py (helpers) + PR evidence.
"""

import http.client
import json
import os
import sys
import tempfile
import threading
import time
import unittest
from http.server import ThreadingHTTPServer
from unittest.mock import patch
from pathlib import Path

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

import shadownovels
from shadownovels import Handler, list_books
from syncstore import load_bookmarks, load_history, load_progress


class HttpApiTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.lib = Path(tempfile.mkdtemp())
        (cls.lib / "Book A.epub").write_bytes(b"epub-bytes-a")
        (cls.lib / "Book B.epub").write_bytes(b"epub-bytes-b")
        Handler.library = cls.lib
        Handler.token = "test-token"
        cls.server = ThreadingHTTPServer(("127.0.0.1", 0), Handler)
        cls.port = cls.server.server_address[1]
        cls.thread = threading.Thread(target=cls.server.serve_forever, daemon=True)
        cls.thread.start()

    @classmethod
    def tearDownClass(cls):
        cls.server.shutdown()
        cls.server.server_close()

    def req(self, method, path, body=None, raw=None):
        conn = http.client.HTTPConnection("127.0.0.1", self.port, timeout=10)
        headers = {"Content-Type": "application/json"} if body is not None else {}
        payload = json.dumps(body) if body is not None else raw
        conn.request(method, path, body=payload, headers=headers)
        resp = conn.getresponse()
        data = resp.read()
        conn.close()
        try:
            parsed = json.loads(data) if data else {}
        except Exception:
            parsed = {}
        return resp.status, parsed

    def upload(self, name, data):
        return self.req("POST", f"/api/upload?name={name}", raw=data)

    # --- upload ---

    def test_upload_then_list(self):
        status, body = self.upload("Book%20D.epub", b"epub-bytes-d")
        self.assertEqual(status, 200)
        self.assertTrue((self.lib / "Book D.epub").exists())
        names = [b["name"] for b in list_books(self.lib)]
        self.assertIn("Book D.epub", names)

    def test_upload_duplicate_content_is_deduped(self):
        status, body = self.upload("Different%20Name.epub", b"epub-bytes-a")
        self.assertEqual(status, 200)
        self.assertTrue(body.get("duplicate"))
        self.assertFalse((self.lib / "Different Name.epub").exists())

    def test_upload_rejects_non_epub_and_empty(self):
        status, _ = self.upload("notes.txt", b"text")
        self.assertEqual(status, 400)
        status, _ = self.upload("Empty.epub", b"")
        self.assertEqual(status, 400)

    # --- progress restore ---

    def test_restore_payload_replaces_and_records_displaced(self):
        self.upload("Book%20B.epub", b"epub-bytes-b")
        bid = [b["id"] for b in list_books(self.lib) if b["name"] == "Book B.epub"][0]
        self.req("POST", "/api/progress", {"book": {"id": bid, "name": "Book B", "percent": 0.5, "chapterIndex": 5, "device": "phone", "updatedAt": 1000}})
        status, _ = self.req("POST", "/api/progress/restore", {"books": {bid: {"id": bid, "name": "Book B", "percent": 0.1, "chapterIndex": 1}}})
        self.assertEqual(status, 200)
        prog = load_progress(self.lib)
        self.assertEqual(prog["books"][bid]["percent"], 0.1)
        hist = load_history(self.lib, bid)
        self.assertTrue(any(e["record"].get("percent") == 0.5 for e in hist))

    def test_restore_by_backup_name(self):
        bid = [b["id"] for b in list_books(self.lib) if b["name"] == "Book B.epub"][0]
        self.req("POST", "/api/progress", {"book": {"id": bid, "name": "Book B", "percent": 0.9, "chapterIndex": 9, "device": "phone", "updatedAt": 2000}})
        self.req("POST", "/api/progress", {"book": {"id": bid, "name": "Book B", "percent": 0.95, "chapterIndex": 10, "device": "phone", "updatedAt": 3000}})
        status, body = self.req("GET", "/api/progress/backups")
        self.assertEqual(status, 200)
        self.assertTrue(body["backups"])
        # Newest snapshot = store state before the 0.95 push (percent 0.9).
        newest = body["backups"][0]["name"]
        status, _ = self.req("POST", "/api/progress/restore", {"backup": newest})
        self.assertEqual(status, 200)
        # Republishing stamps device=pc with a fresh timestamp.
        rec = load_progress(self.lib)["books"][bid]
        self.assertEqual(rec["percent"], 0.9)
        self.assertEqual(rec["device"], "pc")
        self.assertGreater(rec["updatedAt"], 3000)

    def test_restore_unknown_backup_404(self):
        status, _ = self.req("POST", "/api/progress/restore", {"backup": "progress-19990101-000000-000.json"})
        self.assertEqual(status, 404)

    # --- legacy slug ids (spec #43 closure audit) ---

    def test_legacy_slug_progress_push_lands_on_hash_record(self):
        # A pre-hash client pushes progress under the legacy filename slug;
        # the server must canonicalize it onto the content-hash record and
        # never mint a slug-keyed record alongside it.
        entry = [b for b in list_books(self.lib) if b["name"] == "Book A.epub"][0]
        bid = entry["id"]
        slug = shadownovels._book_slug("Book A.epub")
        self.assertEqual(slug, "book-a")
        self.assertEqual(shadownovels._aliases.get(slug), bid)
        now = int(time.time() * 1000)
        status, _ = self.req("POST", "/api/progress", {"book": {"id": slug, "name": "Book A", "percent": 0.5, "chapterIndex": 5, "device": "phone", "updatedAt": now}})
        self.assertEqual(status, 200)
        prog = load_progress(self.lib)["books"]
        self.assertNotIn(slug, prog)
        self.assertEqual(prog[bid]["id"], bid)
        self.assertEqual(prog[bid]["percent"], 0.5)
        # A later hash-id push merges into the same single record.
        status, _ = self.req("POST", "/api/progress", {"book": {"id": bid, "name": "Book A", "percent": 0.9, "chapterIndex": 9, "device": "phone", "updatedAt": now + 1000}})
        self.assertEqual(status, 200)
        prog = load_progress(self.lib)["books"]
        self.assertNotIn(slug, prog)
        self.assertEqual(prog[bid]["percent"], 0.9)

    def test_renamed_file_legacy_slug_push_still_resolves(self):
        # File renamed after its slug was registered (the persisted-alias
        # case): same bytes -> same hash id, and a push under the OLD slug
        # still lands on that record instead of minting a divergent one.
        self.upload("Legacy%20Name.epub", b"epub-bytes-legacy")
        entry = [b for b in list_books(self.lib) if b["name"] == "Legacy Name.epub"][0]
        bid = entry["id"]
        old_slug = shadownovels._book_slug("Legacy Name.epub")
        self.assertEqual(shadownovels._aliases.get(old_slug), bid)
        renamed = self.lib / "Renamed Display.epub"
        (self.lib / "Legacy Name.epub").rename(renamed)
        try:
            entry2 = [b for b in list_books(self.lib) if b["name"] == "Renamed Display.epub"][0]
            self.assertEqual(entry2["id"], bid)
            status, _ = self.req("POST", "/api/progress", {"book": {"id": old_slug, "name": "Renamed Display", "percent": 0.7, "chapterIndex": 7, "device": "phone", "updatedAt": int(time.time() * 1000)}})
            self.assertEqual(status, 200)
            prog = load_progress(self.lib)["books"]
            self.assertNotIn(old_slug, prog)
            self.assertEqual(prog[bid]["id"], bid)
            self.assertEqual(prog[bid]["percent"], 0.7)
        finally:
            renamed.unlink(missing_ok=True)

    # --- history endpoints ---

    def test_history_endpoints_roundtrip(self):
        bid = [b["id"] for b in list_books(self.lib) if b["name"] == "Book A.epub"][0]
        self.req("POST", "/api/progress", {"book": {"id": bid, "name": "Book A", "percent": 0.2, "chapterIndex": 2, "device": "phone", "updatedAt": 3000}})
        self.req("POST", "/api/progress", {"book": {"id": bid, "name": "Book A", "percent": 0.3, "chapterIndex": 3, "device": "pc", "updatedAt": 4000}})
        status, body = self.req("GET", f"/api/progress/history?book={bid}")
        self.assertEqual(status, 200)
        self.assertTrue(body["entries"])
        ts = body["entries"][0]["recordedAt"]
        status, body = self.req("POST", "/api/progress/history/restore", {"book": bid, "recordedAt": ts})
        self.assertEqual(status, 200)
        self.assertEqual(body["books"][bid]["percent"], 0.2)
        status, _ = self.req("POST", "/api/progress/history/restore", {"book": bid, "recordedAt": 999999})
        self.assertEqual(status, 404)

    # --- delete cascade ---

    def test_delete_cascades_progress_and_bookmarks(self):
        self.upload("Book%20C.epub", b"epub-bytes-c")
        bid = [b["id"] for b in list_books(self.lib) if b["name"] == "Book C.epub"][0]
        self.req("POST", "/api/progress", {"book": {"id": bid, "name": "Book C", "percent": 0.4, "device": "phone", "updatedAt": 5000}})
        self.req("POST", "/api/bookmarks", {"bookmarks": [{"id": bid, "name": "Book C", "bookmarkType": 1, "updatedAt": 5000, "device": "phone"}]})
        self.assertIn(bid, load_progress(self.lib)["books"])
        self.assertIn(bid, load_bookmarks(self.lib)["books"])
        status, body = self.req("DELETE", "/api/book?name=Book%20C.epub")
        self.assertEqual(status, 200)
        self.assertFalse((self.lib / "Book C.epub").exists())
        self.assertNotIn(bid, load_progress(self.lib)["books"])
        self.assertNotIn(bid, load_bookmarks(self.lib)["books"])

    # --- fonts ---

    def test_fonts_upload_and_list(self):
        status, _ = self.req("POST", "/api/fonts?name=TestFont.ttf", raw=b"font-bytes")
        self.assertEqual(status, 200)
        status, body = self.req("GET", "/api/fonts")
        self.assertEqual(status, 200)
        self.assertIn("TestFont.ttf", body["fonts"])
        status, _ = self.req("POST", "/api/fonts?name=evil.exe", raw=b"x")
        self.assertEqual(status, 400)
        status, _ = self.req("POST", "/api/fonts?name=../escape.ttf", raw=b"x")
        self.assertEqual(status, 400)

    # --- stats snapshot (spec #110) ---

    def test_stats_roundtrip(self):
        status, body = self.req("GET", "/api/stats")
        self.assertEqual(status, 200)
        self.assertEqual(body["stats"], {})
        status, _ = self.req("POST", "/api/stats", {"totalMs": 12345, "totalChapters": 7})
        self.assertEqual(status, 200)
        status, body = self.req("GET", "/api/stats")
        self.assertEqual(body["stats"]["totalMs"], 12345)
        self.assertEqual(body["stats"]["totalChapters"], 7)

    def test_stats_rejects_non_object(self):
        status, _ = self.req("POST", "/api/stats", ["not", "a", "dict"])
        self.assertEqual(status, 400)

    # --- neural TTS (edge-tts proxy) ---

    def test_tts_status_shape(self):
        status, body = self.req("GET", "/api/tts/status")
        self.assertEqual(status, 200)
        self.assertIn("available", body)
        self.assertIn("en-US-AriaNeural", body["voices"])

    def test_tts_synthesize_validation(self):
        status, _ = self.req("POST", "/api/tts/synthesize", {"text": "hello", "voice": "bogus-Voice"})
        self.assertEqual(status, 400)
        status, _ = self.req("POST", "/api/tts/synthesize", {"text": "x" * 2001})
        self.assertEqual(status, 400)
        status, _ = self.req("POST", "/api/tts/synthesize", {"text": "  "})
        self.assertEqual(status, 400)

    def test_tts_synthesize_unavailable_without_binary(self):
        with patch.object(shadownovels, "_edge_tts_bin", return_value=None):
            status, body = self.req("POST", "/api/tts/synthesize", {"text": "hello"})
            self.assertEqual(status, 503)
            self.assertIn("edge-tts", body["error"])

    # --- update check ---

    def _fake_github_response(self, payload):
        class Resp:
            def __enter__(self):
                return self

            def __exit__(self, *args):
                return False

            def read(self):
                return json.dumps(payload).encode()

        return Resp()

    def test_update_check_reports_newer_release(self):
        shadownovels._update_cache.update({"at": 0.0, "data": None})
        fake = self._fake_github_response({"tag_name": "v9.9.9", "html_url": "https://example.invalid/r"})
        with patch.object(shadownovels.urllib.request, "urlopen", return_value=fake):
            status, body = self.req("GET", "/api/update-check")
        self.assertEqual(status, 200)
        self.assertTrue(body["newer"])
        self.assertEqual(body["latest"], "v9.9.9")
        self.assertEqual(body["current"], shadownovels.CURRENT_VERSION)

    def test_update_check_equal_version_not_newer(self):
        shadownovels._update_cache.update({"at": 0.0, "data": None})
        tag = "v" + shadownovels.CURRENT_VERSION
        fake = self._fake_github_response({"tag_name": tag, "html_url": "https://example.invalid/r"})
        with patch.object(shadownovels.urllib.request, "urlopen", return_value=fake):
            status, body = self.req("GET", "/api/update-check")
        self.assertEqual(status, 200)
        self.assertFalse(body["newer"])

    def test_books_include_chapters_field(self):
        status, body = self.req("GET", "/api/books")
        self.assertEqual(status, 200)
        self.assertTrue(body["books"])
        for b in body["books"]:
            self.assertIn("chapters", b)

    # --- listing filters ---

    def test_hidden_dir_and_volumes_not_listed(self):
        hidden = self.lib / ".hidden"
        hidden.mkdir(exist_ok=True)
        (hidden / "Secret.epub").write_bytes(b"secret")
        names = [b["name"] for b in list_books(self.lib)]
        self.assertFalse(any("Secret" in n for n in names))


if __name__ == "__main__":
    unittest.main()
