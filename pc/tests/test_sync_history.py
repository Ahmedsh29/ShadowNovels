"""Sync-history tests (spec #49 / backlog #15).

Losing records are archived: previous record when a push wins, the losing
push itself when the stale guard or an older timestamp wins. History is
capped per book and restorable by recordedAt.
"""

import os
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

from syncstore import (
    HISTORY_CAP, append_history, find_history_record, load_history, merge_progress,
)

T = 1_797_009_000_000


def book(**kw):
    rec = {"id": "b1", "name": "Book", "percent": 0.5, "device": "phone", "updatedAt": T}
    rec.update(kw)
    return {"books": {"b1": rec}}


class MergeHistorySinkTest(unittest.TestCase):
    def test_winning_push_records_previous(self):
        sunk = []
        cur = book()
        inc = book(percent=0.6, updatedAt=T + 1000)
        merge_progress(cur, inc, history_sink=lambda b, r: sunk.append((b, r)))
        self.assertEqual(len(sunk), 1)
        self.assertEqual(sunk[0][0], "b1")
        self.assertEqual(sunk[0][1]["percent"], 0.5)

    def test_stale_loser_is_recorded(self):
        sunk = []
        cur = book(percent=0.6, device="phone", updatedAt=T)
        inc = book(percent=0.5, device="pc", updatedAt=T + 5000)
        merge_progress(cur, inc, history_sink=lambda b, r: sunk.append((b, r)))
        self.assertEqual(sunk[0][1]["device"], "pc")
        self.assertEqual(sunk[0][1]["percent"], 0.5)

    def test_first_record_has_no_loser(self):
        sunk = []
        merge_progress({"books": {}}, book(), history_sink=lambda b, r: sunk.append((b, r)))
        self.assertEqual(sunk, [])

    def test_no_sink_still_merges(self):
        cur = book()
        merge_progress(cur, book(percent=0.9, updatedAt=T + 1))
        self.assertEqual(cur["books"]["b1"]["percent"], 0.9)


class HistoryStoreTest(unittest.TestCase):
    def setUp(self):
        self.lib = Path(tempfile.mkdtemp())

    def test_append_load_newest_first(self):
        append_history(self.lib, [("b1", {"id": "b1", "percent": 0.1})])
        append_history(self.lib, [("b1", {"id": "b1", "percent": 0.2})])
        entries = load_history(self.lib, "b1")
        self.assertEqual([e["record"]["percent"] for e in entries], [0.2, 0.1])

    def test_cap_drops_oldest(self):
        items = [("b1", {"id": "b1", "percent": i / 1000}) for i in range(HISTORY_CAP + 5)]
        append_history(self.lib, items)
        entries = load_history(self.lib, "b1")
        self.assertEqual(len(entries), HISTORY_CAP)
        self.assertEqual(entries[0]["record"]["percent"], (HISTORY_CAP + 4) / 1000)

    def test_find_by_recorded_at(self):
        append_history(self.lib, [("b1", {"id": "b1", "percent": 0.3})])
        entries = load_history(self.lib, "b1")
        found = find_history_record(self.lib, "b1", entries[0]["recordedAt"])
        self.assertEqual(found["percent"], 0.3)
        self.assertIsNone(find_history_record(self.lib, "b1", entries[0]["recordedAt"] + 1))
        self.assertIsNone(find_history_record(self.lib, "nope", entries[0]["recordedAt"]))

    def test_unknown_book_empty(self):
        self.assertEqual(load_history(self.lib, "ghost"), [])


if __name__ == "__main__":
    unittest.main()
