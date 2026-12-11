"""OPDS feed tests (spec #50 / backlog #16)."""

import os
import sys
import unittest
import xml.etree.ElementTree as ET

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

from shadownovels import _opds_feed_xml, _opds_root_xml, _opds_search

ATOM = "{http://www.w3.org/2005/Atom}"

BOOKS = [
    {"name": "Shadow Slave.epub", "id": "b_32a33bb50bda70dc", "title": "Shadow Slave",
     "author": "Guiltythree", "mtimeMs": 1797000000000, "hasCover": True},
    {"name": "Series/Vol 02.epub", "id": "b_57b67e9b880cc7c6", "title": "Shadow Slave 02",
     "author": "Guiltythree", "mtimeMs": 1797000001000, "hasCover": False},
    {"name": "Notes.epub", "id": "b_aaaaaaaaaaaaaaaa", "title": None,
     "author": None, "mtimeMs": 0, "hasCover": False},
]


class OpdsFeedTest(unittest.TestCase):
    def test_feed_entries_and_links(self):
        xml = _opds_feed_xml("http://192.168.1.22:8765", "?token=TOK", BOOKS, "ShadowNovels")
        root = ET.fromstring(xml)
        entries = root.findall(f"{ATOM}entry")
        self.assertEqual(len(entries), 3)
        first = entries[0]
        self.assertEqual(first.findtext(f"{ATOM}title"), "Shadow Slave")
        self.assertIn("b_32a33bb50bda70dc", first.findtext(f"{ATOM}id"))
        hrefs = [l.get("href") for l in first.findall(f"{ATOM}link")]
        self.assertTrue(any("/api/book?name=Shadow%20Slave.epub?token=TOK" in h for h in hrefs))
        self.assertTrue(any("/api/cover?" in h for h in hrefs))
        # No-cover book has no thumbnail link.
        third_hrefs = [l.get("href") for l in entries[2].findall(f"{ATOM}link")]
        self.assertFalse(any("/api/cover" in h for h in third_hrefs))
        # Title falls back to filename stem.
        self.assertEqual(entries[2].findtext(f"{ATOM}title"), "Notes")

    def test_root_has_start_and_search_links(self):
        root = ET.fromstring(_opds_root_xml("http://h:8765", ""))
        rels = {l.get("rel") for l in root.findall(f"{ATOM}link")}
        self.assertEqual(rels, {"start", "search"})

    def test_search_filters(self):
        self.assertEqual(len(_opds_search(BOOKS, "shadow")), 2)
        self.assertEqual(len(_opds_search(BOOKS, "guiltythree")), 2)
        self.assertEqual(len(_opds_search(BOOKS, "notes")), 1)
        self.assertEqual(len(_opds_search(BOOKS, "")), 3)
        self.assertEqual(_opds_search(BOOKS, "zzz"), [])


if __name__ == "__main__":
    unittest.main()
