"""Content-hash Book ID tests (spec #33, ticket #34).

Identity must follow file content, not names:
- same bytes under a new name/path -> same id
- different bytes, same basename -> different ids
- legacy slug keys migrate to hash keys; duplicate legacy records for one
  book (BEMS: filename-slug 0% + title-slug 21%) merge to the real record
- unmatched legacy keys are preserved, not dropped
"""

import os
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

from shadownovels import _book_hash_id, _book_slug, _hash_cache_clear
from syncstore import (
    canonical_id, load_aliases, rekey_bookmarks, rekey_highlights,
    rekey_progress, resolve_book_id, save_aliases,
)

BEMS_FILE_SLUG = "pes-bems-eli5-guide"
BEMS_TITLE_SLUG = "building-energy-management-explained-simply"


class HashIdTest(unittest.TestCase):
    def setUp(self):
        _hash_cache_clear()
        self.dir = Path(tempfile.mkdtemp())

    def _write(self, rel: str, data: bytes) -> Path:
        p = self.dir / rel
        p.parent.mkdir(parents=True, exist_ok=True)
        p.write_bytes(data)
        return p

    def test_same_bytes_same_id_across_rename_and_folder(self):
        a = self._write("Old Name.epub", b"epub-bytes-one")
        b = self._write("series/Renamed Completely.epub", b"epub-bytes-one")
        self.assertEqual(_book_hash_id(a), _book_hash_id(b))

    def test_different_bytes_same_basename_different_id(self):
        a = self._write("Series A/book.epub", b"content-a")
        b = self._write("Series B/book.epub", b"content-b-differs")
        self.assertNotEqual(_book_hash_id(a), _book_hash_id(b))

    def test_id_format(self):
        p = self._write("x.epub", b"data")
        bid = _book_hash_id(p)
        self.assertTrue(bid.startswith("b_"))
        self.assertEqual(len(bid), 18)
        int(bid[2:], 16)  # hex

    def test_content_change_changes_id(self):
        p = self._write("x.epub", b"version-1")
        first = _book_hash_id(p)
        p.write_bytes(b"version-2-longer")
        self.assertNotEqual(first, _book_hash_id(p))

    def test_slug_unchanged_for_legacy_aliases(self):
        self.assertEqual(_book_slug("Shadow Slave.epub"), "shadow-slave")
        self.assertEqual(
            _book_slug("Building Energy Management, Explained Simply"),
            BEMS_TITLE_SLUG,
        )
        self.assertEqual(_book_slug("pes-bems-eli5-guide.epub"), BEMS_FILE_SLUG)


def _progress_rec(**kw):
    rec = {"id": "x", "name": "X"}
    rec.update(kw)
    return rec


class MigrationTest(unittest.TestCase):
    HASH = "b_0123456789abcdef"

    def test_progress_duplicates_merge_to_higher_percent(self):
        data = {"version": 1, "books": {
            BEMS_FILE_SLUG: _progress_rec(
                id=BEMS_FILE_SLUG, percent=0.0, chapterIndex=0, updatedAt=100),
            BEMS_TITLE_SLUG: _progress_rec(
                id=BEMS_TITLE_SLUG, percent=0.2143, chapterIndex=3, updatedAt=50),
        }}
        aliases = {BEMS_FILE_SLUG: self.HASH, BEMS_TITLE_SLUG: self.HASH}
        changed = rekey_progress(data, aliases)
        self.assertTrue(changed)
        self.assertEqual(list(data["books"].keys()), [self.HASH])
        rec = data["books"][self.HASH]
        self.assertEqual(rec["id"], self.HASH)
        self.assertEqual(rec["percent"], 0.2143)
        self.assertEqual(rec["chapterIndex"], 3)

    def test_progress_tie_percent_picks_newer(self):
        data = {"version": 1, "books": {
            "a-slug": _progress_rec(id="a-slug", percent=0.5, updatedAt=10, device="phone"),
            "b-slug": _progress_rec(id="b-slug", percent=0.5, updatedAt=20, device="pc"),
        }}
        rekey_progress(data, {"a-slug": self.HASH, "b-slug": self.HASH})
        self.assertEqual(data["books"][self.HASH]["device"], "pc")

    def test_unmatched_keys_preserved(self):
        data = {"version": 1, "books": {
            "orphan-book": _progress_rec(id="orphan-book", percent=0.3),
        }}
        changed = rekey_progress(data, {"shadow-slave": self.HASH})
        self.assertFalse(changed)
        self.assertIn("orphan-book", data["books"])

    def test_highlights_bookid_rewritten(self):
        data = {"version": 1, "highlights": {
            "h1": {"id": "h1", "bookId": "shadow-slave", "text": "t"},
            "h2": {"id": "h2", "bookId": "unknown-book", "text": "u"},
        }}
        changed = rekey_highlights(data, {"shadow-slave": self.HASH})
        self.assertTrue(changed)
        self.assertEqual(data["highlights"]["h1"]["bookId"], self.HASH)
        self.assertEqual(data["highlights"]["h2"]["bookId"], "unknown-book")

    def test_bookmarks_rekey_newer_wins(self):
        data = {"version": 1, "books": {
            "a-slug": {"id": "a-slug", "bookmarkType": 1, "updatedAt": 10},
            "b-slug": {"id": "b-slug", "bookmarkType": 2, "updatedAt": 20},
        }}
        rekey_bookmarks(data, {"a-slug": self.HASH, "b-slug": self.HASH})
        self.assertEqual(list(data["books"].keys()), [self.HASH])
        self.assertEqual(data["books"][self.HASH]["bookmarkType"], 2)

    def test_canonical_and_resolve(self):
        aliases = {"shadow-slave": self.HASH}
        self.assertEqual(canonical_id("shadow-slave", aliases), self.HASH)
        self.assertEqual(canonical_id(self.HASH, aliases), self.HASH)
        self.assertEqual(resolve_book_id("shadow-slave", aliases), self.HASH)
        self.assertEqual(resolve_book_id("nope", aliases), "nope")

    def test_aliases_roundtrip(self):
        lib = Path(tempfile.mkdtemp())
        save_aliases(lib, {"shadow-slave": self.HASH})
        self.assertEqual(load_aliases(lib), {"shadow-slave": self.HASH})
        self.assertEqual(load_aliases(lib / "empty"), {})


if __name__ == "__main__":
    unittest.main()
