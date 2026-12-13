# Copyright (C) 2026 Ahmedsh29
#
# This file is part of ShadowNovels.
#
# ShadowNovels is free software: you can redistribute it and/or modify it
# under the terms of the GNU General Public License as published by the
# Free Software Foundation, version 3 of the License.
#
# ShadowNovels is distributed in the hope that it will be useful, but
# WITHOUT ANY WARRANTY; without even the implied warranty of
# MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
# General Public License for more details.
#
# You should have received a copy of the GNU General Public License
# along with ShadowNovels. If not, see <https://www.gnu.org/licenses/>.

"""Sidecar persistence for the ShadowNovels PC companion.

Deep module behind a small interface: load/save/merge for progress.json and
bookmarks.json, plus timestamped progress snapshots. The HTTP handler only
sees payloads; file layout, atomic writes, and backup rotation stay inside.

Files live under <library>/.shadownovels/: progress.json, bookmarks.json,
and backups/progress-<timestamp>.json snapshots (newest 20 kept).
"""
import hmac
import json
import os
import re
import secrets
import time
from pathlib import Path

PROGRESS_DIR = ".shadownovels"
PROGRESS_FILE = "progress.json"
BOOKMARKS_FILE = "bookmarks.json"
HIGHLIGHTS_FILE = "highlights.json"
STATS_FILE = "stats.json"
ALIASES_FILE = "aliases.json"
TOKEN_FILE = "token"
HISTORY_FILE = "history.json"
HISTORY_CAP = 200
BACKUP_DIR = "backups"
BACKUP_KEEP = 20
FONTS_DIR = "fonts"
FONT_TYPES = {
    ".ttf": "font/ttf",
    ".otf": "font/otf",
    ".woff": "font/woff",
    ".woff2": "font/woff2",
}
FONT_MAX_BYTES = 20 * 1024 * 1024


def now_ms() -> int:
    return int(time.time() * 1000)


def _progress_path(library: Path) -> Path:
    return library / PROGRESS_DIR / PROGRESS_FILE


def load_progress(library: Path) -> dict:
    path = _progress_path(library)
    if not path.exists():
        return {"version": 1, "books": {}}
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except Exception:
        return {"version": 1, "books": {}}
    if not isinstance(data, dict):
        return {"version": 1, "books": {}}
    data.setdefault("version", 1)
    data.setdefault("books", {})
    if not isinstance(data["books"], dict):
        data["books"] = {}
    return data


def _snapshot_progress(library: Path) -> None:
    path = _progress_path(library)
    if not path.exists():
        return
    try:
        backups = path.parent / BACKUP_DIR
        backups.mkdir(parents=True, exist_ok=True)
        stamp = time.strftime("%Y%m%d-%H%M%S", time.localtime()) + f"-{now_ms() % 1000:03d}"
        dest = backups / f"progress-{stamp}.json"
        dest.write_bytes(path.read_bytes())
        files = sorted(backups.glob("progress-*.json"))
        for old in files[:-BACKUP_KEEP]:
            old.unlink(missing_ok=True)
    except Exception:
        pass


