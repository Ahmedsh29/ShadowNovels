#!/usr/bin/env python3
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

"""ShadowNovels PC companion: EPUB reader + LAN-synced progress.

Serves a local web reader for EPUBs in a library folder and stores reading
progress in a JSON sidecar that the phone app can sync over LAN.
"""
from __future__ import annotations

import argparse
import hashlib
import json
import mimetypes
import os
import posixpath
import re
import shutil
import socket
import subprocess
import sys
import tempfile
import threading
import time
import zipfile
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import parse_qs, unquote, urlsplit
import urllib.request

try:
    from epubmeta import book_cover, book_meta, book_toc, invalidate_epub_cache
    from syncstore import (
        BACKUP_DIR, BOOKMARKS_FILE, FONT_MAX_BYTES, FONT_TYPES, FONTS_DIR, HIGHLIGHTS_FILE, PROGRESS_DIR, fonts_dir,
        append_history, canonical_id, find_history_record, list_fonts, list_progress_backups, load_aliases, load_bookmarks, load_highlights, load_history, load_named_backup, load_or_create_token, load_progress, token_matches,
        merge_bookmarks, merge_highlights, rekey_bookmarks, rekey_highlights, rekey_progress, save_aliases,
        merge_progress, now_ms, save_bookmarks, save_highlights, save_progress, load_stats, save_stats,
    )
except ImportError:  # running as pc.shadownovels from the repo root
    from pc.epubmeta import book_cover, book_meta, book_toc, invalidate_epub_cache
    from pc.syncstore import (
        BACKUP_DIR, BOOKMARKS_FILE, FONT_MAX_BYTES, FONT_TYPES, FONTS_DIR, HIGHLIGHTS_FILE, PROGRESS_DIR, fonts_dir,
        append_history, canonical_id, find_history_record, list_fonts, list_progress_backups, load_aliases, load_bookmarks, load_highlights, load_history, load_named_backup, load_or_create_token, load_progress, token_matches,
        merge_bookmarks, merge_highlights, rekey_bookmarks, rekey_highlights, rekey_progress, save_aliases,
        merge_progress, now_ms, save_bookmarks, save_highlights, save_progress, load_stats, save_stats,
    )

LIB_DEFAULT = Path.home() / "Books" / "Novels"
HOST_DEFAULT = "0.0.0.0"  # LAN-accessible so the phone can sync
PORT_DEFAULT = 8765

_lock = threading.Lock()
_sse_lock = threading.Lock()
_sse_write_lock = threading.Lock()
_sse_clients: list[BaseHTTPRequestHandler] = []


def _sse_publish(event: str, data: dict) -> None:
    payload = f"event: {event}\ndata: {json.dumps(data, ensure_ascii=False)}\n\n".encode("utf-8")
    dead: list[BaseHTTPRequestHandler] = []
    with _sse_lock:
        clients = list(_sse_clients)
    with _sse_write_lock:
        for h in clients:
            try:
                h.wfile.write(payload)
                h.wfile.flush()
            except Exception:
                dead.append(h)
    if dead:
        with _sse_lock:
            for h in dead:
                if h in _sse_clients:
                    _sse_clients.remove(h)


def _is_cgnat(ip: str) -> bool:
    # 100.64.0.0/10 is carrier-grade NAT space, used by Tailscale/VPN overlays.
    # Sync is LAN-only by design, so never advertise those addresses.
    parts = ip.split(".")
    return len(parts) == 4 and parts[0] == "100" and parts[1].isdigit() and 64 <= int(parts[1]) <= 127


def _candidate_urls(port: int) -> list[str]:
    urls = [f"http://127.0.0.1:{port}"]
    try:
        host = socket.gethostname()
        for info in socket.getaddrinfo(host, None, family=socket.AF_INET):
            ip = info[4][0]
            if ip.startswith("127.") or _is_cgnat(ip):
                continue
            url = f"http://{ip}:{port}"
            if url not in urls:
                urls.append(url)
    except Exception:
        pass
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("8.8.8.8", 80))
        ip = s.getsockname()[0]
        s.close()
        if _is_cgnat(ip):
            return urls
        url = f"http://{ip}:{port}"
        if url not in urls:
            urls.insert(1, url)
    except Exception:
        pass
    return urls


def _safe_name(name: str) -> str:
    name = os.path.basename(name)
    if not name or name in {".", ".."}:
        raise ValueError("bad name")
    return name


def _safe_relpath(name: str) -> str:
    """Library-relative posix path for books in subfolders (series)."""
    name = name.replace("\\", "/")
    parts = [seg for seg in name.split("/") if seg not in ("", ".")]
    if not parts or any(seg == ".." for seg in parts):
        raise ValueError("bad path")
    return "/".join(parts)


def _book_slug(name: str) -> str:
    # Legacy slug derivation: normalized filename. Kept only to build the
    # alias map for pre-hash records; canonical ids are content hashes.
    base = _safe_name(name)
    stem = re.sub(r"\.epub$", "", base, flags=re.I)
    return re.sub(r"[^a-z0-9]+", "-", stem.lower()).strip("-") or "book"


_hash_cache: dict[str, tuple[tuple[int, int], str]] = {}
_aliases: dict[str, str] = {}


def _hash_cache_clear() -> None:
    _hash_cache.clear()


def _book_hash_id(path: Path) -> str:
    """Canonical Book ID: 'b_' + first 16 hex of SHA-256 over file bytes."""
    st = path.stat()
    key = (st.st_size, st.st_mtime_ns)
    cached = _hash_cache.get(str(path))
    if cached is not None and cached[0] == key:
        return cached[1]
    digest = hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda: f.read(1024 * 1024), b""):
            digest.update(chunk)
    bid = "b_" + digest.hexdigest()[:16]
    _hash_cache[str(path)] = (key, bid)
    return bid


def _canonical(bid: str) -> str:
    return canonical_id(bid, _aliases)


