# ShadowNovels PC companion

Local EPUB reader that syncs reading position with the ShadowNovels phone app over LAN (and keeps a local JSON sidecar).

## Run

Install once (per-user launcher + `shadownovels-pc` command, no autostart):

```sh
./pc/install.sh        # Linux/macOS
# Windows (PowerShell): .\pc\install.ps1
shadownovels-pc        # every day after that
```

Or run without installing, from a repository checkout:

```sh
./pc/run.sh
# or
python3 pc/shadownovels.py --library ~/Books/Novels --port 8765
```

Open http://127.0.0.1:8765

## What it does

- Reads `.epub` files from the library folder.
- Saves progress, bookmarks, and highlights under `<library>/.shadownovels/` (`progress.json`, `bookmarks.json`, `highlights.json`, `history.json`, `aliases.json`, and the pairing `token` file), with timestamped progress backups.
- Shelf with list/gallery views, a scrubbable progress bar, an optional two-page spread, a resizable library sidebar, and pinnable drawers.
- Read-aloud ("Listen", text-to-speech), find-in-book search (Ctrl+F), and a Highlights drawer with Markdown (.md) export — per book or for all books.
- Sync-history picker (restore an earlier position) and Reading Wrapped stats in the "Connect phone" drawer (More → Pair devices); the QR there carries the URL plus the pairing token.
- Serves an OPDS catalog at `/opds`, and is installable as a PWA where the browser supports it.
- Stays in sync live while a book is open (SSE via `/api/events`, with polling fallback). LAN callers need the pairing token (`Authorization: Bearer <token>`, 401 without); loopback is trusted.
- Full endpoint list: see "Sync API" in the [top-level README](../README.md#sync-api). Record format: [`sync/PROGRESS_FORMAT.md`](../sync/PROGRESS_FORMAT.md).

## Notes

- EPUB rendering uses the npm `epubjs` package (0.3.93, see `pc/web/package.json`), bundled into `pc/web/dist` at build time and served locally by `shadownovels.py` (no CDN at runtime). The vendored assets in `pc/vendor/` (`epub.js`, `JSZip`) only back the legacy `pc/reader.html` page.
- Progress key is the content-hash Book ID (`b_` + first 16 hex of the SHA-256 of the EPUB bytes), so the same file content on phone/PC maps to the same record regardless of filename. Legacy filename/title slugs resolve to that ID through the alias map in `aliases.json`.
