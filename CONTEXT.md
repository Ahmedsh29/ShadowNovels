# ShadowNovels Context

Domain vocabulary and boundaries for ShadowNovels. This is a stub; expand it when terms or decisions are resolved (see `/domain-modeling`).

## Product

- **ShadowNovels**: Private, offline-first EPUB/PDF reader project.
- **Android app**: NeoQN/QuickNovel-based Android reader in `android/shadownovels/`.
- **PC companion**: Local Python web reader + LAN sync server in `pc/`.
- **Library**: Folder containing `.epub` files (PC default: `~/Books/Novels`).

## Sync

- **Progress record**: Per-book reading position payload synced between phone and PC (`sync/PROGRESS_FORMAT.md`).
- **Book ID**: Normalized filename stem used as the stable cross-device book key.
- **LAN sync**: Phone pushes/pulls progress to the PC companion over the local network; no cloud service.

## Boundaries

- Android reader code is a forked codebase under `android/shadownovels/`; ShadowNovels-specific sync lives in `android/shadownovels/app/src/main/java/com/lagradost/quicknovel/shadowsync/`.
- PC companion is the small Python server/UI under `pc/`.
- Decisions belong in `docs/adr/`.