def _register_catalog_aliases(entries: list[tuple[str, str, str]]) -> None:
    """entries: (filename slug, title slug or '', hash id) per catalog file.

    Filename slugs claim first: a title slug shared by several files (e.g.
    every volume of a series titled alike) must not veto the one file whose
    filename actually produced the legacy slug. Title slugs then fill only
    unclaimed slugs. A slug mapping to more than one hash id within its own
    pass is ambiguous (legacy records collided) and is dropped rather than
    misrouted.
    """
    def _pass(pairs: list[tuple[str, str]], claim_unclaimed_only: bool) -> None:
        by_slug: dict[str, set[str]] = {}
        for slug, bid in pairs:
            if slug:
                by_slug.setdefault(slug, set()).add(bid)
        for slug, bids in by_slug.items():
            if claim_unclaimed_only and slug in _aliases:
                continue
            if len(bids) == 1:
                _aliases[slug] = next(iter(bids))
            elif not claim_unclaimed_only:
                _aliases.pop(slug, None)

    _pass([(fs, bid) for fs, _ts, bid in entries], claim_unclaimed_only=False)
    _pass([(ts, bid) for _fs, ts, bid in entries], claim_unclaimed_only=True)



def list_books(library: Path) -> list[dict]:
    library.mkdir(parents=True, exist_ok=True)
    books = []
    alias_entries: list[tuple[str, str, str]] = []
    for p in sorted(library.rglob("*.epub")):
        rel_parts = p.relative_to(library).parts
        # Series subfolders are sections, not books (same model as the phone
        # sync): volume files inside them don't appear as separate books.
        if len(rel_parts) > 1:
            continue
        if any(part.startswith(".") for part in rel_parts[:-1]):
            continue
        st = p.stat()
        meta = book_meta(p)
        bid = _book_hash_id(p)
        title = meta.get("title") or ""
        alias_entries.append((_book_slug(p.name), _book_slug(title) if title else "", bid))
        books.append(
            {
                "name": p.relative_to(library).as_posix(),
                "id": bid,
                "size": st.st_size,
                "mtimeMs": int(st.st_mtime * 1000),
                "title": title or None,
                "author": meta.get("author") or None,
                "hasCover": bool(meta.get("cover")),
                "chapters": meta.get("chapters", 0),
            }
        )
    _register_catalog_aliases(alias_entries)
    return books



STATIC_DIR = Path(__file__).resolve().parent / "static"
WEB_DIST_DIR = Path(__file__).resolve().parent / "web" / "dist"
VENDOR_DIR = Path(__file__).resolve().parent / "vendor"


def html_page() -> str:
    for index in (WEB_DIST_DIR / "index.html", STATIC_DIR / "index.html"):
        if index.exists():
            return index.read_text(encoding="utf-8")
    return "<h1>ShadowNovels</h1><p>Missing pc/web/dist/index.html. Run the web build.</p>"



def _is_loopback_addr(addr: str) -> bool:
    return addr == "::1" or addr.startswith("127.")


def _extract_bearer(header: str | None) -> str | None:
    if not header:
        return None
    parts = header.split(None, 1)
    if len(parts) == 2 and parts[0].lower() == "bearer":
        tok = parts[1].strip()
        return tok or None
    return None


# --- OPDS catalog (spec #50 / backlog #16) ---

def _opds_iso(ms: int) -> str:
    import datetime

    return datetime.datetime.fromtimestamp(
        max(0, ms) / 1000, tz=datetime.timezone.utc
    ).strftime("%Y-%m-%dT%H:%M:%SZ")


def _opds_search(books: list[dict], q: str) -> list[dict]:
    needle = (q or "").strip().lower()
    if not needle:
        return list(books)
    out = []
    for b in books:
        hay = " ".join(
            str(b.get(k) or "") for k in ("name", "title", "author")
        ).lower()
        if needle in hay:
            out.append(b)
    return out


def _opds_feed_xml(base: str, token_qs: str, books: list[dict], feed_title: str) -> bytes:
    import xml.etree.ElementTree as ET
    from urllib.parse import quote

    atom = "http://www.w3.org/2005/Atom"
    opds = "http://opds-spec.org/2010/catalog"
    ET.register_namespace("", atom)
    ET.register_namespace("opds", opds)
    ET.register_namespace("dcterms", "http://purl.org/dc/terms/")
    feed = ET.Element(f"{{{atom}}}feed")
    ET.SubElement(feed, f"{{{atom}}}title").text = feed_title
    ET.SubElement(feed, f"{{{atom}}}id").text = f"urn:shadownovels:{feed_title}"
    ET.SubElement(feed, f"{{{atom}}}updated").text = _opds_iso(now_ms())
    rl = ET.SubElement(feed, f"{{{atom}}}link")
    rl.set("rel", "self")
    rl.set("type", "application/atom+xml;profile=opds-catalog")
    rl.set("href", f"{base}/opds/books{token_qs}")
    sl = ET.SubElement(feed, f"{{{atom}}}link")
    sl.set("rel", "search")
    sl.set("type", "application/atom+xml;profile=opds-catalog")
    sl.set("href", f"{base}/opds/search?q={{searchTerms}}{token_qs.replace('?', '&', 1) if token_qs else ''}")
    for b in books:
        e = ET.SubElement(feed, f"{{{atom}}}entry")
        ET.SubElement(e, f"{{{atom}}}id").text = f"urn:shadownovels:{b.get('id', '')}"
        ET.SubElement(e, f"{{{atom}}}title").text = (
            b.get("title") or Path(str(b.get("name", ""))).stem or "Untitled"
        )
        author = b.get("author")
        if author:
            a = ET.SubElement(e, f"{{{atom}}}author")
            ET.SubElement(a, f"{{{atom}}}name").text = str(author)
        when = _opds_iso(int(b.get("mtimeMs") or 0))
        ET.SubElement(e, f"{{{atom}}}published").text = when
        ET.SubElement(e, f"{{{atom}}}updated").text = when
        name_q = quote(str(b.get("name", "")), safe="")
        dl = ET.SubElement(e, f"{{{atom}}}link")
        dl.set("rel", "http://opds-spec.org/acquisition")
        dl.set("type", "application/epub+zip")
        dl.set("href", f"{base}/api/book?name={name_q}{token_qs}")
        if b.get("hasCover"):
            th = ET.SubElement(e, f"{{{atom}}}link")
            th.set("rel", "http://opds-spec.org/image/thumbnail")
            th.set("type", "image/png")
            th.set("href", f"{base}/api/cover?name={name_q}{token_qs}")
            im = ET.SubElement(e, f"{{{atom}}}link")
            im.set("rel", "http://opds-spec.org/image")
            im.set("type", "image/png")
            im.set("href", f"{base}/api/cover?name={name_q}{token_qs}")
    return ET.tostring(feed, encoding="utf-8", xml_declaration=True)


