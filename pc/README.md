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
- Saves progress, bookmarks, and highlights under `<library>/.shadownovels/` (`progress.json`, `bookmarks.json`, `highlights.json`), with timestamped progress backups.
- Stays in sync live while a book is open (SSE via `/api/events`, with polling fallback).
- Full endpoint list: see "Sync API" in the [top-level README](../README.md#sync-api). Record format: [`sync/PROGRESS_FORMAT.md`](../sync/PROGRESS_FORMAT.md).

## Notes

- EPUB rendering uses vendored browser assets in `pc/vendor/` (`epub.js` 0.3.93, `JSZip` 3.10.1), served locally by `shadownovels.py` (no CDN at runtime).
- Progress key is the normalized EPUB filename, so the same file on phone/PC maps to the same record.
