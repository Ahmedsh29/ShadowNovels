# ShadowNovels

[![Latest release](https://img.shields.io/github/v/release/Ahmedsh29/ShadowNovels?style=flat-square&label=latest%20release)](https://github.com/Ahmedsh29/ShadowNovels/releases/latest)
[![License: GPLv3](https://img.shields.io/badge/license-GPL--3.0-blue?style=flat-square)](LICENSE)
![Android 5.0+](https://img.shields.io/badge/Android-5.0%2B-green?style=flat-square)
![Python 3.9+](https://img.shields.io/badge/Python-3.9%2B-yellow?style=flat-square)

**Read on your phone at night. Pick up the exact line on your PC in the morning.**

ShadowNovels is a private, offline-first EPUB and PDF reader for Android, with a PC companion that puts the same library in your browser. Your books live on your devices and sync over your own network. No accounts, no cloud, no ads, no telemetry.

<p align="center">
  <img src="docs/screenshots/library.png" alt="ShadowNovels library on Android" width="280" />
  <img src="docs/screenshots/reader.png" alt="ShadowNovels reader on Android" width="280" />
</p>

## Why you might like it

- **It remembers the exact line.** Finish mid-chapter on your phone, open the book on PC, and you land mid-chapter. Progress syncs both ways automatically over your LAN, with timestamped backups on the PC if anything ever goes wrong.
- **Drop books in a folder and forget about them.** Point the phone at a watch folder once. New EPUBs you save there import themselves.
- **Highlights travel with you.** Mark passages while reading, find them on either device, and export any book's highlights (or all of them) to a Markdown file.
- **It reads aloud to you.** Tap Listen and the PC reads the chapter with sentence highlighting, using your browser's voices or neural Microsoft Edge voices when the optional helper is installed.
- **Stats, streaks, and goals.** Reading Wrapped stats, pace, and a finished stamp when you reach the last page. Plus a home-screen Continue widget for one-tap jumping back in.
- **It updates itself.** From 1.0.2 on, new releases download and install in-app on the phone and the PC. No browser trip, no manual unzip.
- **Built for very long books.** Virtualized contents, fast chapter search, and fraction-accurate progress display keep thousand-chapter omnibuses smooth.

## Try it

### On your phone

1. Download the APK from [Releases](https://github.com/Ahmedsh29/ShadowNovels/releases/latest) and sideload it (per-ABI builds plus a universal one; install your device's split, or the universal).
2. Tap **New book** and pick an EPUB or PDF. That's it, you are reading offline.

### On your PC

Grab `shadownovels-pc-<version>.zip` from the same [Releases](https://github.com/Ahmedsh29/ShadowNovels/releases/latest) page, unzip it, and run:

```sh
./run.sh        # serves your library at http://127.0.0.1:8765
```

From a fresh checkout you can skip the zip: `python3 pc/shadownovels.py` does the same thing. Your library defaults to `~/Books/Novels` and sync data lives beside your books in `<library>/.shadownovels/`.

### Pair them (optional, recommended)

1. Open the PC page and look under **More → Pair devices** for a QR code.
2. On the phone, go to **Settings → PC sync**, enable it, and scan that QR. (Typing the address by hand works too, plus the pairing token in its own field.)
3. From then on, position, bookmarks, highlights, fonts, and stats sync in the background whenever both are on your network. Books that exist on only one side can be pulled over on request.

<p align="center">
  <img src="docs/screenshots/pc-library.png" alt="ShadowNovels PC library in the browser" width="640" />
</p>

## Everything it does

### Library and reader (Android)

- Import EPUB and PDF files from storage, or use the watch folder above. Everything works offline.
- Organize by reading status (Reading, On-Hold, Plan to Read, Completed, Dropped, plus custom categories), with smart shelves for Longest, Most highlighted, and Recently finished. Search, sort, and filters included.
- Rename books, change covers, delete from the library. Progress is tracked for every book.
- Reader with light/dark themes, custom fonts, font size controls, chapter list, and text-to-speech.
- Highlights with notes and colors, Markdown export per book or library-wide.
- Custom fonts for the reader, synced both ways with the PC.
- Reading stats and history: level, streak, chapters read, pace, goals, achievements. The snapshot syncs to the PC.
- Continue-reading widget, share-to-import from other apps, and automatic update checks.

### PC web reader

- Browse and read the library in your browser: shelf with list/gallery views, covers, and library-wide chapter search.
- Read-aloud with follow-along highlighting (system voices, or neural Edge voices via the optional `edge-tts` helper).
- Find-in-book search (Ctrl+F), a Highlights drawer with Markdown export, and sync-history restore for earlier positions.
- A scrubbable progress bar, optional two-page spread, resizable sidebar, and pinnable drawers.
- Reading Wrapped, Reading history, and Reading Status drawers, fed by the phone's stats snapshot.
- Add custom fonts from the browser, upload and delete EPUBs by drag and drop, and check for newer releases right from the page (then update in place, above).
- An OPDS catalog at `/opds` for other reading apps, and an installable PWA where the browser supports it.

### Sync, handled for you

- Last-write-wins per record by timestamp, with a stale-push guard so a re-saved old position cannot clobber newer reading.
- Exact intra-chapter position (character offset and fraction) syncs both ways, so phones and the PC resume at the same line.
- Twenty timestamped progress backups sit next to your books in `<library>/.shadownovels/`, restorable from the PC in one click, plus a per-book sync history picker.
- Books sync by content hash, so renaming or moving a file never strands your place. Uploads are deduped by content in both directions.
- Custom fonts, bookmarks, highlights, and the stats snapshot ride along automatically.

## Your data stays yours

Everything lives on your devices. Sync traffic goes only to the PC address you configure, over your LAN or your own VPN such as Tailscale, gated by a pairing token (loopback on the PC itself is trusted without one). There are no bundled online sources, ads, analytics, or telemetry, and the upstream plugin system ships with no sources enabled. Your files stay your files.

<details>
<summary>Building from source</summary>

Requirements: JDK 21 and the Android SDK (platform 36; compileSdk/targetSdk 36) for the app. The PC companion needs Python 3.9 or newer and nothing else; the browser reader uses `epubjs`, bundled into `pc/web/dist` at build time and served by the server itself, so nothing is fetched from a CDN at runtime.

```sh
cd android/shadownovels
printf 'sdk.dir=/path/to/Android/Sdk\n' > local.properties
export JAVA_HOME=/path/to/jdk-21
export ANDROID_HOME=/path/to/Android/Sdk
./gradlew assembleRelease
```

The debug APK lands at `android/shadownovels/app/build/outputs/apk/debug/app-debug.apk`. The first build downloads Gradle and dependencies, and build caches stay inside the project at `android/shadownovels/.gradle-home/`.

For a signed release build, point the release signing config at your keystore with `SIGNING_STORE_FILE`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, and `SIGNING_KEY_PASSWORD` environment variables (or the equivalent `signing.storeFile`, `signing.storePassword`, `signing.keyAlias`, and `signing.keyPassword` properties in `local.properties`), then run `./gradlew assembleRelease`. Release builds produce per-ABI split APKs (armeabi-v7a, arm64-v8a, x86_64) plus a universal APK with all three in one file, and a release published with an APK asset and a matching version tag (for example `v1.0.1`) is what the in-app updater and the PC update check look for.

</details>

<details>
<summary>Project layout and sync API</summary>

```text
.
├── android/shadownovels/        # Android app (NeoQN fork)
├── pc/                          # PC companion server + browser reader (pc/web)
├── sync/                        # Progress record format
└── docs/screenshots/            # README screenshots
```

The phone and the browser talk to the PC companion over a small JSON API. The record shapes and merge rules are documented in [`sync/PROGRESS_FORMAT.md`](sync/PROGRESS_FORMAT.md). LAN calls require the pairing token (`Authorization: Bearer <token>`; `/api/events` and the OPDS feeds also accept `?token=`), loopback is trusted, and `GET /api/info` plus the static web app are public.

- `GET /api/info`: server name/version/port and candidate LAN URLs
- `GET /api/events`: SSE stream of live sync updates
- `GET /api/books`: book list with the progress map
- `GET /api/book?name=`: download an EPUB · `DELETE /api/book?name=`: delete it (and its progress/bookmarks)
- `GET /api/cover?name=`: extracted cover image
- `GET /api/search?q=`: chapter-title search across the library
- `GET /api/progress` · `POST /api/progress`: read / merge progress (last-write-wins by `updatedAt`)
- `GET /api/progress/backups`: timestamped progress snapshots · `GET /api/progress/backup/latest`: newest snapshot · `POST /api/progress/restore`: restore a snapshot
- `GET /api/progress/history?book=`: earlier recorded positions for one book · `POST /api/progress/history/restore`: restore one entry
- `GET /api/bookmarks` · `POST /api/bookmarks`: read / merge bookmarks
- `GET /api/highlights` · `POST /api/highlights`: read / merge highlights
- `GET /api/fonts` · `GET /api/fonts/<name>` · `POST /api/fonts?name=`: list / fetch / upload fonts
- `GET /api/stats` · `POST /api/stats`: phone reading-stats snapshot (read / upload)
- `GET /api/tts/status` · `POST /api/tts/synthesize`: neural-TTS availability and speech synthesis via `edge-tts`
- `GET /api/update-check`: latest GitHub release vs this server's version · `POST /api/update-apply`: download and apply it in place, then restart
- `POST /api/upload?name=`: upload an EPUB to the library
- `GET /opds` · `GET /opds/books` · `GET /opds/search?q=`: OPDS catalog feeds

</details>

## Credits

ShadowNovels is based on the work of:

- [ShadyTeal2/QuickNovel-Enhanced (NeoQN)](https://github.com/ShadyTeal2/QuickNovel-Enhanced): the immediate upstream fork this project was built from.
- [LagradOst/QuickNovel](https://github.com/LagradOst/QuickNovel): the original QuickNovel project.

Thanks to the upstream authors and contributors.

## License

ShadowNovels is free software, licensed under the GNU General Public License version 3 (GPL-3.0). See [`LICENSE`](LICENSE) for the full text.

The complete corresponding source for any release APK is this repository, at the tag the release was built from.

Bundled third-party components keep their own licenses, included with them where required: for example the `me/ag2s` library code under LGPL-3.0 (`android/shadownovels/app/src/main/java/me/ag2s/LICENSE`), the vendored SafeFile (GPL-3.0) and UniFile (Apache-2.0) sources (see the `LICENSE` files next to them in-tree), the vendored browser libraries in `pc/vendor/` (epub.js under GPL-3.0; JSZip under MIT or GPL-3.0, see its file header), and the bundled fonts under their own licenses.

The GPL does not grant any rights in the ShadowNovels name or artwork.