def _opds_root_xml(base: str, token_qs: str) -> bytes:
    import xml.etree.ElementTree as ET

    atom = "http://www.w3.org/2005/Atom"
    ET.register_namespace("", atom)
    ET.register_namespace("opds", "http://opds-spec.org/2010/catalog")
    feed = ET.Element(f"{{{atom}}}feed")
    ET.SubElement(feed, f"{{{atom}}}title").text = "ShadowNovels"
    ET.SubElement(feed, f"{{{atom}}}id").text = "urn:shadownovels:root"
    ET.SubElement(feed, f"{{{atom}}}updated").text = _opds_iso(now_ms())
    for rel, href, title in (
        ("start", f"{base}/opds/books{token_qs}", "All books"),
        ("search", f"{base}/opds/search?q={{searchTerms}}{token_qs.replace('?', '&', 1) if token_qs else ''}", "Search"),
    ):
        link = ET.SubElement(feed, f"{{{atom}}}link")
        link.set("rel", rel)
        link.set("type", "application/atom+xml;profile=opds-catalog")
        link.set("href", href)
        link.set("title", title)
    return ET.tostring(feed, encoding="utf-8", xml_declaration=True)


CURRENT_VERSION = "1.0.3"
LATEST_RELEASE_URL = "https://api.github.com/repos/Ahmedsh29/ShadowNovels/releases/latest"
_update_cache: dict = {"at": 0.0, "data": None}


def _version_parts(v: str) -> list[int]:
    cleaned = v.removeprefix("v").removeprefix("V").split("-")[0]
    parts = []
    for p in cleaned.split("."):
        try:
            parts.append(int(p))
        except ValueError:
            pass
    return parts


def _is_newer(found: list[int], current: list[int]) -> bool:
    for i in range(max(len(found), len(current))):
        f = found[i] if i < len(found) else 0
        c = current[i] if i < len(current) else 0
        if f != c:
            return f > c
    return False


def _update_check() -> dict:
    """Latest GitHub release vs CURRENT_VERSION, cached for an hour so the
    unauthenticated API limit (60/h) is never a concern."""
    now = time.monotonic()
    if _update_cache["data"] is not None and now - _update_cache["at"] < 3600:
        return _update_cache["data"]
    data: dict = {"current": CURRENT_VERSION, "latest": None, "newer": False, "url": None}
    try:
        req = urllib.request.Request(
            LATEST_RELEASE_URL,
            headers={"Accept": "application/vnd.github+json", "User-Agent": "ShadowNovels-PC"},
        )
        with urllib.request.urlopen(req, timeout=8) as resp:
            rel = json.loads(resp.read().decode("utf-8"))
        tag = rel.get("tag_name") or ""
        data["latest"] = tag or None
        data["newer"] = _is_newer(_version_parts(tag), _version_parts(CURRENT_VERSION))
        data["url"] = rel.get("html_url")
        asset = _release_pc_asset(rel)
        data["assetUrl"] = asset["url"] if asset else None
        data["assetName"] = asset["name"] if asset else None
    except Exception:
        pass
    _update_cache.update({"at": now, "data": data})
    return data


def _release_pc_asset(rel: dict) -> dict | None:
    """The downloadable PC zip asset of a GitHub release, if present."""
    for asset in rel.get("assets") or []:
        name = str(asset.get("name") or "")
        url = asset.get("browser_download_url")
        if url and name.lower().endswith(".zip"):
            return {"name": name, "url": url, "size": int(asset.get("size") or 0)}
    return None


_update_lock = threading.Lock()


def _restart_self() -> None:
    """Re-exec this process (same argv) so updated files take effect."""
    try:
        os.execv(sys.executable, [sys.executable, *sys.argv], os.environ)
    except OSError:
        pass  # manual restart remains; the web UI reports the timeout


def _download_to(url: str, dest: Path) -> int:
    req = urllib.request.Request(url, headers={"User-Agent": "ShadowNovels-PC"})
    with urllib.request.urlopen(req, timeout=60) as resp, dest.open("wb") as out:
        shutil.copyfileobj(resp, out, 1024 * 64)
    return dest.stat().st_size


def _zip_rel(name: str) -> str | None:
    """Path of a release-zip entry relative to the pc/ root, or None for
    unsafe entries. Release zips nest as <top>/pc/<rel>; flat zips work too."""
    parts = [p for p in name.replace("\\", "/").split("/") if p not in ("", ".")]
    if not parts or any(p == ".." for p in parts):
        return None
    if len(parts) >= 2 and parts[0] == "pc":
        parts = parts[1:]
    elif len(parts) >= 3 and parts[1] == "pc":
        parts = parts[2:]
    return "/".join(parts) or None


def _apply_pc_zip(zip_path: Path, pc_root: Path) -> int:
    """Replace pc_root's files with the zip's, all-or-nothing validated:
    every entry must resolve inside pc_root before any file is written."""
    root = pc_root.resolve()
    with zipfile.ZipFile(zip_path) as zf:
        planned: list[tuple[zipfile.ZipInfo, Path]] = []
        for info in zf.infolist():
            if info.is_dir():
                continue
            rel = _zip_rel(info.filename)
            if rel is None:
                raise ValueError(f"bad zip entry: {info.filename}")
            dest = (root / rel).resolve()
            if not str(dest).startswith(str(root) + os.sep):
                raise ValueError(f"zip entry escapes pc root: {info.filename}")
            planned.append((info, dest))
        count = 0
        for info, dest in planned:
            dest.parent.mkdir(parents=True, exist_ok=True)
            tmp = dest.with_name(dest.name + ".update-tmp")
            tmp.write_bytes(zf.read(info))
            mode = (info.external_attr >> 16) & 0o777
            if mode:
                tmp.chmod(mode)
            elif dest.exists():
                tmp.chmod(dest.stat().st_mode & 0o777)
            tmp.replace(dest)
            count += 1
    return count


