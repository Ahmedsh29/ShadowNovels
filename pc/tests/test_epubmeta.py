"""EPUB metadata extraction tests (spec #110 chapters count).

book_meta must report the OPF spine itemref count (the PC "Longest"
shelf sort), and degrade to 0 for non-EPUB/corrupt inputs.
"""

import os
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

from epubmeta import book_meta, invalidate_epub_cache

CONTAINER = """<?xml version="1.0"?>
<container xmlns="urn:oasis:names:tc:opendocument:xmlns:container" version="1.0">
  <rootfiles>
    <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
  </rootfiles>
</container>
"""

OPF = """<?xml version="1.0"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:title>Spine Book</dc:title>
    <dc:creator>An Author</dc:creator>
  </metadata>
  <manifest>
    <item id="c1" href="c1.xhtml" media-type="application/xhtml+xml"/>
    <item id="c2" href="c2.xhtml" media-type="application/xhtml+xml"/>
    <item id="c3" href="c3.xhtml" media-type="application/xhtml+xml"/>
    <item id="ncx" href="toc.ncx" media-type="application/x-dtbncx+xml"/>
  </manifest>
  <spine toc="ncx">
    <itemref idref="c1"/>
    <itemref idref="c2"/>
    <itemref idref="c3"/>
  </spine>
</package>
"""


def _write_epub(path: Path, opf: str = OPF) -> None:
    with zipfile.ZipFile(path, "w") as zf:
        zf.writestr("mimetype", "application/epub+zip")
        zf.writestr("META-INF/container.xml", CONTAINER)
        zf.writestr("OEBPS/content.opf", opf)


class EpubMetaTest(unittest.TestCase):
    def setUp(self):
        self.dir = Path(tempfile.mkdtemp())

    def test_title_author_and_spine_chapter_count(self):
        p = self.dir / "book.epub"
        _write_epub(p)
        meta = book_meta(p)
        self.assertEqual(meta["title"], "Spine Book")
        self.assertEqual(meta["author"], "An Author")
        self.assertEqual(meta["chapters"], 3)

    def test_non_epub_bytes_report_zero_chapters(self):
        p = self.dir / "fake.epub"
        p.write_bytes(b"not a zip at all")
        meta = book_meta(p)
        self.assertEqual(meta["chapters"], 0)
        self.assertEqual(meta["title"], "")

    def test_cache_invalidation_sees_new_spine(self):
        p = self.dir / "book.epub"
        _write_epub(p)
        self.assertEqual(book_meta(p)["chapters"], 3)
        opf2 = OPF.replace('<itemref idref="c3"/>', "")
        _write_epub(p, opf2)
        invalidate_epub_cache(p)
        self.assertEqual(book_meta(p)["chapters"], 2)


if __name__ == "__main__":
    unittest.main()
