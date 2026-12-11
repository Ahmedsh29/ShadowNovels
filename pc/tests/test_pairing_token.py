"""Pairing-token tests (spec #39 ticket #40).

- token file: created 0600, reused across restarts, regenerated after delete
- bearer extraction + constant-time match semantics
- loopback peer detection (operator trust boundary)
"""

import os
import stat
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, os.path.join(os.path.dirname(__file__), ".."))

from syncstore import load_or_create_token, token_matches
from shadownovels import _extract_bearer, _is_loopback_addr


class TokenFileTest(unittest.TestCase):
    def setUp(self):
        self.lib = Path(tempfile.mkdtemp())

    def test_created_with_owner_only_perms(self):
        tok = load_or_create_token(self.lib)
        self.assertGreaterEqual(len(tok), 32)
        mode = stat.S_IMODE((self.lib / ".shadownovels" / "token").stat().st_mode)
        self.assertEqual(mode, 0o600)

    def test_reused_across_restarts(self):
        first = load_or_create_token(self.lib)
        self.assertEqual(first, load_or_create_token(self.lib))

    def test_regenerated_after_deletion(self):
        first = load_or_create_token(self.lib)
        (self.lib / ".shadownovels" / "token").unlink()
        self.assertNotEqual(first, load_or_create_token(self.lib))

    def test_matches(self):
        self.assertTrue(token_matches("abc", "abc"))
        self.assertFalse(token_matches("abc", "abd"))
        self.assertFalse(token_matches(None, "abc"))
        self.assertFalse(token_matches("", "abc"))
        self.assertFalse(token_matches("abc", ""))


class HeaderHelpersTest(unittest.TestCase):
    def test_extract_bearer(self):
        self.assertEqual(_extract_bearer("Bearer abc123"), "abc123")
        self.assertEqual(_extract_bearer("bearer abc123"), "abc123")
        self.assertEqual(_extract_bearer("Bearer  spaced  "), "spaced")
        self.assertIsNone(_extract_bearer("Basic abc"))
        self.assertIsNone(_extract_bearer(""))
        self.assertIsNone(_extract_bearer(None))

    def test_loopback_addr(self):
        self.assertTrue(_is_loopback_addr("127.0.0.1"))
        self.assertTrue(_is_loopback_addr("127.1.2.3"))
        self.assertTrue(_is_loopback_addr("::1"))
        self.assertFalse(_is_loopback_addr("192.168.1.22"))
        self.assertFalse(_is_loopback_addr("10.0.0.5"))
        self.assertFalse(_is_loopback_addr(""))


if __name__ == "__main__":
    unittest.main()
