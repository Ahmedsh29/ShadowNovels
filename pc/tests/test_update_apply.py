"""PC self-update tests: release-zip application must never write
outside the pc folder, and a bad entry aborts the whole apply."""

import os
import sys
import tempfile
import unittest
import zipfile
from pathlib import Path

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

import shadownovels as sn


def make_zip(entries: dict[str, bytes]) -> Path:
    fd, name = tempfile.mkstemp(suffix=".zip")
    os.close(fd)
    with zipfile.ZipFile(name, "w") as zf:
        for arc, data in entries.items():
            zf.writestr(arc, data)
    return Path(name)


class ApplyPcZipTest(unittest.TestCase):
    def setUp(self):
        self.root = Path(tempfile.mkdtemp()) / "pc"
        self.root.mkdir()

    def test_applies_nested_release_layout(self):
        z = make_zip({
            "shadownovels-pc-9.9.9/pc/shadownovels.py": b"new-server",
            "shadownovels-pc-9.9.9/pc/web/dist/index.html": b"<html>new</html>",
        })
        count = sn._apply_pc_zip(z, self.root)
        self.assertEqual(count, 2)
        self.assertEqual((self.root / "shadownovels.py").read_bytes(), b"new-server")
        self.assertEqual((self.root / "web/dist/index.html").read_bytes(), b"<html>new</html>")

    def test_applies_flat_layout_and_preserves_exec_bit(self):
        (self.root / "run.sh").write_bytes(b"old")
        (self.root / "run.sh").chmod(0o755)
        info = zipfile.ZipInfo("run.sh")
        info.external_attr = 0o755 << 16
        fd, name = tempfile.mkstemp(suffix=".zip")
        os.close(fd)
        with zipfile.ZipFile(name, "w") as zf:
            zf.writestr(info, b"new-script")
        sn._apply_pc_zip(Path(name), self.root)
        self.assertEqual((self.root / "run.sh").read_bytes(), b"new-script")
        self.assertTrue(os.access(self.root / "run.sh", os.X_OK))

    def test_traversal_entry_aborts_everything(self):
        z = make_zip({
            "shadownovels-pc-9.9.9/pc/shadownovels.py": b"new-server",
            "shadownovels-pc-9.9.9/pc/../../evil.txt": b"pwned",
        })
        with self.assertRaises(ValueError):
            sn._apply_pc_zip(z, self.root)
        self.assertFalse((self.root / "shadownovels.py").exists())
        self.assertFalse((self.root.parent / "evil.txt").exists())

    def test_absolute_entry_stays_inside_root(self):
        z = make_zip({"/etc/shadownovels-evil": b"x"})
        count = sn._apply_pc_zip(z, self.root)
        self.assertEqual(count, 1)
        self.assertTrue((self.root / "etc/shadownovels-evil").exists())


class RestartSelfTest(unittest.TestCase):
    def test_restart_self_execs_same_argv(self):
        # Regression: os.execv takes (path, argv) — a 3rd env arg raised
        # TypeError in the timer thread and the restart never fired.
        from unittest.mock import patch

        with patch("os.execv") as mock_exec:
            sn._restart_self()
        mock_exec.assert_called_once_with(sys.executable, [sys.executable, *sys.argv])


class DownloadAndAssetTest(unittest.TestCase):
    def test_download_to_file_url(self):
        src = Path(tempfile.mkdtemp()) / "asset.zip"
        src.write_bytes(b"zip-bytes")
        dest = Path(tempfile.mkdtemp()) / "out.zip"
        n = sn._download_to(src.as_uri(), dest)
        self.assertEqual(n, len(b"zip-bytes"))
        self.assertEqual(dest.read_bytes(), b"zip-bytes")

    def test_release_pc_asset_picks_zip(self):
        rel = {"assets": [
            {"name": "ShadowNovels-1.apk", "browser_download_url": "https://x/apk"},
            {"name": "shadownovels-pc-1.zip", "browser_download_url": "https://x/zip", "size": 42},
        ]}
        asset = sn._release_pc_asset(rel)
        self.assertEqual(asset["url"], "https://x/zip")
        self.assertEqual(asset["size"], 42)
        self.assertIsNone(sn._release_pc_asset({"assets": []}))


if __name__ == "__main__":
    unittest.main()
