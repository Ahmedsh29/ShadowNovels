# Product

<!-- impeccable:product-schema 1 -->

Written by `impeccable init` without an interview, at the owner's explicit
direction ("do whatever you want", 2026-12-08). Facts below are inferred from
repository evidence (`CONTEXT.md`, `android/shadownovels/PRODUCT.md`, README,
sync format docs, specs in `docs/`); inferred/unconfirmed items are marked.

## Platform

adaptive

## Users

One reader — the owner. Mostly at night on a phone in long reading sessions
(hundreds to thousands of chapters), and at a PC browser on the same LAN
(inferred: same single user on both platforms, per the sync design). Technical
enough to sideload an APK,
import EPUB/PDF files from device storage, and set a PC sync address.

## Product Purpose

ShadowNovels is a private, offline-first EPUB/PDF reader: an Android app with a
local library, plus a PC companion (local Python server + web reader) serving
the same library folder. Reading position must survive restarts and mirror
between phone and PC over the LAN. Success means: the book is where you left
it, on either device, with no account and no service in between.

## Positioning

The library folder on your own machine is the source of truth. Books arrive
by importing local files, by share-sheet import, or by downloading from the
PC companion; sync is a flat progress file exchanged directly
between the user's phone and PC (last-write-wins by timestamp), with no cloud
database, account system, remote catalog, or telemetry. A neighboring product
could copy the reader, but not this mechanism without becoming a service.

## Operating Context

- Android: sideloaded per-ABI split release APKs (plus a universal APK),
  offline; library is the home surface; books arrive by importing from
  device storage, by share-sheet import, or by downloading from the PC.
- PC: browser UI served by `pc/shadownovels.py` from the library folder
  (default `~/Books/Novels`), reachable on LAN/Tailscale; phone pairs by QR
  code (URL + pairing token) or by entering the URL and token separately.
- Long compilations (3,500+ chapters in one file) are the norm, so scanning
  and jumping inside a book are core reading work, not edge cases.

## Capabilities and Constraints

- Android: native fork (NeoQN/QuickNovel) under `android/shadownovels/`;
  Jetpack Compose plus a few XML/AppCompat surfaces; Material 3 structure.
  ShadowNovels-specific sync lives in `.../quicknovel/shadowsync/`.
- PC: Python server owns `/api/*` and the `progress.json` sidecar; the reader
  UI is a Vite + React + TypeScript + Tailwind app in `pc/web/` whose build
  output the server serves. Live updates via SSE (`/api/events`) with polling
  fallback; atomic progress writes.
- Sync contract: per-book progress record keyed by content-hash Book ID
  (`b_` + first 16 hex of SHA-256; legacy filename slugs resolve through
  the PC's alias map), last-write-wins by `updatedAt`
  (`sync/PROGRESS_FORMAT.md`).
- No cloud, no accounts, no ads, no telemetry, no online sources.
- Undecided (inferred from absence, not confirmed): no published release
  cadence or store presence; the Android app is sideload-only today.

## Brand Commitments

- Name: ShadowNovels on both platforms.
- Private and offline-first is a product commitment, not a feature toggle:
  nothing leaves the user's LAN except progress exchanged with their own PC.
- Dark reading at night is the primary scene; a light scheme must exist and
  be real (Android). PC companion is dark-first (inferred from its theme).

## Evidence on Hand

- `CONTEXT.md` — domain vocabulary (Library, Book ID, LAN sync).
- `android/shadownovels/PRODUCT.md` — Android-specific product record this
  file generalizes.
- `sync/PROGRESS_FORMAT.md` — the progress record contract.
- `docs/screenshots/` — library/splash captures.
- Absences future work must not fabricate: no testimonials, user counts,
  ratings, benchmarks, pricing, or press. There are none.

## Product Principles

1. Local first: the library folder and the phone's imported files are the
   product; nothing requires a service to be useful.
2. Position is sacred: reading position survives restarts and syncs between
   devices; losing place is the worst failure.
3. Long books are the norm: scanning, searching, and jumping inside a
   3,500-chapter compilation must be first-class on both platforms.
4. One private user: no accounts, ads, telemetry, or social surfaces; trust
   comes from the data never leaving the LAN.
5. Native conventions: Material 3 on Android, standard web semantics on PC;
   brand expresses through theme and type, not invented controls.

## Accessibility & Inclusion

Standard: WCAG 2.2 AA for the PC web reader (2026-12 audit; drawer semantics,
focus management, and live status fixed then). Android: text contrast must
meet AA in both light and dark schemes, touch targets follow Material
minimums (48dp targeted). No product-specific user needs beyond AA have been
confirmed (inferred).