def _perform_update() -> dict:
    """Download the latest release's PC zip, apply it over this folder,
    and restart. The caller picks the HTTP status out of the result."""
    if not _update_lock.acquire(blocking=False):
        return {"ok": False, "error": "update_in_progress", "status": HTTPStatus.CONFLICT}
    try:
        _update_cache["data"] = None  # never apply from a stale cached check
        info = _update_check()
        if not info.get("newer"):
            return {"ok": False, "error": "already_up_to_date", "status": HTTPStatus.CONFLICT}
        asset_url = info.get("assetUrl")
        if not asset_url:
            return {"ok": False, "error": "no_pc_asset_in_latest_release", "status": HTTPStatus.BAD_GATEWAY}
        pc_root = Path(__file__).resolve().parent
        with tempfile.TemporaryDirectory(prefix="shadownovels-update-") as td:
            zip_path = Path(td) / "pc.zip"
            _download_to(asset_url, zip_path)
            files = _apply_pc_zip(zip_path, pc_root)
        # Response goes out first; the timer gives it time to flush.
        threading.Timer(1.0, _restart_self).start()
        return {
            "ok": True,
            "version": (info.get("latest") or "").removeprefix("v"),
            "files": files,
            "status": HTTPStatus.OK,
        }
    except Exception as e:  # network, bad zip, fs — all surface the same way
        return {"ok": False, "error": str(e), "status": HTTPStatus.BAD_GATEWAY}
    finally:
        _update_lock.release()


EDGE_VOICES = [
    "en-US-AriaNeural",
    "en-US-GuyNeural",
    "en-US-JennyNeural",
    "en-GB-SoniaNeural",
    "en-GB-RyanNeural",
    "en-AU-NatashaNeural",
]


def _edge_tts_bin() -> str | None:
    """edge-tts CLI for neural read-aloud (spec #110 follow-up): PATH first,
    then the documented venv install at ~/.local/share/edge-tts-venv."""
    found = shutil.which("edge-tts")
    if found:
        return found
    venv_bin = Path.home() / ".local/share/edge-tts-venv/bin/edge-tts"
    return str(venv_bin) if venv_bin.exists() else None