def _save_sidecar(path: Path, data: dict) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    tmp = path.with_suffix(".tmp")
    tmp.write_text(json.dumps(data, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    tmp.replace(path)


def save_progress(library: Path, data: dict) -> None:
    _snapshot_progress(library)
    _save_sidecar(_progress_path(library), data)


_BACKUP_NAME_RE = re.compile(r"progress-\d{8}-\d{6}-\d{3}\.json")


def _read_books(path: Path) -> dict | None:
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except Exception:
        return None
    if not isinstance(data, dict) or not isinstance(data.get("books"), dict):
        return None
    return {str(k): v for k, v in data["books"].items() if isinstance(v, dict)}


def list_progress_backups(library: Path) -> list[dict]:
    backups = library / PROGRESS_DIR / BACKUP_DIR
    if not backups.exists():
        return []
    out = []
    for path in sorted(backups.glob("progress-*.json"), reverse=True):
        stamp = path.stem.removeprefix("progress-").rsplit("-", 1)[0]
        try:
            saved_ms = int(time.mktime(time.strptime(stamp, "%Y%m%d-%H%M%S")) * 1000)
        except Exception:
            saved_ms = 0
        out.append({"name": path.name, "savedAt": saved_ms, "bookCount": len(_read_books(path) or {})})
    return out


def load_named_backup(library: Path, name: str) -> dict | None:
    if not isinstance(name, str) or _BACKUP_NAME_RE.fullmatch(name) is None:
        return None
    path = library / PROGRESS_DIR / BACKUP_DIR / name
    if not path.exists():
        return None
    clean = _read_books(path)
    if clean is None:
        return None
    return {"version": 1, "books": clean}


def _load_sidecar(library: Path, filename: str) -> dict:
    path = library / PROGRESS_DIR / filename
    if not path.exists():
        return {"version": 1, "books": {}}
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except Exception:
        return {"version": 1, "books": {}}
    if not isinstance(data, dict):
        return {"version": 1, "books": {}}
    data.setdefault("version", 1)
    data.setdefault("books", {})
    if not isinstance(data["books"], dict):
        data["books"] = {}
    return data


def load_bookmarks(library: Path) -> dict:
    return _load_sidecar(library, BOOKMARKS_FILE)


def save_bookmarks(library: Path, data: dict) -> None:
    _save_sidecar(library / PROGRESS_DIR / BOOKMARKS_FILE, data)


def load_stats(library: Path) -> dict:
    """Phone reading-stats snapshot (spec #110): flat dict, {} when absent."""
    path = library / PROGRESS_DIR / STATS_FILE
    if not path.exists():
        return {}
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except Exception:
        return {}
    return data if isinstance(data, dict) else {}


def save_stats(library: Path, data: dict) -> None:
    _save_sidecar(library / PROGRESS_DIR / STATS_FILE, data)


def load_highlights(library: Path) -> dict:
    path = library / PROGRESS_DIR / HIGHLIGHTS_FILE
    if not path.exists():
        return {"version": 1, "highlights": {}}
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except Exception:
        return {"version": 1, "highlights": {}}
    if not isinstance(data, dict):
        return {"version": 1, "highlights": {}}
    data.setdefault("version", 1)
    data.setdefault("highlights", {})
    if not isinstance(data["highlights"], dict):
        data["highlights"] = {}
    return data


def save_highlights(library: Path, data: dict) -> None:
    _save_sidecar(library / PROGRESS_DIR / HIGHLIGHTS_FILE, data)


def merge_highlights(current: dict, incoming: dict) -> dict:
    """Last-write-wins per highlight id. Tombstones (deleted=true) are kept
    so deletions propagate to other devices."""
    cur = current.setdefault("highlights", {})
    for hid, rec in (incoming or {}).items():
        if not isinstance(rec, dict):
            continue
        rec = dict(rec)
        rec.setdefault("id", hid)
        prev = cur.get(hid)
        if isinstance(prev, dict) and int(prev.get("updatedAt", 0)) > int(rec.get("updatedAt", 0)):
            continue
        cur[hid] = rec
    return current


def fonts_dir(library: Path) -> Path:
    return library / PROGRESS_DIR / FONTS_DIR


def list_fonts(library: Path) -> list[str]:
    d = fonts_dir(library)
    if not d.exists():
        return []
    return sorted(p.name for p in d.iterdir() if p.is_file() and p.suffix.lower() in FONT_TYPES)


def merge_bookmarks(current: dict, incoming_books: dict) -> dict:
    cur_books = current.setdefault("books", {})
    for bid, rec in (incoming_books or {}).items():
        if not isinstance(rec, dict):
            continue
        rec = dict(rec)
        rec.setdefault("id", bid)
        prev = cur_books.get(bid)
        if isinstance(prev, dict) and int(prev.get("updatedAt", 0)) > int(rec.get("updatedAt", 0)):
            continue
        merged = dict(prev) if isinstance(prev, dict) else {}
        merged.update(rec)
        cur_books[bid] = merged
    return current


POSITION_FIELDS = ("cfi", "scrollOffset", "intraPercent")


def _drop_stale_position_fields(merged: dict, winner: dict, loser: dict) -> None:
    """Exact-position fields are only valid as the winning record issued
    them: intraPercent pairs with its own scrollOffset, and all three are
    chapter-scoped. A winner that moves chapter, or that carries one of
    the scroll/intra pair without the other (the phone background worker
    sends scrollOffset only), must not inherit the loser's stale mate —
    the PC prefers intraPercent and would resume at the wrong place."""
    if (
        winner.get("chapterHref")
        and loser.get("chapterHref")
        and winner["chapterHref"] != loser["chapterHref"]
    ):
        for f in POSITION_FIELDS:
            if f not in winner:
                merged.pop(f, None)
    elif "intraPercent" not in winner and "scrollOffset" in winner:
        merged.pop("intraPercent", None)
    elif "scrollOffset" not in winner and "intraPercent" in winner:
        merged.pop("scrollOffset", None)


def merge_progress(current: dict, incoming: dict, history_sink=None) -> dict:
    """history_sink(bid, loser_record) is called for each displaced record
    (spec #15): the previous record when an incoming push wins, the incoming
    record when it loses (stale guard or older timestamp)."""
    # Last-write-wins per book by updatedAt, but preserve unknown fields.
    # Drop device-specific position fields when the winning record comes from a different device.
    device_fields = {
        "pc": {"cfi", "chapterHref"},
        "phone": {"chapterIndex", "scrollOffset"},
    }
    cur_books = current.setdefault("books", {})
    for bid, rec in (incoming.get("books") or {}).items():
        if not isinstance(rec, dict):
            continue
        prev = cur_books.get(bid)
        if not isinstance(prev, dict):
            cur_books[bid] = rec
            continue
        rec_ts = int(rec.get("updatedAt", 0))
        prev_ts = int(prev.get("updatedAt", 0))
        # Stale cross-device push guard: a push from the other device whose
        # percent is BEHIND the stored record, arriving shortly after it,
        # is a stale re-push (e.g. PC web re-saving its cached position
        # after the phone already read ahead), not a genuine rewind.
        # Keeping the stored record prevents the phone from adopting the
        # older position on its next pull. Genuine rewinds long after the
        # stored write still win below.
        _inc_dev = str(rec.get("device") or "")
        _prev_dev = str(prev.get("device") or "")
        _inc_pct = rec.get("percent")
        _prev_pct = prev.get("percent")
        if (
            _inc_dev
            and _prev_dev
            and _inc_dev != _prev_dev
            and isinstance(_inc_pct, (int, float))
            and isinstance(_prev_pct, (int, float))
            and _inc_pct > 0
            and _prev_pct > 0
            and _inc_pct < _prev_pct
            and prev_ts <= rec_ts < prev_ts + 3_600_000
        ):
            merged = dict(rec)
            merged.update(prev)
            _drop_stale_position_fields(merged, prev, rec)
            cur_books[bid] = merged
            if history_sink is not None:
                history_sink(bid, dict(rec))
            continue
        if rec_ts >= prev_ts:
            merged = dict(prev)
            merged.update(rec)  # newer fields win, but keep fields only prev had
            _drop_stale_position_fields(merged, rec, prev)
            # If device changed, drop stale position fields from the old device.
            new_dev = str(merged.get("device") or "")
            prev_dev = str(prev.get("device") or "")
            if new_dev and prev_dev and new_dev != prev_dev:
                for dev, fields in device_fields.items():
                    if dev != new_dev:
                        for f in fields:
                            if f not in rec:
                                merged.pop(f, None)
            cur_books[bid] = merged
            if history_sink is not None:
                history_sink(bid, dict(prev))
        else:
            # keep prev as winner, but fill any missing fields from rec
            merged = dict(rec)
            merged.update(prev)
            _drop_stale_position_fields(merged, prev, rec)
            cur_books[bid] = merged
            if history_sink is not None:
                history_sink(bid, dict(rec))
    return current


def _load_history_data(library: Path) -> dict:
    path = library / PROGRESS_DIR / HISTORY_FILE
    if not path.exists():
        return {"books": {}}
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except Exception:
        return {"books": {}}
    if not isinstance(data, dict) or not isinstance(data.get("books"), dict):
        return {"books": {}}
    return data


def append_history(library: Path, items: list) -> None:
    """Append (book_id, loser_record) pairs to the per-book history (spec #15),
    keeping the newest HISTORY_CAP entries per book (oldest dropped)."""
    if not items:
        return
    data = _load_history_data(library)
    books = data.setdefault("books", {})
    stamp = now_ms()
    for bid, rec in items:
        if not isinstance(rec, dict):
            continue
        entries = books.setdefault(str(bid), [])
        entries.append({"recordedAt": stamp, "record": dict(rec)})
        if len(entries) > HISTORY_CAP:
            del entries[: len(entries) - HISTORY_CAP]
    _save_sidecar(library / PROGRESS_DIR / HISTORY_FILE, data)


def load_history(library: Path, book_id: str) -> list:
    """History entries for one book, newest first."""
    entries = _load_history_data(library).get("books", {}).get(book_id) or []
    return [dict(e) for e in reversed(entries) if isinstance(e, dict)]


def find_history_record(library: Path, book_id: str, recorded_at: int):
    """The record archived at recordedAt for a book, or None."""
    for entry in load_history(library, book_id):
        if int(entry.get("recordedAt", 0)) == int(recorded_at):
            rec = entry.get("record")
            return dict(rec) if isinstance(rec, dict) else None
    return None


# --- Content-hash Book IDs (spec #33): legacy slug alias map + migration ---

def load_aliases(library: Path) -> dict:
    """Legacy slug -> canonical content-hash id map (aliases.json)."""
    path = library / PROGRESS_DIR / ALIASES_FILE
    if not path.exists():
        return {}
    try:
        data = json.loads(path.read_text(encoding="utf-8"))
    except Exception:
        return {}
    if not isinstance(data, dict):
        return {}
    return {str(k): str(v) for k, v in data.items() if isinstance(v, str)}


def save_aliases(library: Path, aliases: dict) -> None:
    _save_sidecar(library / PROGRESS_DIR / ALIASES_FILE,
                  {str(k): str(v) for k, v in aliases.items()})


def canonical_id(bid: str, aliases: dict) -> str:
    """Resolve a (possibly legacy slug) book id to its canonical id."""
    return aliases.get(bid, bid)


def resolve_book_id(bid: str, aliases: dict) -> str:
    return canonical_id(bid, aliases)


def _progress_winner(a: dict, b: dict) -> dict:
    """Duplicate-merge rule for progress: higher percent wins, tie -> newer."""
    pa = a.get("percent") if isinstance(a.get("percent"), (int, float)) else 0
    pb = b.get("percent") if isinstance(b.get("percent"), (int, float)) else 0
    if pb > pa:
        return b
    if pa > pb:
        return a
    return b if int(b.get("updatedAt", 0)) >= int(a.get("updatedAt", 0)) else a


def _rekey_books(books: dict, aliases: dict, pick) -> bool:
    changed = False
    out: dict = {}
    for bid, rec in list(books.items()):
        if not isinstance(rec, dict):
            out[bid] = rec
            continue
        canon = canonical_id(str(bid), aliases)
        rec = dict(rec)
        if canon != bid:
            changed = True
            rec["id"] = canon
        if canon in out and isinstance(out[canon], dict):
            merged = pick(out[canon], rec)
            merged = dict(merged)
            merged["id"] = canon
            out[canon] = merged
        else:
            out[canon] = rec
    if changed or len(out) != len(books):
        books.clear()
        books.update(out)
        return True
    return changed


def rekey_progress(data: dict, aliases: dict) -> bool:
    """Rewrite slug progress keys to canonical ids, merging duplicates."""
    return _rekey_books(data.setdefault("books", {}), aliases, _progress_winner)


def _bookmark_winner(a: dict, b: dict) -> dict:
    # Newer record's fields win; older fields fill gaps (merge semantics).
    if int(b.get("updatedAt", 0)) >= int(a.get("updatedAt", 0)):
        merged = dict(a)
        merged.update(b)
        return merged
    merged = dict(b)
    merged.update(a)
    return merged


def rekey_bookmarks(data: dict, aliases: dict) -> bool:
    """Rewrite slug bookmark keys to canonical ids, merging duplicates."""
    return _rekey_books(data.setdefault("books", {}), aliases, _bookmark_winner)


def load_or_create_token(library: Path) -> str:
    """Pairing token (spec #39): persisted in .shadownovels/token (0600).

    Generated on first start; deleting the file and restarting mints a new
    token (the manual rotation path — phones then need re-pairing).
    """
    path = library / PROGRESS_DIR / TOKEN_FILE
    try:
        existing = path.read_text(encoding="utf-8").strip()
    except Exception:
        existing = ""
    if existing:
        return existing
    token = secrets.token_urlsafe(32)
    path.parent.mkdir(parents=True, exist_ok=True)
    fd = os.open(path, os.O_WRONLY | os.O_CREAT | os.O_TRUNC, 0o600)
    try:
        os.write(fd, (token + "\n").encode("utf-8"))
    finally:
        os.close(fd)
    return token


def token_matches(provided: str | None, expected: str) -> bool:
    """Constant-time token comparison; empty on either side never matches."""
    if not provided or not expected:
        return False
    return hmac.compare_digest(provided, expected)


def rekey_highlights(data: dict, aliases: dict) -> bool:
    """Rewrite highlight bookId fields from legacy slugs to canonical ids."""
    changed = False
    for rec in (data.get("highlights") or {}).values():
        if not isinstance(rec, dict):
            continue
        bid = rec.get("bookId")
        if bid is None:
            continue
        canon = canonical_id(str(bid), aliases)
        if canon != bid:
            rec["bookId"] = canon
            changed = True
    return changed
