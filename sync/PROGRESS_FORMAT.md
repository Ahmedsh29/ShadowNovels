# Progress format

Progress is stored as JSON at:

```
<library>/.shadownovels/progress.json
```

The library is the same folder that holds `.epub` files (synced by Syncthing).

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

- `id` is the stable normalized filename stem: lowercase, non-alphanumerics collapsed to `-`.
- `updatedAt` is milliseconds since epoch (device clock). Conflict rule: highest `updatedAt` wins per book.
- `scrollOffset` is the character offset within the chapter and `intraPercent` the fraction (0–1) through the chapter text. Either resumes at the exact line on the other device; `percent` alone is book-level and only approximate.
- `cfi` is the EPUB CFI (used by the PC web reader). Phone clients may also store `chapterIndex`/`chapterHref` + `offset` if CFI is unavailable.
- The file is small and safe to sync via Syncthing. Writers should write atomically (tmp + rename).

## PC API

The PC companion (`pc/shadownovels.py`) exposes:

- `GET /api/books` — list EPUBs + current progress
- `GET /api/progress` — full progress JSON
- `POST /api/progress` — merge progress. Body is either the full progress object or `{ "book": { ...one record... } }`
- `GET /api/book?name=File.epub` — EPUB bytes
- `POST /api/upload?name=File.epub` — store an EPUB in the library (raw body)

Book files sync both ways over the LAN API: the phone uploads local EPUBs the
PC lacks (`ShadowSync.uploadMissingBooks`) and downloads PC EPUBs it lacks
(`ShadowSync.downloadMissingBooks`, via `/api/books` + `/api/book`). The
Syncthing folder sync above is a separate path for the same library folder.

Uploads are deduped by content in both directions: the phone matches PC
books by file id *and* title id (`listPcBookKeys`), and the PC upload
endpoint refuses bytes identical to a library file already present
(`duplicate: true`), so a book can never land twice under different names.

Only root-level library EPUBs sync as books. Files inside PC series folders
(volume files) are never turned into separate phone books — the series book
is its root-level EPUB — and the download pass removes any volume entries an
earlier buggy pass inserted (recognisable by the `Synced from ShadowNovels
PC.` synopsis marker plus a folder source path).
