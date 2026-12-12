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

"""EPUB parsing for the ShadowNovels PC companion.

Deep module behind a small interface: book_meta(), book_toc(), book_cover(),
and invalidate_epub_cache(). OPF/container/TOC parsing and the mtime-keyed
caches stay inside; the HTTP handler only sees parsed results.
"""
import html as html_lib
import mimetypes
import posixpath
import re
import zipfile
import xml.etree.ElementTree as ET
from pathlib import Path
from urllib.parse import unquote

COVER_MAX_BYTES = 5 * 1024 * 1024
_CACHE_LIMIT = 256
_meta_cache: dict = {}
_toc_cache: dict = {}


def _local(tag: str) -> str:
    return tag.rsplit("}", 1)[-1]


def _zip_find(zf: zipfile.ZipFile, name: str) -> str | None:
    if name in zf.namelist():
        return name
    lower = name.lower()
    for candidate in zf.namelist():
        if candidate.lower() == lower:
            return candidate
    return None


def _opf_path(zf: zipfile.ZipFile) -> str | None:
    container = _zip_find(zf, "META-INF/container.xml")
    if container:
        try:
            root = ET.fromstring(zf.read(container))
            for elem in root.iter():
                if _local(elem.tag) == "rootfile" and elem.get("full-path"):
                    return elem.get("full-path")
        except Exception:
            pass
    for name in zf.namelist():
        if name.lower().endswith(".opf"):
            return name
    return None


def _opf_root(zf: zipfile.ZipFile) -> tuple[str | None, object | None]:
    opf = _opf_path(zf)
    if not opf:
        return None, None
    try:
        return opf, ET.fromstring(zf.read(opf))
    except Exception:
        return opf, None


def _manifest_items(root) -> list[dict]:
    items = []
    for elem in root.iter():
        if _local(elem.tag) == "item":
            items.append({
                "id": elem.get("id") or "",
                "href": elem.get("href") or "",
                "properties": elem.get("properties") or "",
                "mediaType": elem.get("media-type") or "",
            })
    return items


def _epub_meta(zf: zipfile.ZipFile) -> dict:
    meta = {"title": "", "author": "", "cover": None, "chapters": 0}
    opf, root = _opf_root(zf)
    if root is None:
        return meta
    for elem in root.iter():
        name = _local(elem.tag)
        if name == "metadata":
            for child in elem:
                cname = _local(child.tag)
                text = (child.text or "").strip()
                if cname == "title" and text and not meta["title"]:
                    meta["title"] = text
                elif cname == "creator" and text and not meta["author"]:
                    meta["author"] = text
    for elem in root.iter():
        if _local(elem.tag) == "spine":
            meta["chapters"] = sum(1 for child in elem if _local(child.tag) == "itemref")
            break
    items = _manifest_items(root)
    cover_href = None
    for item in items:
        if "cover-image" in item["properties"].split():
            cover_href = item["href"]
            break
    if not cover_href:
        for elem in root.iter():
            if _local(elem.tag) == "meta" and elem.get("name") == "cover":
                cover_id = elem.get("content") or ""
                for item in items:
                    if item["id"] == cover_id:
                        cover_href = item["href"]
                        break
                break
    if cover_href and opf:
        base = posixpath.dirname(opf)
        resolved = posixpath.normpath(posixpath.join(base, unquote(cover_href)))
        meta["cover"] = _zip_find(zf, resolved)
    return meta


def _epub_toc(zf: zipfile.ZipFile) -> list[dict]:
    opf, root = _opf_root(zf)
    if root is None:
        return []
    items = _manifest_items(root)
    entries: list[dict] = []
    seen: set[tuple[str, str]] = set()

    def add(label: str, href: str) -> None:
        label = re.sub(r"\s+", " ", html_lib.unescape(label)).strip()
        href = html_lib.unescape(href).strip()
        # epub.js display() expects hrefs relative to the OPF package root,
        # not zip-absolute paths like OEBPS/Text/chapter.xhtml.
        opf_dir = posixpath.dirname(opf or "")
        if opf_dir and href.startswith(opf_dir + "/"):
            href = href[len(opf_dir) + 1:]
        key = (href, label)
        if label and href and not href.startswith("#") and key not in seen:
            seen.add(key)
            entries.append({"chapter": label, "href": href})

    def resolve(href: str, doc_path: str) -> str:
        href = href.split("#", 1)[0]
        base = posixpath.dirname(doc_path)
        return posixpath.normpath(posixpath.join(base, unquote(href))) if base else href

    nav = next((i for i in items if "nav" in i["properties"].split()), None)
    if nav:
        nav_path = _zip_find(zf, posixpath.normpath(posixpath.join(posixpath.dirname(opf or ""), unquote(nav["href"]))))
        if nav_path:
            try:
                doc = zf.read(nav_path).decode("utf-8", errors="ignore")
                for href, inner in re.findall(r'<a[^>]*\bhref="([^"]+)"[^>]*>(.*?)</a>', doc, re.I | re.S):
                    add(re.sub(r"<[^>]+>", " ", inner), resolve(href, nav_path))
            except Exception:
                pass
    if not entries:
        ncx = next((i for i in items if i["mediaType"].endswith("dtbncx+xml") or i["id"].lower().endswith("ncx")), None)
        if ncx:
            ncx_path = _zip_find(zf, posixpath.normpath(posixpath.join(posixpath.dirname(opf or ""), unquote(ncx["href"]))))
            if ncx_path:
                try:
                    ncx_root = ET.fromstring(zf.read(ncx_path))
                    for point in ncx_root.iter():
                        if _local(point.tag) != "navPoint":
                            continue
                        label = ""
                        src = ""
                        for desc in point.iter():
                            if _local(desc.tag) == "text" and desc.text and not label:
                                label = desc.text
                            elif _local(desc.tag) == "content" and desc.get("src"):
                                src = desc.get("src") or ""
                        add(label, resolve(src, ncx_path))
                except Exception:
                    pass
    return entries[:5000]


def _cached(path: Path, cache: dict, kind: str):
    try:
        st = path.stat()
        key = (str(path), st.st_mtime_ns, st.st_size)
    except Exception:
        return None
    if key in cache:
        return cache[key]
    if len(cache) >= _CACHE_LIMIT:
        cache.clear()
    result = None
    try:
        with zipfile.ZipFile(path) as zf:
            result = _epub_meta(zf) if kind == "meta" else _epub_toc(zf)
    except Exception:
        result = {"title": "", "author": "", "cover": None, "chapters": 0} if kind == "meta" else []
    cache[key] = result
    return result


def book_meta(path: Path) -> dict:
    return _cached(path, _meta_cache, "meta") or {"title": "", "author": "", "cover": None, "chapters": 0}


def book_toc(path: Path) -> list[dict]:
    return _cached(path, _toc_cache, "toc") or []


def book_cover(path: Path):
    cover_name = book_meta(path).get("cover")
    if not cover_name:
        return None
    try:
        with zipfile.ZipFile(path) as zf:
            if cover_name not in zf.namelist():
                return None
            if zf.getinfo(cover_name).file_size > COVER_MAX_BYTES:
                return None
            data = zf.read(cover_name)
    except Exception:
        return None
    return data, (mimetypes.guess_type(cover_name)[0] or "image/jpeg")


def invalidate_epub_cache(path: Path) -> None:
    for cache in (_meta_cache, _toc_cache):
        for key in [k for k in cache if k[0] == str(path)]:
            del cache[key]
