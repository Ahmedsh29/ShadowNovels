# Product

**ShadowNovels** — an offline-first novel library and reader for Android.

## What it is

A local reading app. The reader imports EPUB/PDF files from the device, keeps them
in a library with reading status and progress, and opens them in a paginated reader
with themes, fonts, TTS, bookmarks, and dictionary lookup. A companion PC app
(served by the same project) mirrors reading position over the LAN.

## Who uses it

One reader, mostly at night, on a phone, in long sessions (hundreds to thousands of
chapters). They sideload the APK; there is no store listing, no account, no ads, no
telemetry. They are technical enough to import files and set a sync address.

## Truths the UI must not break

- Everything works offline; the library is the home surface.
- Import is the only way books arrive: EPUB or PDF from device storage.
- Long chapter lists are the norm (3,500+ chapters), so scanning and jumping matter.
- Reading position must survive app restarts and sync with the PC.
- Dark reading at night is the primary scene; a light scheme must exist and be real.
- No online sources, no search of remote catalogs, no social surfaces.

## Constraints

- Native Android, Jetpack Compose + a few XML/AppCompat surfaces (main activity
  chrome, preference sub-screens, splash).
- Material 3 structure and Android conventions apply; brand shows through theme,
  type, shape, and motion.
- Debug build, minSdk 21, targetSdk 34.

## Assumptions made without an interview

- The owner wants a full visual replacement, not a refinement (stated in chat).
- Existing features stay; only their presentation changes.
- Light and dark both ship; dark stays the default because the main scene is night
  reading.
