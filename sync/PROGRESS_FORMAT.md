# Progress format

Progress is stored as JSON at:

```
<library>/.shadownovels/progress.json
```

The library is the same folder that holds `.epub` files. Phone and PC exchange this file over the LAN API below; there is no folder-sync middleman.

## Schema (v1)

```json
{
  "version": 1,
  "books": {
    "<book-id>": {
      "id": "<book-id>",
      "name": "My Novel.epub",
      "cfi": "epubcfi(/6/4[chap01]!/4/2/1:0)",
      "chapterHref": "chapter1.xhtml",
      "percent": 0.42,
      "updatedAt": 1760000000000,
      "device": "pc"
    }
  }
}
```

## Rules

- `id` is the content-hash Book ID: `b_` + the first 16 hex characters of the SHA-256 of the EPUB file bytes, so the same content maps to the same record whatever it is named. The old normalized filename stem (lowercase, non-alphanumerics collapsed to `-`) survives only as a legacy slug: it resolves to the hash ID through the PC's alias map (`aliases.json`), and is no longer minted.
- `updatedAt` is milliseconds since epoch (device clock). Conflict rule: highest `updatedAt` wins per book.
- `scrollOffset` is the character offset within the chapter and `intraPercent` the fraction (0–1) through the chapter text. Either resumes at the exact line on the other device; `percent` alone is book-level and only approximate.
- `cfi` is the EPUB CFI (used by the PC web reader). Phone clients may also store `chapterIndex`/`chapterHref` + `offset` if CFI is unavailable.
- The file is small. Writers should write atomically (tmp + rename).

## PC API

The PC companion (`pc/shadownovels.py`) exposes:

Pairing-token gate: LAN callers must send `Authorization: Bearer <token>` (401 without it); loopback requests are trusted. `GET /api/info` and the static web shell are public, and `/api/events` also accepts `?token=` (EventSource cannot set headers).

- `GET /api/books` — list EPUBs + current progress
- `GET /api/progress` — full progress JSON
- `POST /api/progress` — merge progress. Body is either the full progress object or `{ "book": { ...one record... } }`
- `GET /api/progress/backups` — list timestamped progress snapshots; `GET /api/progress/backup/latest` — newest snapshot; `POST /api/progress/restore` — replace progress with a supplied snapshot or `{"backup": "<name>"}`
- `GET /api/progress/history?book=<id>` — earlier recorded positions for one book; `POST /api/progress/history/restore` — restore one entry (`{"book": "<id>", "recordedAt": <ms>}`)
- `GET /api/bookmarks` · `POST /api/bookmarks` — read / merge bookmarks
- `GET /api/highlights` · `POST /api/highlights` — read / merge highlights
- `GET /api/events` — SSE stream of live sync updates
- `GET /api/book?name=File.epub` — EPUB bytes
- `POST /api/upload?name=File.epub` — store an EPUB in the library (raw body)
- `GET /opds`, `/opds/books`, `/opds/search?q=` — OPDS catalog feeds (same token gate; header or `?token=`)

Book files sync both ways over the LAN API: the phone uploads local EPUBs the
PC lacks (`ShadowSync.uploadMissingBooks`) and downloads PC EPUBs it lacks
(`ShadowSync.downloadMissingBooks`, via `/api/books` + `/api/book`).

Uploads are deduped by content in both directions: the phone matches PC
books by content-hash Book ID only (`listPcBookKeys` returns the canonical
hash ids from `/api/books`; no title/filename matching), and the PC upload
endpoint refuses bytes identical to a library file already present
(`duplicate: true`), so a book can never land twice under different names.

Only root-level library EPUBs sync as books. Files inside PC series folders
(volume files) are never turned into separate phone books — the series book
is its root-level EPUB — and the download pass removes any volume entries an
earlier buggy pass inserted (recognisable by the `Synced from ShadowNovels
PC.` synopsis marker plus a folder source path).
