# ShadowNovels

ShadowNovels is an offline-first EPUB and PDF reader for Android, with a companion app for your PC. The PC serves the same library folder in your browser and keeps your reading place, bookmarks, and highlights in sync between phone and PC over your local network. No accounts, no cloud, no online book sources. Your files stay on your devices.

It is a personal fork of [NeoQN (QuickNovel-Enhanced)](https://github.com/Shadyteal2/QuickNovel-Enhanced), focused on local reading. See [Credits](#credits).

<p align="center">
  <img src="docs/screenshots/library.png" alt="ShadowNovels library" width="280" />
  <img src="docs/screenshots/reader.png" alt="ShadowNovels reader" width="280" />
</p>

## Features

### Library and reader (Android)

- Import EPUB and PDF files from device storage, or point the app at a watch folder once (Settings → PC sync → **Watch folder**) and new EPUBs dropped there import automatically. Everything is stored on the phone and works offline.
- Organize books by reading status: Reading, On-Hold, Plan to Read, Completed, Dropped, plus any custom categories you create. Smart shelves — Longest, Most highlighted, and Recently finished — appear after the categories, each only when it has books. Find them with search, sort, and filters.
- Rename books, change covers, and delete them from the library. Reading progress is tracked for every book.
- Reader with light and dark themes, font and text-size controls, a chapter list, and text-to-speech.
- Highlight passages while reading — highlights are the in-book marks. "Bookmarks" on the phone are starred-library categories: set a book's badge/category from its detail page or by long-pressing it on the shelf, and that category is what syncs as a bookmark. Reach the last page and the book gets a finished stamp. Export any book's highlights — or all of them — to a Markdown file from the highlights sheet or Settings.
- Custom fonts for the reader, synced both ways with the PC companion.

### PC companion (browser)

- Browse and read the library folder in your browser: shelf with list/gallery views, covers, and library-wide chapter search.
- Read with text-to-speech ("Listen" — system voices, or neural Microsoft Edge voices when the optional `edge-tts` helper is installed on the PC; a banner explains how to enable voices when the browser has none), find-in-book search (Ctrl+F), and a Highlights drawer whose highlights export to Markdown (.md) — one book at a time or all books.
- Reader chrome with a scrubbable progress bar, an optional two-page spread, a resizable library sidebar, and pinnable drawers.
- Restore earlier reading positions from the sync-history picker, and see Reading Wrapped stats, in the "Connect phone" drawer.
- Reading history (recently-read books) and Reading Status drawers under More: your level, streak, chapters, pace, and goals synced from the phone.
- Shelf sorts and filters include Longest, Most highlighted, Recently finished, On hold, and Plan to read.
- Upload and delete EPUB files from the browser, add custom fonts for the web reader, and check for newer ShadowNovels releases (banner with download link when one exists).
- An OPDS catalog at `/opds` for other reading apps, and an installable PWA where the browser supports it.
- Progress, bookmarks, highlights, and the phone's stats snapshot are saved next to your books in `<library>/.shadownovels/` (`progress.json`, `bookmarks.json`, `highlights.json`, `history.json`, `aliases.json`, `stats.json`, and the pairing `token` file), along with timestamped progress backups.

### Sync between phone and PC

- Pair by scanning the QR code on the PC (More → **Pair devices**, in the "Connect phone" drawer); the QR carries both the PC URL and the pairing token. Entering the address manually also needs the token, in its own field on the phone.
- Reading position, bookmarks, and highlights sync automatically in the background, in both directions.
- Books that exist only on the PC can be downloaded to the phone.
- Custom fonts sync both ways (automatic pull during book sync; manual push from phone Settings), and the phone uploads its reading-stats snapshot during background sync.
- Merges are last-write-wins, per record, by timestamp. There is no server in between beyond your own PC.

### Private by default

- No bundled online sources, ads, analytics, or telemetry.
- Sync traffic goes only to the PC address you configure, over your LAN or your own VPN such as Tailscale.
- The upstream plugin system is still in the code, but no sources ship with the app. Books arrive only as files you import, or download from your own PC.

## Requirements

- **Android:** 5.0 (API 21) or newer, on phones, tablets, or emulators. Release builds produce per-ABI split APKs (armeabi-v7a, arm64-v8a, x86_64) plus a universal APK with all three in one file — install your device's split, or the universal.
- **PC:** Linux, macOS, or Windows with Python 3.9 or newer and any modern browser. The companion uses only the Python standard library. There is nothing else to install for core use. Optional: Linux system voices for read-aloud (`espeak-ng` + `speech-dispatcher`, then restart the browser), and the `edge-tts` helper for neural read-aloud voices (needs internet while listening; see the PC README). (The `launch.sh` desktop helper is Linux-oriented; on other systems, run the server command in the quickstart directly.)

## Install the Android app

1. Download the latest APK from [Releases](https://github.com/Ahmedsh29/ShadowNovels/releases).
2. Open it to sideload the app. Android may ask you to allow installs from your browser or files app.
3. In ShadowNovels, tap **New book** and pick an EPUB or PDF to import.

> The app checks GitHub Releases and can prompt you to update, skip, or cancel. For update checks to work, publish releases with an APK asset and a version tag (for example `v1.0.1`, matching `versionName` in `app/build.gradle`). The PC web reader likewise checks via the server (`/api/update-check`) and banners a download link when a newer release exists.

## Pair the phone with the PC

1. Start the PC companion (next section) and open its page in a browser on the PC.
2. On the phone, open Settings and find the PC sync options. Enable **PC sync**, then either scan the QR code on the PC page (**Scan QR to connect**; on the PC it is under More → **Pair devices**, in the "Connect phone" drawer, and the QR carries the URL plus the pairing token) or enter the PC companion URL by hand **and** paste the pairing token into the separate **PC pairing token** field.
3. Sync now runs in the background whenever the PC companion is reachable.

## PC companion quickstart

Python 3.9 or newer (see [Requirements](#requirements)).

**Install once** (per-user; no autostart, nothing runs until you launch it):

```sh
# Linux or macOS, from the extracted release zip or this repository:
./pc/install.sh
```

```powershell
# Windows (PowerShell):
.\pc\install.ps1
```

This copies the companion to a per-user folder, adds a `shadownovels-pc` command, and creates a launcher (app menu entry on Linux, an app in `~/Applications` on macOS, a Start-menu shortcut on Windows). Your library defaults to `~/Books/Novels`, created if missing. To remove it all later, run the matching `uninstall` script in the installed folder.

**Every day:** run `shadownovels-pc` (or the launcher), then open `http://127.0.0.1:8765` in a browser. Override the defaults when needed:

```sh
./pc/run.sh        # from a repository checkout, without installing
shadownovels-pc --library ~/Books --port 8765
python3 pc/shadownovels.py --library ~/Books/Novels --port 8765
```

The server listens on all interfaces, so the phone can reach it at `http://<pc-lan-ip>:8765`.

<p align="center">
  <img src="docs/screenshots/pc-library.png" alt="ShadowNovels PC library" width="100%" />
</p>

Notes:

- Sync data lives in `<library>/.shadownovels/` (`progress.json`, `bookmarks.json`, `highlights.json`, `history.json`, `aliases.json`, `stats.json`, and the pairing `token` file, plus timestamped progress backups. The newest 20 are kept).
- EPUB rendering in the browser uses the npm `epubjs` package (see `pc/web/package.json`), bundled into `pc/web/dist` at build time and served by the server itself. Nothing is fetched from a CDN at runtime. The vendored copies in `pc/vendor/` only back the legacy `pc/reader.html` page.

## Build from source

Requirements: JDK 21 and the Android SDK (platform 36; compileSdk/targetSdk 36).

```sh
cd android/shadownovels
printf 'sdk.dir=/path/to/Android/Sdk\n' > local.properties
export JAVA_HOME=/path/to/jdk-21
export ANDROID_HOME=/path/to/Android/Sdk
./gradlew assembleDebug
```

The debug APK is produced at `android/shadownovels/app/build/outputs/apk/debug/app-debug.apk`.

The first build downloads Gradle and dependencies. Build caches stay inside the project at `android/shadownovels/.gradle-home/` (see `gradle.user.home` in `gradle.properties`).

For a signed release build, point the release signing config at your keystore with the `SIGNING_STORE_FILE`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, and `SIGNING_KEY_PASSWORD` environment variables (or the equivalent `signing.storeFile`, `signing.storePassword`, `signing.keyAlias`, and `signing.keyPassword` properties in `local.properties`), then run `./gradlew assembleRelease`.

## Sync API

The phone and the browser talk to the PC companion over a small JSON API. The record shapes and merge rules are documented in [`sync/PROGRESS_FORMAT.md`](sync/PROGRESS_FORMAT.md).

API calls from the LAN require the pairing token (`Authorization: Bearer <token>`; `/api/events` and the OPDS feeds also accept `?token=`), and get a 401 without it. Requests from loopback (the PC itself) are trusted and need no token; `GET /api/info` and the static web app are public.

<details>
<summary>Endpoints</summary>

- `GET /api/info`: server name/version/port and candidate LAN URLs
- `GET /api/events`: SSE stream of live sync updates
- `GET /api/books`: book list with the progress map
- `GET /api/book?name=`: download an EPUB · `DELETE /api/book?name=`: delete it (and its progress/bookmarks)
- `GET /api/cover?name=`: extracted cover image
- `GET /api/search?q=`: chapter-title search across the library
- `GET /api/progress` · `POST /api/progress`: read / merge progress (last-write-wins by `updatedAt`)
- `GET /api/progress/backups`: list timestamped progress snapshots (newest first)
- `GET /api/progress/backup/latest`: newest timestamped progress snapshot
- `POST /api/progress/restore`: replace progress with a supplied snapshot, or with `{"backup": "<name>"}` for a server-side snapshot
- `GET /api/progress/history?book=`: earlier recorded positions for one book (sync-history picker)
- `POST /api/progress/history/restore`: restore one history entry (`{"book": "<id>", "recordedAt": <ms>}`)
- `GET /api/bookmarks` · `POST /api/bookmarks`: read / merge bookmarks
- `GET /api/highlights` · `POST /api/highlights`: read / merge highlights
- `GET /api/fonts` · `GET /api/fonts/<name>` · `POST /api/fonts?name=`: list / fetch / upload fonts
- `GET /api/stats` · `POST /api/stats`: phone reading-stats snapshot (read / upload)
- `GET /api/tts/status`: neural-TTS availability + voice list · `POST /api/tts/synthesize`: synthesize one line of text to MP3 via `edge-tts` on the PC
- `GET /api/update-check`: latest GitHub release vs this server's version
- `POST /api/upload?name=`: upload an EPUB to the library
- `GET /opds` · `GET /opds/books` · `GET /opds/search?q=`: OPDS catalog feeds (token via header or `?token=`, as above)

</details>

## Project layout

```text
.
├── android/shadownovels/        # Android app (NeoQN fork)
├── pc/                   # PC companion server + browser reader (pc/web)
├── sync/                 # Progress record format
└── docs/screenshots/     # README screenshots
```

## Credits

ShadowNovels is based on the work of:

- [ShadyTeal2/QuickNovel-Enhanced (NeoQN)](https://github.com/Shadyteal2/QuickNovel-Enhanced): the immediate upstream fork this project was built from.
- [LagradOst/QuickNovel](https://github.com/LagradOst/QuickNovel): the original QuickNovel project.

Thanks to the upstream authors and contributors.

## License

ShadowNovels is free software, licensed under the GNU General Public License version 3 (GPL-3.0). See [`LICENSE`](LICENSE) for the full text.

Copyright notices:

- This fork (the ShadowNovels changes, PC companion, and sync code): Copyright (C) 2026 Ahmedsh29 and contributors.
- Upstream QuickNovel / NeoQN code: Copyright (C) their respective authors (LagradOst, ShadyTeal2, and contributors). The upstream copy of the license text is in `android/shadownovels/LICENSE`.

ShadowNovels is distributed without warranty of any kind, as described in sections 15–17 of the license.

The complete corresponding source for any release APK is this repository, at the tag the release was built from.

Bundled third-party components keep their own licenses, included with them where required: for example the `me/ag2s` library code under LGPL-3.0 (`android/shadownovels/app/src/main/java/me/ag2s/LICENSE`), the vendored SafeFile (GPL-3.0) and UniFile (Apache-2.0) sources (see the `LICENSE` files next to them in-tree), the vendored browser libraries in `pc/vendor/` (epub.js under GPL-3.0; JSZip under MIT or GPL-3.0, see its file header), and the bundled fonts under their own licenses.

The GPL does not grant any rights in the ShadowNovels name or artwork.
