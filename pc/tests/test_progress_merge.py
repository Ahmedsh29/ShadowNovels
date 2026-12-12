"""Regression tests for stale cross-device progress pushes.

Incident (2026-12-11): user read Shadow Slave Ch.417 -> Ch.420 on the
phone (record idx 423, device=phone). The PC web app then re-pushed its
stale Ch.417 position (idx 420) with a fresh timestamp, and the phone
adopted it on return — losing the newer position. A cross-device push
whose percent is BEHIND the stored record must not win shortly after
the stored record was written; genuine later rewinds (long after) do.
"""

import os
import sys
import unittest

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

from syncstore import merge_progress

T = 1_797_009_000_000  # arbitrary epoch-ms base
HOUR = 3_600_000


def book(**kw):
    rec = {"id": "shadow-slave", "name": "Shadow Slave"}
    rec.update(kw)
    return {"books": {"shadow-slave": rec}}


class MergeProgressTest(unittest.TestCase):
    def test_stale_pc_push_behind_phone_is_kept_out(self):
        cur = book(chapterIndex=423, percent=0.1184, device="phone", updatedAt=T)
        inc = book(chapterIndex=420, percent=0.1175, device="pc", updatedAt=T + 5_000)
        merged = merge_progress(cur, inc)
        rec = merged["books"]["shadow-slave"]
        self.assertEqual(rec["device"], "phone")
        self.assertEqual(rec["chapterIndex"], 423)

    def test_stale_phone_push_behind_pc_is_kept_out(self):
        cur = book(percent=0.1184, device="pc", updatedAt=T)
        inc = book(chapterIndex=420, percent=0.1175, device="phone", updatedAt=T + 5_000)
        merged = merge_progress(cur, inc)
        rec = merged["books"]["shadow-slave"]
        self.assertEqual(rec["device"], "pc")
        self.assertEqual(rec["percent"], 0.1184)

    def test_genuine_rewind_after_long_gap_wins(self):
        cur = book(chapterIndex=423, percent=0.1184, device="phone", updatedAt=T)
        inc = book(chapterIndex=420, percent=0.1175, device="pc", updatedAt=T + 2 * HOUR)
        merged = merge_progress(cur, inc)
        rec = merged["books"]["shadow-slave"]
        self.assertEqual(rec["device"], "pc")
        self.assertEqual(rec["chapterIndex"], 420)

    def test_cross_device_ahead_push_wins(self):
        cur = book(chapterIndex=420, percent=0.1175, device="phone", updatedAt=T)
        inc = book(chapterIndex=423, percent=0.1184, device="pc", updatedAt=T + 5_000)
        merged = merge_progress(cur, inc)
        rec = merged["books"]["shadow-slave"]
        self.assertEqual(rec["device"], "pc")
        self.assertEqual(rec["percent"], 0.1184)

    def test_same_position_repush_flips_device(self):
        cur = book(chapterIndex=423, percent=0.1184, device="phone", updatedAt=T)
        inc = book(chapterIndex=423, percent=0.1184, device="pc", updatedAt=T + 5_000)
        merged = merge_progress(cur, inc)
        self.assertEqual(merged["books"]["shadow-slave"]["device"], "pc")

    def test_chapter_change_drops_stale_cfi(self):
        # A CFI from the previous chapter must not survive a chapter move:
        # PC restore prefers CFI and would jump back to the old chapter.
        cur = book(chapterIndex=424, percent=0.1187, chapterHref="Text/0020_Chapter_421.xhtml", cfi="epubcfi(/6/850!/4/2/1:0)", device="pc", updatedAt=T)
        inc = book(chapterIndex=435, percent=0.1218, chapterHref="Text/0031_Chapter_432.xhtml", device="phone", updatedAt=T + 5000)
        merged = merge_progress(cur, inc)
        rec = merged["books"]["shadow-slave"]
        self.assertEqual(rec["chapterIndex"], 435)
        self.assertNotIn("cfi", rec)

    def test_same_chapter_keeps_cfi(self):
        cur = book(chapterIndex=424, percent=0.1187, chapterHref="Text/0020_Chapter_421.xhtml", cfi="epubcfi(/6/850!/4/2/1:0)", device="pc", updatedAt=T)
        inc = book(chapterIndex=424, percent=0.1188, chapterHref="Text/0020_Chapter_421.xhtml", device="pc", updatedAt=T + 5000)
        merged = merge_progress(cur, inc)
        self.assertEqual(merged["books"]["shadow-slave"].get("cfi"), "epubcfi(/6/850!/4/2/1:0)")

    def test_same_device_rewind_wins(self):
        cur = book(chapterIndex=423, percent=0.1184, device="phone", updatedAt=T)
        inc = book(chapterIndex=420, percent=0.1175, device="phone", updatedAt=T + 5_000)
        merged = merge_progress(cur, inc)
        self.assertEqual(merged["books"]["shadow-slave"]["chapterIndex"], 420)


if __name__ == "__main__":
    unittest.main()