class Handler(BaseHTTPRequestHandler):
    library: Path = LIB_DEFAULT
    token: str = ""

    def _is_loopback(self) -> bool:
        return _is_loopback_addr(self.client_address[0] if self.client_address else "")

    def _authorized(self, qs: dict | None = None, allow_query: bool = False) -> bool:
        """Pairing-token gate (spec #39). Loopback peers are the operator
        machine itself (already fully trusted) and pass without a header;
        LAN callers must present the token. `/api/events` additionally
        accepts `?token=` because EventSource cannot set headers."""
        if self._is_loopback():
            return True
        if token_matches(_extract_bearer(self.headers.get("Authorization")), self.token):
            return True
        if allow_query and qs:
            return token_matches((qs.get("token") or [""])[0], self.token)
        return False

    def _gate(self, path: str, qs: dict | None = None) -> bool:
        """True when the request may proceed; emits 401 otherwise. Public:
        non-API paths (static shell) and GET /api/info."""
        if not path.startswith("/api/") or path == "/api/info":
            return True
        if self._authorized(qs, allow_query=path == "/api/events"):
            return True
        self._json(HTTPStatus.UNAUTHORIZED, {"error": "unauthorized"})
        return False

    def log_message(self, fmt: str, *args: object) -> None:
        sys.stderr.write("%s - %s\n" % (self.address_string(), fmt % args))

    def _send(self, status: int, body: bytes, ctype: str = "application/json; charset=utf-8", cache: str | None = None) -> None:
        self.send_response(status)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", cache or "no-store")
        self.end_headers()
        self.wfile.write(body)

    def _json(self, status: int, obj: object) -> None:
        self._send(status, json.dumps(obj, ensure_ascii=False).encode("utf-8"))

    def _content_length(self) -> int:
        try:
            return max(0, int(self.headers.get("Content-Length", "0")))
        except ValueError:
            return -1

    def _read_json(self) -> dict:
        n = self._content_length()
        if n < 0:
            raise ValueError("bad Content-Length")
        raw = self.rfile.read(n) if n > 0 else b"{}"
        data = json.loads(raw.decode("utf-8"))
        if not isinstance(data, dict):
            raise ValueError("json body must be object")
        return data

    def do_GET(self) -> None:  # noqa: N802
        u = urlsplit(self.path)
        path = posixpath.normpath(unquote(u.path))
        qs = parse_qs(u.query)
        if not self._gate(path, qs):
            return
        if path == "/":
            html = html_page()
            # Operator machine only: hand the web app the pairing token so
            # its API calls authenticate without any login step (spec #39).
            if self._is_loopback() and self.token:
                inject = f"<script>window.__SN_TOKEN__={json.dumps(self.token)}</script>"
                html = html.replace("</head>", inject + "</head>", 1) if "</head>" in html else inject + html
            return self._send(HTTPStatus.OK, html.encode("utf-8"), "text/html; charset=utf-8")
        if path == "/api/info":
            port = self.server.server_address[1]
            resp = {"name": "ShadowNovels PC", "version": "1", "port": port, "urls": _candidate_urls(port)}
            if self._is_loopback() and self.token:
                resp["token"] = self.token
            return self._json(HTTPStatus.OK, resp)
        if path == "/opds" or path.startswith("/opds/"):
            if not self._authorized(qs, allow_query=True):
                return self._json(HTTPStatus.UNAUTHORIZED, {"error": "unauthorized"})
            host = self.headers.get("Host") or _candidate_urls(self.server.server_address[1])[0]
            base = f"http://{host}"
            token_qs = "" if self._is_loopback() else f"?token={self.token}"
            if path in ("/opds", "/opds/"):
                body = _opds_root_xml(base, token_qs)
            elif path == "/opds/search":
                found = _opds_search(list_books(self.library), (qs.get("q") or [""])[0])
                body = _opds_feed_xml(base, token_qs, found, "ShadowNovels search")
            else:
                body = _opds_feed_xml(base, token_qs, list_books(self.library), "ShadowNovels")
            return self._send(
                HTTPStatus.OK, body,
                "application/atom+xml;profile=opds-catalog; charset=utf-8",
            )
        if path == "/api/events":
            self.send_response(HTTPStatus.OK)
            self.send_header("Content-Type", "text/event-stream; charset=utf-8")
            self.send_header("Cache-Control", "no-cache")
            self.send_header("Connection", "keep-alive")
            self.end_headers()
            with _sse_lock:
                _sse_clients.append(self)
            try:
                self.wfile.write(b": connected\n\n")
                self.wfile.flush()
                while True:
                    time.sleep(15)
                    self.wfile.write(b": keepalive\n\n")
                    self.wfile.flush()
            except Exception:
                pass
            finally:
                with _sse_lock:
                    if self in _sse_clients:
                        _sse_clients.remove(self)
            return
        if path == "/api/books":
            with _lock:
                books = list_books(self.library)
                prog = load_progress(self.library)
            return self._json(HTTPStatus.OK, {"books": books, "progress": prog})
        if path == "/api/progress":
            with _lock:
                prog = load_progress(self.library)
            return self._json(HTTPStatus.OK, prog)
        if path == "/api/progress/history":
            bid = _canonical((qs.get("book") or [""])[0])
            with _lock:
                entries = load_history(self.library, bid)
            return self._json(HTTPStatus.OK, {"book": bid, "entries": entries})
        if path == "/api/progress/backups":
            with _lock:
                return self._json(HTTPStatus.OK, {"backups": list_progress_backups(self.library)})
        if path == "/api/progress/backup/latest":
            backups = sorted((self.library / PROGRESS_DIR / BACKUP_DIR).glob("progress-*.json"))
            latest = backups[-1] if backups else None
            if latest is None:
                with _lock:
                    return self._json(HTTPStatus.OK, load_progress(self.library))
            return self._send(HTTPStatus.OK, latest.read_bytes(), "application/json; charset=utf-8")
        if path == "/api/bookmarks":
            with _lock:
                return self._json(HTTPStatus.OK, load_bookmarks(self.library))
        if path == "/api/highlights":
            with _lock:
                return self._json(HTTPStatus.OK, load_highlights(self.library))
        if path == "/api/fonts":
            return self._json(HTTPStatus.OK, {"fonts": list_fonts(self.library)})
        if path == "/api/stats":
            return self._json(HTTPStatus.OK, {"stats": load_stats(self.library)})
        if path == "/api/tts/status":
            return self._json(HTTPStatus.OK, {"available": _edge_tts_bin() is not None, "voices": EDGE_VOICES})
        if path == "/api/update-check":
            return self._json(HTTPStatus.OK, _update_check())
        if path.startswith("/api/fonts/"):
            name = path.removeprefix("/api/fonts/")
            if "/" in name or "\\" in name or Path(name).suffix.lower() not in FONT_TYPES:
                return self._json(HTTPStatus.BAD_REQUEST, {"error": "bad asset"})
            p = (fonts_dir(self.library) / name).resolve()
            if not str(p).startswith(str(fonts_dir(self.library).resolve()) + os.sep) or not p.is_file():
                return self._json(HTTPStatus.NOT_FOUND, {"error": "not found"})
            data = p.read_bytes()
            ctype = FONT_TYPES.get(p.suffix.lower(), "application/octet-stream")
            return self._send(HTTPStatus.OK, data, ctype, cache="public, max-age=86400")
        if path == "/api/search":
            q = (qs.get("q") or [""])[0].strip().lower()
            if len(q) < 2:
                return self._json(HTTPStatus.BAD_REQUEST, {"error": "query too short"})
            results: list[dict] = []
            with _lock:
                for p in sorted(self.library.rglob("*.epub")):
                    if len(p.relative_to(self.library).parts) > 1:
                        continue  # series volumes are sections, not books
                    if any(part.startswith(".") for part in p.relative_to(self.library).parts[:-1]):
                        continue
                    meta = book_meta(p)
                    toc = book_toc(p)
                    for entry in toc:
                        if q in entry["chapter"].lower():
                            results.append({
                                "name": p.relative_to(self.library).as_posix(),
                                "id": _book_hash_id(p),
                                "bookTitle": meta.get("title") or p.name,
                                "chapter": entry["chapter"],
                                "href": entry["href"],
                            })
                            if len(results) >= 100:
                                break
                    if len(results) >= 100:
                        break
            return self._json(HTTPStatus.OK, {"results": results})
        if path == "/api/cover":
            name = (qs.get("name") or [""])[0]
            try:
                name = _safe_relpath(name)
            except ValueError:
                return self._json(HTTPStatus.BAD_REQUEST, {"error": "bad name"})
            p = (self.library / name).resolve()
            if not str(p).startswith(str(self.library.resolve()) + os.sep) or not p.exists():
                return self._json(HTTPStatus.NOT_FOUND, {"error": "not found"})
            cover = book_cover(p)
            if cover is None:
                return self._json(HTTPStatus.NOT_FOUND, {"error": "no cover"})
            data, ctype = cover
            return self._send(HTTPStatus.OK, data, ctype, cache="public, max-age=86400")
        if path == "/api/book":
            name = (qs.get("name") or [""])[0]
            try:
                name = _safe_relpath(name)
            except ValueError:
                return self._json(HTTPStatus.BAD_REQUEST, {"error": "bad name"})
            p = (self.library / name).resolve()
            if not str(p).startswith(str(self.library.resolve()) + os.sep) or not p.exists():
                return self._json(HTTPStatus.NOT_FOUND, {"error": "not found"})
            data = p.read_bytes()
            ctype = mimetypes.guess_type(p.name)[0] or "application/epub+zip"
            return self._send(HTTPStatus.OK, data, ctype)
        if path.startswith("/vendor/"):
            name = path.removeprefix("/vendor/")
            if "/" in name or "\\" in name or not name.endswith(".js"):
                return self._json(HTTPStatus.BAD_REQUEST, {"error": "bad asset"})
            p = (VENDOR_DIR / name).resolve()
            if not str(p).startswith(str(VENDOR_DIR.resolve()) + os.sep) or not p.is_file():
                return self._json(HTTPStatus.NOT_FOUND, {"error": "not found"})
            data = p.read_bytes()
            ctype = mimetypes.guess_type(p.name)[0] or "application/javascript; charset=utf-8"
            return self._send(HTTPStatus.OK, data, ctype)
        if path.startswith("/assets/"):
            name = path.removeprefix("/assets/")
            if not name or any(part in {"..", ""} for part in name.split("/")) or "\\" in name:
                return self._json(HTTPStatus.BAD_REQUEST, {"error": "bad asset"})
            p = (WEB_DIST_DIR / "assets" / name).resolve()
            if not str(p).startswith(str((WEB_DIST_DIR / "assets").resolve()) + os.sep) or not p.is_file():
                return self._json(HTTPStatus.NOT_FOUND, {"error": "not found"})
            data = p.read_bytes()
            ctype = mimetypes.guess_type(p.name)[0] or "application/octet-stream"
            return self._send(HTTPStatus.OK, data, ctype)
        if path.startswith("/static/"):
            name = path.removeprefix("/static/")
            if not name or any(part in {"..", ""} for part in name.split("/")) or "\\" in name:
                return self._json(HTTPStatus.BAD_REQUEST, {"error": "bad asset"})
            allowed = {".css", ".js", ".svg", ".png", ".woff2", ".html", ".ico"}
            suffix = Path(name).suffix.lower()
            if suffix not in allowed:
                return self._json(HTTPStatus.BAD_REQUEST, {"error": "bad asset"})
            p = (STATIC_DIR / name).resolve()
            if not str(p).startswith(str(STATIC_DIR.resolve()) + os.sep) or not p.is_file():
                return self._json(HTTPStatus.NOT_FOUND, {"error": "not found"})
            data = p.read_bytes()
            ctype = mimetypes.guess_type(p.name)[0] or "application/octet-stream"
            return self._send(HTTPStatus.OK, data, ctype)
        if path in ("/sw.js", "/manifest.webmanifest") or path.startswith("/icons/"):
            rel = path.lstrip("/")
            if ".." in rel.split("/") or "\\" in rel:
                return self._json(HTTPStatus.BAD_REQUEST, {"error": "bad asset"})
            p = (WEB_DIST_DIR / rel).resolve()
            if not str(p).startswith(str(WEB_DIST_DIR.resolve()) + os.sep) or not p.is_file():
                return self._json(HTTPStatus.NOT_FOUND, {"error": "not found"})
            ctype = {
                "sw.js": "application/javascript; charset=utf-8",
                "manifest.webmanifest": "application/manifest+json",
            }.get(Path(rel).name) or mimetypes.guess_type(p.name)[0] or "application/octet-stream"
            return self._send(HTTPStatus.OK, p.read_bytes(), ctype)
        return self._json(HTTPStatus.NOT_FOUND, {"error": "not found"})

    def do_POST(self) -> None:  # noqa: N802
        u = urlsplit(self.path)
        path = posixpath.normpath(unquote(u.path))
        if not self._gate(path):
            return
        if path == "/api/update-apply":
            result = _perform_update()
            status = result.pop("status", HTTPStatus.OK)
            return self._json(status, result)
        if path == "/api/upload":
            name = (parse_qs(u.query).get("name") or [""])[0]
            try:
                name = _safe_name(name)
            except ValueError:
                return self._json(HTTPStatus.BAD_REQUEST, {"error": "bad name"})
            if not name.lower().endswith(".epub"):
                return self._json(HTTPStatus.BAD_REQUEST, {"error": "only .epub allowed"})
            n = self._content_length()
            if n < 0:
                return self._json(HTTPStatus.BAD_REQUEST, {"error": "bad Content-Length"})
            data = self.rfile.read(n) if n > 0 else b""
            if not data:
                return self._json(HTTPStatus.BAD_REQUEST, {"error": "empty body"})
            # Identical content under a new filename is still the same book:
            # phones upload by title, which differs from the library filename.
            incoming_hash = hashlib.sha256(data).hexdigest()
            for existing in self.library.rglob("*.epub"):
                rel_parts = existing.relative_to(self.library).parts
                if any(part.startswith(".") for part in rel_parts[:-1]):
                    continue
                try:
                    if existing.stat().st_size != len(data):
                        continue
                    if hashlib.sha256(existing.read_bytes()).hexdigest() == incoming_hash:
                        rel = existing.relative_to(self.library).as_posix()
                        return self._json(HTTPStatus.OK, {"ok": True, "name": rel, "size": len(data), "duplicate": True})
                except OSError:
                    continue
            dest = (self.library / name).resolve()
            if not str(dest).startswith(str(self.library.resolve()) + os.sep):
                return self._json(HTTPStatus.BAD_REQUEST, {"error": "bad path"})
            tmp = dest.with_suffix(".tmp")
            tmp.write_bytes(data)
            tmp.replace(dest)
            _sse_publish("books", {"name": name, "size": len(data)})
            return self._json(HTTPStatus.OK, {"ok": True, "name": name, "size": len(data)})
        if path == "/api/fonts":
            name = (parse_qs(u.query).get("name") or [""])[0]
            suffix = Path(name).suffix.lower()
            if "/" in name or "\\" in name or suffix not in FONT_TYPES:
                return self._json(HTTPStatus.BAD_REQUEST, {"error": "bad font name"})
            n = self._content_length()
            if n < 0 or n > FONT_MAX_BYTES:
                return self._json(HTTPStatus.BAD_REQUEST, {"error": "bad Content-Length"})
            data = self.rfile.read(n) if n > 0 else b""
            if not data:
                return self._json(HTTPStatus.BAD_REQUEST, {"error": "empty body"})
            dest_dir = fonts_dir(self.library)
            dest_dir.mkdir(parents=True, exist_ok=True)
            dest = dest_dir / name
            tmp = dest.with_suffix(dest.suffix + ".tmp")
            tmp.write_bytes(data)
            tmp.replace(dest)
            return self._json(HTTPStatus.OK, {"ok": True, "name": name, "size": len(data)})
        if path == "/api/stats":
            try:
                incoming = self._read_json()
            except Exception as e:
                return self._json(HTTPStatus.BAD_REQUEST, {"error": str(e)})
            if not isinstance(incoming, dict) or len(json.dumps(incoming)) > 65536:
                return self._json(HTTPStatus.BAD_REQUEST, {"error": "stats payload must be a small object"})
            with _lock:
                save_stats(self.library, incoming)
            return self._json(HTTPStatus.OK, {"ok": True})
        if path == "/api/tts/synthesize":
            try:
                incoming = self._read_json()
            except Exception as e:
                return self._json(HTTPStatus.BAD_REQUEST, {"error": str(e)})
            text = incoming.get("text") if isinstance(incoming, dict) else None
            voice = incoming.get("voice") if isinstance(incoming, dict) else None
            rate = incoming.get("rate") if isinstance(incoming, dict) else None
            if not isinstance(text, str) or not text.strip() or len(text) > 2000:
                return self._json(HTTPStatus.BAD_REQUEST, {"error": "text must be 1..2000 chars"})
            if voice is None:
                voice = EDGE_VOICES[0]
            if voice not in EDGE_VOICES:
                return self._json(HTTPStatus.BAD_REQUEST, {"error": "unknown voice"})
            try:
                rate_pct = max(-50, min(100, int(rate))) if rate is not None else 0
            except Exception:
                return self._json(HTTPStatus.BAD_REQUEST, {"error": "bad rate"})
            binary = _edge_tts_bin()
            if not binary:
                return self._json(HTTPStatus.SERVICE_UNAVAILABLE, {"error": "edge-tts not installed on the PC"})
            try:
                with tempfile.TemporaryDirectory() as td:
                    out = os.path.join(td, "line.mp3")
                    proc = subprocess.run(
                        [binary, "--voice", voice, f"--rate={rate_pct:+d}%", "--text", text, "--write-media", out],
                        capture_output=True, timeout=30,
                    )
                    if proc.returncode != 0 or not os.path.exists(out):
                        return self._json(HTTPStatus.BAD_GATEWAY, {"error": "synthesis failed"})
                    with open(out, "rb") as fh:
                        data = fh.read()
            except Exception:
                return self._json(HTTPStatus.BAD_GATEWAY, {"error": "synthesis failed"})
            return self._send(HTTPStatus.OK, data, "audio/mpeg")
        if path == "/api/highlights":
            try:
                incoming = self._read_json()
            except Exception as e:
                return self._json(HTTPStatus.BAD_REQUEST, {"error": str(e)})
            records = incoming.get("highlights")
            incoming_recs: dict = {}
            if isinstance(records, list):
                for rec in records:
                    if isinstance(rec, dict):
                        incoming_recs[str(rec.get("id") or "")] = rec
            elif isinstance(records, dict):
                incoming_recs = {str(k): v for k, v in records.items() if isinstance(v, dict)}
            elif isinstance(incoming.get("highlight"), dict):
                rec = incoming["highlight"]
                incoming_recs[str(rec.get("id") or "")] = rec
            incoming_recs = {k: v for k, v in incoming_recs.items() if k}
            if not incoming_recs:
                return self._json(HTTPStatus.BAD_REQUEST, {"error": "highlights payload must carry records with ids"})
            for rec in incoming_recs.values():
                if rec.get("bookId"):
                    rec["bookId"] = _canonical(str(rec["bookId"]))
                rec.setdefault("updatedAt", now_ms())
                rec.setdefault("device", "pc")
            with _lock:
                cur = load_highlights(self.library)
                merged = merge_highlights(cur, incoming_recs)
                save_highlights(self.library, merged)
            _sse_publish("highlights", {"highlights": merged.get("highlights", {})})
            return self._json(HTTPStatus.OK, merged)
        if path == "/api/bookmarks":
            try:
                incoming = self._read_json()
            except Exception as e:
                return self._json(HTTPStatus.BAD_REQUEST, {"error": str(e)})
            incoming_books = incoming.get("books")
            records = incoming.get("bookmarks")
            if isinstance(records, list):
                incoming_books = {}
                for rec in records:
                    if isinstance(rec, dict):
                        bid = _canonical(str(rec.get("id") or _book_slug(str(rec.get("name") or "book"))))
                        incoming_books[bid] = rec
            if not isinstance(incoming_books, dict):
                return self._json(HTTPStatus.BAD_REQUEST, {"error": "bookmarks payload must carry books or bookmarks"})
            incoming_books = {
                _canonical(str(k)): ({**v, "id": _canonical(str(k))} if isinstance(v, dict) else v)
                for k, v in incoming_books.items()
            }
            with _lock:
                cur = load_bookmarks(self.library)
                merged = merge_bookmarks(cur, incoming_books)
                save_bookmarks(self.library, merged)
            _sse_publish("bookmarks", {"books": merged.get("books", {})})
            return self._json(HTTPStatus.OK, merged)
        if path == "/api/progress/restore":
            try:
                incoming = self._read_json()
            except Exception as e:
                return self._json(HTTPStatus.BAD_REQUEST, {"error": str(e)})
            backup_name = incoming.get("backup")
            if isinstance(backup_name, str) and backup_name:
                with _lock:
                    merged = load_named_backup(self.library, backup_name)
                    if merged is None:
                        return self._json(HTTPStatus.NOT_FOUND, {"error": "backup not found"})
                    # Republish as a fresh PC-authored record set so clients
                    # adopt it on next pull regardless of snapshot age/device.
                    rekey_progress(merged, _aliases)
                    stamp = now_ms()
                    for rec in merged["books"].values():
                        rec["updatedAt"] = stamp
                        rec["device"] = "pc"
                    displaced = _displaced(load_progress(self.library).get("books", {}), merged["books"])
                    save_progress(self.library, merged)
                    append_history(self.library, displaced)
                _sse_publish("progress", {"books": merged.get("books", {})})
                return self._json(HTTPStatus.OK, merged)
            books_in = incoming.get("books")
            if not isinstance(books_in, dict):
                return self._json(HTTPStatus.BAD_REQUEST, {"error": "restore payload must carry a books object"})
            clean = {_canonical(str(k)): {**v, "id": _canonical(str(k))}
                     for k, v in books_in.items() if isinstance(v, dict)}
            stamp = now_ms()
            for rec in clean.values():
                rec["updatedAt"] = stamp
                rec["device"] = "pc"
            with _lock:
                merged = {"version": 1, "books": clean}
                displaced = _displaced(load_progress(self.library).get("books", {}), clean)
                save_progress(self.library, merged)
                append_history(self.library, displaced)
            _sse_publish("progress", {"books": merged.get("books", {})})
            return self._json(HTTPStatus.OK, merged)
        if path == "/api/progress/history/restore":
            try:
                req = self._read_json()
            except Exception as e:
                return self._json(HTTPStatus.BAD_REQUEST, {"error": str(e)})
            bid = _canonical(str(req.get("book") or ""))
            recorded_at = req.get("recordedAt")
            if not bid or not isinstance(recorded_at, int):
                return self._json(HTTPStatus.BAD_REQUEST, {"error": "restore needs book and recordedAt"})
            with _lock:
                rec = find_history_record(self.library, bid, recorded_at)
                if rec is None:
                    return self._json(HTTPStatus.NOT_FOUND, {"error": "history entry not found"})
                cur = load_progress(self.library)
                displaced = []
                prev = cur.get("books", {}).get(bid)
                if isinstance(prev, dict):
                    displaced.append((bid, dict(prev)))
                rec["id"] = bid
                rec["updatedAt"] = now_ms()
                rec["device"] = "pc"
                cur.setdefault("books", {})[bid] = rec
                save_progress(self.library, cur)
                append_history(self.library, displaced)
                merged = cur
            _sse_publish("progress", {"books": merged.get("books", {})})
            return self._json(HTTPStatus.OK, merged)
        if path != "/api/progress":
            return self._json(HTTPStatus.NOT_FOUND, {"error": "not found"})
        try:
            incoming = self._read_json()
        except Exception as e:
            return self._json(HTTPStatus.BAD_REQUEST, {"error": str(e)})
        with _lock:
            cur = load_progress(self.library)
            # Accept either a full progress payload or a single-book update.
            if "book" in incoming and isinstance(incoming["book"], dict):
                rec = incoming["book"]
                bid = _canonical(str(rec.get("id") or _book_slug(str(rec.get("name") or "book"))))
                rec["id"] = bid
                rec.setdefault("updatedAt", now_ms())
                rec.setdefault("device", "pc")
                incoming = {"version": 1, "books": {bid: rec}}
            elif isinstance(incoming.get("books"), dict):
                incoming = {**incoming, "books": {
                    _canonical(str(k)): ({**v, "id": _canonical(str(k))} if isinstance(v, dict) else v)
                    for k, v in incoming["books"].items()
                }}
            hist_items: list = []
            merged = merge_progress(
                cur, incoming,
                history_sink=lambda bid, rec: hist_items.append((bid, rec)),
            )
            save_progress(self.library, merged)
            append_history(self.library, hist_items)
        _sse_publish("progress", {"books": merged.get("books", {})})
        return self._json(HTTPStatus.OK, merged)

    def do_DELETE(self) -> None:  # noqa: N802
        u = urlsplit(self.path)
        path = posixpath.normpath(unquote(u.path))
        if path != "/api/book":
            return self._json(HTTPStatus.NOT_FOUND, {"error": "not found"})
        if not self._gate(path):
            return
        name = (parse_qs(u.query).get("name") or [""])[0]
        try:
            name = _safe_relpath(name)
        except ValueError:
            return self._json(HTTPStatus.BAD_REQUEST, {"error": "bad name"})
        if not name.lower().endswith(".epub"):
            return self._json(HTTPStatus.BAD_REQUEST, {"error": "only .epub allowed"})
        p = (self.library / name).resolve()
        if not str(p).startswith(str(self.library.resolve()) + os.sep) or not p.exists():
            return self._json(HTTPStatus.NOT_FOUND, {"error": "not found"})
        bid = _book_hash_id(p)
        _hash_cache.pop(str(p), None)
        dead_keys = {bid} | {k for k, v in _aliases.items() if v == bid}
        merged_prog = None
        with _lock:
            p.unlink()
            prog = load_progress(self.library)
            if dead_keys & prog.get("books", {}).keys():
                for k in dead_keys:
                    prog["books"].pop(k, None)
                save_progress(self.library, prog)
                merged_prog = prog
            bm = load_bookmarks(self.library)
            if dead_keys & bm.get("books", {}).keys():
                for k in dead_keys:
                    bm["books"].pop(k, None)
                save_bookmarks(self.library, bm)
        invalidate_epub_cache(p)
        _sse_publish("books", {"name": name, "deleted": True})
        if merged_prog is not None:
            _sse_publish("progress", {"books": merged_prog.get("books", {})})
        return self._json(HTTPStatus.OK, {"ok": True, "name": name, "id": bid})

    def do_OPTIONS(self) -> None:  # noqa: N802
        self.send_response(HTTPStatus.NO_CONTENT)
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Allow-Methods", "GET, POST, DELETE, OPTIONS")
        self.send_header("Access-Control-Allow-Headers", "Content-Type")
        self.end_headers()


def _displaced(before_books: dict, after_books: dict) -> list:
    """(bid, previous_record) pairs replaced by a wholesale restore (spec #15)."""
    return [
        (bid, dict(rec))
        for bid, rec in (before_books or {}).items()
        if isinstance(rec, dict) and bid in (after_books or {})
    ]


def _migrate_store(library: Path) -> None:
    """One-time rekey of slug-keyed records to content-hash ids (spec #33).

    Builds the alias map from the catalog (filename + title slugs), snapshots
    sidecars before rewriting, merges duplicates per syncstore rules, and
    persists the alias map. Unmatched legacy keys are kept as-is.
    """
    persisted = load_aliases(library)
    _aliases.update(persisted)
    list_books(library)  # registers catalog slug aliases
    prog = load_progress(library)
    bm = load_bookmarks(library)
    hl = load_highlights(library)
    changed = (
        rekey_progress(prog, _aliases)
        | rekey_bookmarks(bm, _aliases)
        | rekey_highlights(hl, _aliases)
    )
    if changed:
        # save_progress snapshots progress.json itself; snapshot the others.
        backups = library / PROGRESS_DIR / BACKUP_DIR
        backups.mkdir(parents=True, exist_ok=True)
        stamp = time.strftime("%Y%m%d-%H%M%S", time.localtime())
        for fname, data, saver in (
            (BOOKMARKS_FILE, bm, save_bookmarks),
            (HIGHLIGHTS_FILE, hl, save_highlights),
        ):
            src = library / PROGRESS_DIR / fname
            if src.exists():
                (backups / f"migration-{stamp}-{fname}").write_bytes(src.read_bytes())
            saver(library, data)
        save_progress(library, prog)
        print(f"Migrated legacy book ids to content-hash ids ({len(_aliases)} aliases).")
    if _aliases != persisted:
        save_aliases(library, _aliases)


def main(argv: list[str] | None = None) -> int:
    ap = argparse.ArgumentParser(description="ShadowNovels PC companion reader")
    ap.add_argument("--library", default=str(LIB_DEFAULT), help="Folder with .epub files")
    ap.add_argument("--host", default=HOST_DEFAULT)
    ap.add_argument("--port", type=int, default=PORT_DEFAULT)
    args = ap.parse_args(argv)
    library = Path(args.library).expanduser().resolve()
    library.mkdir(parents=True, exist_ok=True)
    Handler.library = library
    Handler.token = load_or_create_token(library)
    _migrate_store(library)
    print("Pairing token ready: scan the QR in the web UI (Connect phone) to pair the app.")
    httpd = ThreadingHTTPServer((args.host, args.port), Handler)
    print(f"ShadowNovels PC reader: http://{args.host}:{args.port}")
    print(f"Library: {library}")
    try:
        httpd.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        httpd.server_close()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
