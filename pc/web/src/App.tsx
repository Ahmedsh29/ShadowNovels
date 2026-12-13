import { useEffect, useMemo, useRef, useState, type CSSProperties } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import ePub, { Book as EpubBook, Rendition } from "epubjs";
import {
  ArrowsClockwiseIcon, BookOpenTextIcon, BooksIcon, CaretLeftIcon, CaretRightIcon, ChartBarIcon, ClockCounterClockwiseIcon, CornersInIcon, CornersOutIcon,
  DotsThreeIcon, HighlighterIcon, KeyboardIcon, ListMagnifyingGlassIcon, MagnifyingGlassIcon, PaletteIcon, PauseIcon, PlayIcon, QrCodeIcon, SealCheckIcon, UploadSimpleIcon, XIcon,
  IconContext,
} from "@phosphor-icons/react";
import { AppearanceDrawer, ContentsDrawer, FindDrawer, HelpDialog, HighlightsDrawer, HistoryDrawer, LibrarySearchDrawer, PairingDrawer, StatsDrawer, type ContentsRow, type FindHit, type TocItem } from "./drawers";
import { Sidebar } from "./sidebar";
import {
  api, bookLabel, clamp, connectionLabel, defaultPrefs, fmtWhen, isEditableTarget, loadPrefs,
  makeProgressRecord, pageToken, pctLabel, pctValue, pickBestUrl, recMeta, savePrefs, sortBooks, splitSentences, statusFromError, subscribeEvents,
  type Book, type HighlightRec, type ProgressRec, type ReaderPrefs, type ShelfFilter, type SortMode,
  useAnimatedOpen,
} from "./main";

type Loc = { start?: { cfi?: string; href?: string; location?: number; percentage?: number } };

function uploadWithProgress(file: File, onPct: (pct: number) => void): Promise<boolean> {
  return new Promise((resolve) => {
    const xhr = new XMLHttpRequest();
    xhr.open("POST", `/api/upload?name=${encodeURIComponent(file.name)}`);
    const tok = pageToken();
    if (tok) xhr.setRequestHeader("Authorization", `Bearer ${tok}`);
    xhr.upload.onprogress = (e) => { if (e.lengthComputable) onPct(Math.round((e.loaded / e.total) * 100)); };
    xhr.onload = () => resolve(xhr.status >= 200 && xhr.status < 300);
    xhr.onerror = () => resolve(false);
    xhr.send(file);
  });
}

const HL_FILLS: Record<string, string> = {
  yellow: "#ffd54d",
  green: "#81c784",
  blue: "#64b5f6",
  pink: "#f48fb1",
};

const THEME_BGS: Record<ReaderPrefs["theme"], string> = { paper: "#EFE6D5", sepia: "#E7D8BE", dark: "#171513" };

const FONT_STACKS: Record<string, string> = {
  serif: '"Newsreader","Iowan Old Style","Palatino Linotype",Georgia,serif',
  sans: 'system-ui,-apple-system,"Segoe UI",Roboto,"Helvetica Neue",Arial,sans-serif',
  mono: 'ui-monospace,"SF Mono",Menlo,Consolas,"Liberation Mono",monospace',
};

function applyTheme(rendition: Rendition | null, prefs: ReaderPrefs) {
  if (!rendition) return;
  const themes = {
    paper: { bg: "#EFE6D5", fg: "#1A1612", link: "#6E6353" },
    sepia: { bg: "#E7D8BE", fg: "#2A2118", link: "#7A6248" },
    dark: { bg: "#171513", fg: "#E7DDCC", link: "#A89E8E" },
  } as const;
  const t = themes[prefs.theme];
  const fontStack = FONT_STACKS[prefs.fontFamily] || '"ShadowCustom","Iowan Old Style",Palatino,Georgia,serif';
  (rendition as any).themes.default({
    body: {
      background: t.bg, color: t.fg, padding: "28px 56px !important",
      "line-height": String(prefs.lineHeight), "font-size": `${prefs.fontSize}px`,
      "font-family": fontStack,
      "max-width": `${prefs.width}px`, margin: "0 auto",
    },
    p: { "margin-bottom": "1em" }, a: { color: t.link }, img: { "max-width": "100%", height: "auto" },
  });
}

export function App() {
  const qc = useQueryClient();
  const booksQ = useQuery({ queryKey: ["books"], queryFn: api.books });
  const bookmarksQ = useQuery({ queryKey: ["bookmarks"], queryFn: api.bookmarks });
  const infoQ = useQuery({ queryKey: ["info"], queryFn: api.info });
  const fontsQ = useQuery({ queryKey: ["fonts"], queryFn: api.fonts });
  const highlightsQ = useQuery({ queryKey: ["highlights"], queryFn: api.highlights });
  const [search, setSearch] = useState("");
  const [sort, setSort] = useState<SortMode>("recent");
  const [shelfFilter, setShelfFilter] = useState<ShelfFilter>("all");
  const [confirmDeleteId, setConfirmDeleteId] = useState<string | null>(null);
  const [coverFailed, setCoverFailed] = useState<Record<string, boolean>>({});
  const [helpOpen, setHelpOpen] = useState(false);
  const [isFullscreen, setIsFullscreen] = useState(false);
  const [globalQ, setGlobalQ] = useState("");
  const [current, setCurrent] = useState<Book | null>(null);
  const [status, setStatus] = useState("Ready.");
  const [syncNote, setSyncNote] = useState("Ready");
  const [lastEventAt, setLastEventAt] = useState<number | null>(null);
  const [online, setOnline] = useState(navigator.onLine);
  const [sidebarOpen, setSidebarOpen] = useState(false);
  const [sidebarResizing, setSidebarResizing] = useState(false);
  const [tocOpen, setTocOpen] = useState(() => loadPrefs().pinnedDrawer === "toc");
  const [tocQuery, setTocQuery] = useState("");
  const [appearanceOpen, setAppearanceOpen] = useState(() => loadPrefs().pinnedDrawer === "appearance");
  const [pairingOpen, setPairingOpen] = useState(false);
  const [findOpen, setFindOpen] = useState(false);
  const [findQuery, setFindQuery] = useState("");
  const [findResults, setFindResults] = useState<FindHit[]>([]);
  const [findProgress, setFindProgress] = useState("");
  const [findSearching, setFindSearching] = useState(false);
  const [highlightsOpen, setHighlightsOpen] = useState(false);
  const [librarySearchOpen, setLibrarySearchOpen] = useState(false);
  const [pendingSel, setPendingSel] = useState<{ cfiRange: string; text: string } | null>(null);
  const [noteDraft, setNoteDraft] = useState("");
  const [prefs, setPrefs] = useState<ReaderPrefs>(loadPrefs());
  const tocAnim = useAnimatedOpen(tocOpen);
  const appearanceAnim = useAnimatedOpen(appearanceOpen);
  const pairingAnim = useAnimatedOpen(pairingOpen);
  const [historyOpen, setHistoryOpen] = useState(false);
  const [statsOpen, setStatsOpen] = useState(false);
  const historyAnim = useAnimatedOpen(historyOpen);
  const statsAnim = useAnimatedOpen(statsOpen);
  const backupsQ = useQuery({ queryKey: ["progress-backups"], queryFn: api.progressBackups, enabled: pairingOpen });
  const findAnim = useAnimatedOpen(findOpen);
  const highlightsAnim = useAnimatedOpen(highlightsOpen);
  const librarySearchAnim = useAnimatedOpen(librarySearchOpen);
  const [toc, setToc] = useState<TocItem[]>([]);
  const [chapter, setChapter] = useState("No chapter");
  const [currentPath, setCurrentPath] = useState<string | null>(null);
  const [error, setError] = useState("");
  const [loadingBook, setLoadingBook] = useState(false);
  const [chromeVisible, setChromeVisible] = useState(true);
  const [dragActive, setDragActive] = useState(false);
  const [moreOpen, setMoreOpen] = useState(false);

  const viewerRef = useRef<HTMLDivElement | null>(null);
  const lastToggleRef = useRef<HTMLButtonElement | null>(null);
  const tocDrawerRef = useRef<HTMLElement | null>(null);
  const appearanceDrawerRef = useRef<HTMLElement | null>(null);
  const pairingDrawerRef = useRef<HTMLElement | null>(null);
  const findDrawerRef = useRef<HTMLElement | null>(null);
  const historyDrawerRef = useRef<HTMLElement | null>(null);
  const statsDrawerRef = useRef<HTMLElement | null>(null);
  const highlightsDrawerRef = useRef<HTMLElement | null>(null);
  const librarySearchDrawerRef = useRef<HTMLElement | null>(null);
  const appliedHlRef = useRef<Set<string>>(new Set());
  const findSeqRef = useRef(0);
  const currentHrefRef = useRef<string | null>(null);
  const searchInputRef = useRef<HTMLInputElement | null>(null);
  const uploadInputRef = useRef<HTMLInputElement | null>(null);
  const helpBtnRef = useRef<HTMLButtonElement | null>(null);
  const helpRef = useRef<HTMLDivElement | null>(null);
  const targetHrefRef = useRef<string | null>(null);
  const openSeqRef = useRef(0);
  const bookRef = useRef<EpubBook | null>(null);
  const renditionRef = useRef<Rendition | null>(null);
  const saveTimer = useRef<number | null>(null);
  const lastLocalNavAt = useRef(0);
  const lastAppliedRemoteAt = useRef(0);
  const pendingPhonePercent = useRef<number | null>(null);
  const locationsReady = useRef(false);
  const chromeTimerRef = useRef<number | null>(null);
  const currentRef = useRef<Book | null>(null);
  currentRef.current = current;
  const booksRef = useRef<Book[]>([]);
  const scrubbingRef = useRef(false);
  const restoredByHrefRef = useRef(false);
  const prefsRef = useRef(prefs);
  prefsRef.current = prefs;

  // First relocated-save after opening a book is suppressed when the
  // position is unchanged vs the loaded record, so merely opening the
  // reader cannot mint a fresh timestamp over a newer phone position
  // read while the phone was unreachable (e.g. VPN-blocked LAN).
  const openSaveGuardRef = useRef<{ bookId: string | null; done: boolean }>({ bookId: null, done: true });

  // --- PC TTS (spec #51 / backlog #17) ---
  const [ttsState, setTtsState] = useState<"off" | "playing" | "paused">("off");
  const [ttsNotice, setTtsNotice] = useState<string | null>(null);
  const [updateNotice, setUpdateNotice] = useState<{ version: string; url: string } | null>(null);
  const [updateBusy, setUpdateBusy] = useState(false);
  const [updateError, setUpdateError] = useState<string | null>(null);
  const [ttsVoices, setTtsVoices] = useState<SpeechSynthesisVoice[]>([]);
  const [edgeAvailable, setEdgeAvailable] = useState(false);
  const [edgeVoices, setEdgeVoices] = useState<string[]>([]);
  const [, setTtsTick] = useState(0);
  const ttsRef = useRef<{
    active: boolean; advancing: boolean; token: number; errStreak: number;
    sentences: string[]; idx: number; section: any; hlCfi: string | null; href: string | null; emptyRetries: number;
    engine: string; audio: HTMLAudioElement | null; edgeCache: Map<number, Promise<string>>;
  }>({ active: false, advancing: false, token: 0, errStreak: 0, sentences: [], idx: 0, section: null, hlCfi: null, href: null, emptyRetries: 0, engine: "", audio: null, edgeCache: new Map() });

  useEffect(() => {
    const synth = window.speechSynthesis;
    if (!synth) return;
    const load = () => setTtsVoices(synth.getVoices());
    load();
    synth.addEventListener?.("voiceschanged", load);
    return () => synth.removeEventListener?.("voiceschanged", load);
  }, []);

  // GitHub release update check (server-side cached); banner until dismissed.
  useEffect(() => {
    let live = true;
    api.updateCheck().then((r) => {
      if (!live || !r.newer || !r.latest || !r.url) return;
      const version = r.latest.replace(/^v/i, "");
      try {
        if (localStorage.getItem("shadow_update_dismissed") === version) return;
      } catch {}
      setUpdateNotice({ version, url: r.url as string });
    }).catch(() => {});
    return () => { live = false; };
  }, []);

  // In-app PC update: the server downloads the release zip, replaces its
  // own folder, and re-execs itself. The apply call may be cut off by the
  // restart; polling /api/info until it answers is the real success signal.
  async function applyPcUpdate() {
    if (updateBusy) return;
    setUpdateBusy(true); setUpdateError(null);
    setStatus(`Updating ShadowNovels to ${updateNotice?.version ?? ""}…`);
    try { await api.applyUpdate(); } catch { /* connection drop on restart is expected */ }
    for (let i = 0; i < 30; i++) {
      await new Promise((res) => window.setTimeout(res, 1000));
      try {
        await api.info();
        window.location.reload();
        return;
      } catch {}
    }
    setUpdateBusy(false);
    setUpdateError("Update files are in place, but the server did not come back. Restart the companion (close and relaunch it), then reload this page.");
  }

  // Neural Edge voices via the PC server (when edge-tts is installed there):
  // preferred default so Listen doesn't sound robotic where available.
  useEffect(() => {
    let live = true;
    api.ttsStatus().then((st) => {
      if (!live || !st.available || !st.voices?.length) return;
      setEdgeAvailable(true);
      setEdgeVoices(st.voices);
      if (!prefsRef.current.ttsVoice) {
        setPrefs((prev) => (prev.ttsVoice ? prev : { ...prev, ttsVoice: `edge:${st.voices[0]}` }));
      }
    }).catch(() => {});
    return () => { live = false; };
  }, []);

  const books = booksQ.data?.books || [];
  booksRef.current = books;
  const progress = booksQ.data?.progress?.books || {};
  const bookmarks = bookmarksQ.data?.books || {};
  const highlightCounts = useMemo(() => {
    const counts: Record<string, number> = {};
    for (const r of Object.values(highlightsQ.data?.highlights || {})) {
      if (!r.deleted) counts[r.bookId] = (counts[r.bookId] || 0) + 1;
    }
    return counts;
  }, [highlightsQ.data]);
  const items = useMemo(() => sortBooks(books, progress, search, sort, shelfFilter, bookmarks, highlightCounts), [books, progress, search, sort, shelfFilter, bookmarks, highlightCounts]);
  const currentRec = current ? progress[current.id] : undefined;
  const pct = pctValue(currentRec);
  const finished = !!current && (currentRec?.percent || 0) >= 0.995;
  // The stamp presses only on an in-session crossing into finished, after the
  // book has loaded. Opening an already-finished book shows it settled.
  const [stampAnimate, setStampAnimate] = useState(false);
  const stampBookRef = useRef<string | null>(null);
  const prevFinishedRef = useRef(false);
  useEffect(() => {
    if (!current) { stampBookRef.current = null; prevFinishedRef.current = false; setStampAnimate(false); return; }
    if (stampBookRef.current !== current.id) {
      stampBookRef.current = current.id;
      prevFinishedRef.current = finished;
      setStampAnimate(false);
      return;
    }
    if (finished && !prevFinishedRef.current && !loadingBook) setStampAnimate(true);
    if (!finished) setStampAnimate(false);
    prevFinishedRef.current = finished;
  }, [current, finished, loadingBook]);
  const syncStatus = useMemo(() => {
    let lastPhoneAt: number | null = null;
    let lastPcAt: number | null = null;
    let phoneCount = 0;
    let pcCount = 0;
    for (const rec of Object.values(progress)) {
      if (!rec?.updatedAt) continue;
      if (rec.device && rec.device !== "pc") { phoneCount++; lastPhoneAt = Math.max(lastPhoneAt || 0, rec.updatedAt); }
      else if (rec.device === "pc") { pcCount++; lastPcAt = Math.max(lastPcAt || 0, rec.updatedAt); }
    }
    return { lastPhoneAt, lastPcAt, phoneCount, pcCount };
  }, [progress]);
  const globalSearchQ = useQuery({
    queryKey: ["chapter-search", globalQ.trim()],
    queryFn: () => api.searchChapters(globalQ.trim()),
    enabled: globalQ.trim().length >= 2,
  });
  const globalResults = globalSearchQ.data?.results || [];
  // Identity by href, not label text: this EPUB's NCX subitem labels are
  // blank/duplicated, so label matching marks the first TOC entry current for
  // every chapter. Hrefs are exact on both devices (see resolveSpineHref).
  const isCurrentToc = (item: TocItem) => {
    if (!currentPath) return false;
    const key = (h: string) => h.split("#")[0].replace(/^\.\//, "").replace(/^\//, "").replace(/^EPUB\//, "");
    const a = key(item.href); const b = key(currentPath);
    return a === b || a.endsWith("/" + b) || b.endsWith("/" + a) || a.split("/").pop() === b.split("/").pop();
  };
  const navLabel = (it: TocItem): string => {
    const nav = (bookRef.current as any)?.navigation;
    const raw = String(nav?.get?.(it.href)?.label || it.label || "").trim();
    if (raw) return raw;
    return (it.href.split("/").pop() || it.href).replace(/\.x?html?$/i, "").replace(/_/g, " ").trim();
  };
  const tocRows = useMemo<ContentsRow[]>(() => {
    const q = tocQuery.trim().toLowerCase();
    const matches = (it: TocItem) => !q || navLabel(it).toLowerCase().includes(q) || it.href.toLowerCase().includes(q);
    const rows: ContentsRow[] = [];
    let flat = 0;
    for (const it of toc) {
      if (it.subitems?.length) {
        const subs = it.subitems;
        flat += subs.length;
        const matched = subs.filter(matches);
        if (matched.length) {
          rows.push({ kind: "group", label: navLabel(it), count: subs.length });
          for (const s of matched) {
            rows.push({ kind: "chapter", item: s, num: subs.indexOf(s) + 1, label: navLabel(s) });
          }
        }
      } else {
        if (matches(it)) rows.push({ kind: "chapter", item: it, num: flat + 1, label: navLabel(it) });
        flat++;
      }
    }
    return rows;
  }, [toc, tocQuery]);
  const totalChapters = useMemo(() => toc.reduce((n, i) => n + (i.subitems?.length ? i.subitems.length : 1), 0), [toc]);
  // Displayed chapter number: parsed from the current entry's label when it
  // carries one ("Chapter 9 …" — TOC position runs ahead of the printed
  // number when title pages are entries too), else the flat TOC position.
  const currentChapter = useMemo(() => {
    let flat = 0;
    const found = (item: TocItem) => {
      const m = navLabel(item).match(/chapter\s+(\d+)/i);
      return { idx: flat, no: m ? parseInt(m[1], 10) : flat + 1 };
    };
    for (const it of toc) {
      if (it.subitems?.length) {
        for (const s of it.subitems) { if (isCurrentToc(s)) return found(s); flat++; }
      } else {
        if (isCurrentToc(it)) return found(it);
        flat++;
      }
    }
    return { idx: -1, no: -1 };
  }, [toc, currentPath]);

  const saveMut = useMutation({
    mutationFn: (rec: ProgressRec) => api.saveProgress(rec),
    onSuccess: (data) => {
      qc.setQueryData(["books"], (old: any) => old ? { ...old, progress: data } : old);
      setSyncNote("Saved");
      window.setTimeout(() => setSyncNote((s) => (s === "Saved" ? "Ready" : s)), 1500);
    },
    onError: (e) => setStatus("Save failed: " + statusFromError(e)),
  });

  const bookmarkMut = useMutation({
    mutationFn: (rec: { id: string; name: string; bookmarkType: number }) =>
      api.saveBookmarks([{ ...rec, updatedAt: Date.now(), device: "pc" }]),
    onSuccess: (data) => qc.setQueryData(["bookmarks"], data),
    onError: (e) => setStatus("Bookmark failed: " + statusFromError(e)),
  });

  const deleteMut = useMutation({
    mutationFn: (name: string) => api.deleteBook(name),
    onSuccess: (_data, name) => {
      openSeqRef.current++;
      if (saveTimer.current) { window.clearTimeout(saveTimer.current); saveTimer.current = null; }
      setConfirmDeleteId(null);
      void qc.invalidateQueries({ queryKey: ["books"] });
      void qc.invalidateQueries({ queryKey: ["bookmarks"] });
      if (current?.name === name) {
        try { bookRef.current?.destroy(); } catch {}
        bookRef.current = null; renditionRef.current = null;
        if (viewerRef.current) viewerRef.current.innerHTML = "";
        setCurrent(null); setToc([]); setChapter("No chapter"); setCurrentPath(null);
      }
      setStatus(`Deleted ${bookLabel(name)}.`);
    },
    onError: (e) => setStatus("Delete failed: " + statusFromError(e)),
  });

  useEffect(() => {
    savePrefs(prefs);
    applyTheme(renditionRef.current, prefs);
    injectCustomFont(renditionRef.current, prefs.fontFamily);
  }, [prefs]);

  // Auto-hide header/progress/footer while reading (wake on any input).
  useEffect(() => {
    if (!prefs.autoHideChrome) { setChromeVisible(true); return; }
    const wake = () => {
      setChromeVisible(true);
      if (chromeTimerRef.current) window.clearTimeout(chromeTimerRef.current);
      chromeTimerRef.current = window.setTimeout(() => { if (currentRef.current) setChromeVisible(false); }, 2500);
    };
    wake();
    window.addEventListener("mousemove", wake);
    window.addEventListener("keydown", wake);
    window.addEventListener("touchstart", wake, { passive: true });
    return () => {
      window.removeEventListener("mousemove", wake);
      window.removeEventListener("keydown", wake);
      window.removeEventListener("touchstart", wake);
      if (chromeTimerRef.current) window.clearTimeout(chromeTimerRef.current);
    };
  }, [prefs.autoHideChrome]);

  // Drag & drop EPUBs anywhere in the window to add them to the library.
  useEffect(() => {
    let depth = 0;
    const hasFiles = (e: DragEvent) => [...(e.dataTransfer?.types || [])].includes("Files");
    const onEnter = (e: DragEvent) => { if (hasFiles(e)) { depth++; setDragActive(true); } };
    const onLeave = () => { depth--; if (depth <= 0) { depth = 0; setDragActive(false); } };
    const onOver = (e: DragEvent) => { if (hasFiles(e)) e.preventDefault(); };
    const onDrop = (e: DragEvent) => {
      e.preventDefault();
      depth = 0;
      setDragActive(false);
      if (e.dataTransfer?.files?.length) void onUploadFiles(e.dataTransfer.files);
    };
    window.addEventListener("dragenter", onEnter);
    window.addEventListener("dragleave", onLeave);
    window.addEventListener("dragover", onOver);
    window.addEventListener("drop", onDrop);
    return () => {
      window.removeEventListener("dragenter", onEnter);
      window.removeEventListener("dragleave", onLeave);
      window.removeEventListener("dragover", onOver);
      window.removeEventListener("drop", onDrop);
    };
  }, []);
  useEffect(() => {
    const on = () => setOnline(true); const off = () => setOnline(false);
    window.addEventListener("online", on); window.addEventListener("offline", off);
    return () => { window.removeEventListener("online", on); window.removeEventListener("offline", off); };
  }, []);

  useEffect(() => {
    return subscribeEvents(() => { setLastEventAt(Date.now()); void qc.invalidateQueries({ queryKey: ["books"] }); },
      () => { setLastEventAt(Date.now()); void qc.invalidateQueries({ queryKey: ["books"] }); },
      () => { void qc.invalidateQueries({ queryKey: ["bookmarks"] }); },
      () => { void qc.invalidateQueries({ queryKey: ["highlights"] }); });
  }, [qc]);

  useEffect(() => {
    const id = window.setInterval(() => { if (current && !document.hidden) void qc.invalidateQueries({ queryKey: ["books"] }); }, 10000);
    const onVis = () => { if (!document.hidden && current) void qc.invalidateQueries({ queryKey: ["books"] }); };
    const onFocus = () => { if (current) void qc.invalidateQueries({ queryKey: ["books"] }); };
    document.addEventListener("visibilitychange", onVis); window.addEventListener("focus", onFocus);
    return () => { window.clearInterval(id); document.removeEventListener("visibilitychange", onVis); window.removeEventListener("focus", onFocus); };
  }, [qc, current]);

  useEffect(() => {
    if (!current) return;
    const rec = progress[current.id];
    if (!rec || !rec.updatedAt) return;
    const remoteNewer = rec.updatedAt > (lastLocalNavAt.current || 0) && rec.device && rec.device !== "pc";
    const idle = Date.now() - (lastLocalNavAt.current || 0) > 3000;
    if (remoteNewer && idle && rec.updatedAt !== lastAppliedRemoteAt.current) {
      void displayRec(rec).then((ok) => {
        if (ok) { lastAppliedRemoteAt.current = rec.updatedAt || 0; setStatus(`Synced from phone · ${pctLabel(rec)}`); }
      });
    }
  }, [progress, current]);

  useEffect(() => {
    const on = () => setIsFullscreen(Boolean(document.fullscreenElement));
    document.addEventListener("fullscreenchange", on);
    return () => document.removeEventListener("fullscreenchange", on);
  }, []);

  useEffect(() => { if (helpOpen) helpRef.current?.querySelector<HTMLElement>("button")?.focus(); }, [helpOpen]);

  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      if (isEditableTarget(e.target)) return;
      if (e.key === "Escape") {
        if (helpOpen) { setHelpOpen(false); helpBtnRef.current?.focus(); }
        else { closeDrawers(); setSidebarOpen(false); setFindOpen(false); setHighlightsOpen(false); setLibrarySearchOpen(false); setMoreOpen(false); }
        return;
      }
      if (e.key === "?") { e.preventDefault(); setHelpOpen((v) => !v); return; }
      if (e.key === "/") { e.preventDefault(); setSidebarOpen(true); requestAnimationFrame(() => searchInputRef.current?.focus()); return; }
      const key = e.key.toLowerCase();
      if ((e.ctrlKey || e.metaKey) && key === "b") {
        e.preventDefault();
        setPrefs((prev) => ({ ...prev, sidebarMode: prev.sidebarMode === "open" ? "rail" : "open" }));
        return;
      }
      if ((e.ctrlKey || e.metaKey) && key === "f" && renditionRef.current) {
        e.preventDefault();
        setFindOpen(true); setTocOpen(false); setAppearanceOpen(false); setPairingOpen(false);
        return;
      }
      if (key === "f" && !e.metaKey && !e.ctrlKey && !e.altKey) { void toggleFullscreen(); return; }
      if (key === "t") { toggleDrawer("toc"); return; }
      if (e.key === "[") { stepChapter(-1); return; }
      if (e.key === "]") { stepChapter(1); return; }
      // Let focused buttons activate natively on Space (click fires on keyup);
      // handling it here too would turn a page twice.
      if (e.key === " " && (e.target as HTMLElement | null)?.tagName === "BUTTON") return;
      if (!renditionRef.current) return;
      if (e.key === "ArrowLeft" || e.key === "PageUp") { e.preventDefault(); lastLocalNavAt.current = Date.now(); renditionRef.current.prev(); }
      if (e.key === "ArrowRight" || e.key === "PageDown" || e.key === " ") { e.preventDefault(); lastLocalNavAt.current = Date.now(); renditionRef.current.next(); }
    };
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [toc, chapter, helpOpen]);

  useEffect(() => {
    if (!booksQ.data) return;
    if (current) return;
    const entries = Object.values(booksQ.data.progress?.books || {});
    entries.sort((a, b) => (b.updatedAt || 0) - (a.updatedAt || 0));
    const last = entries[0];
    const found = last ? booksQ.data.books.find((b) => b.id === last.id || b.name === last.name) : null;
    if (found) void openBook(found);
    else if (booksQ.data.books.length === 1) void openBook(booksQ.data.books[0]);
  }, [booksQ.data]);

  async function toggleFullscreen() {
    try {
      if (document.fullscreenElement) await document.exitFullscreen();
      else await document.documentElement.requestFullscreen();
    } catch { setStatus("Fullscreen unavailable in this browser."); }
  }

  function stepChapter(dir: 1 | -1) {
    const rendition = renditionRef.current;
    if (!rendition) return;
    lastLocalNavAt.current = Date.now();
    const flatToc = toc.flatMap((t) => (t.subitems?.length ? t.subitems : [t]));
    const idx = flatToc.findIndex((t) => isCurrentToc(t));
    const target = idx >= 0 ? flatToc[idx + dir] : undefined;
    if (target) void rendition.display(target.href);
    else if (dir > 0) rendition.next();
    else rendition.prev();
  }

  function ttsClearHighlight() {
    const t = ttsRef.current;
    if (!t.hlCfi) return;
    try {
      const doc = (renditionRef.current as any)?.getContents?.()?.[0]?.document;
      ttsUnwrap(doc);
    } catch {}
    t.hlCfi = null;
  }

  function stopTts() {
    const t = ttsRef.current;
    t.token++;
    t.active = false;
    t.advancing = false;
    t.sentences = [];
    t.idx = 0;
    t.engine = "";
    if (t.audio) { try { t.audio.pause(); t.audio.removeAttribute("src"); t.audio.load(); } catch {} }
    try { window.speechSynthesis?.cancel(); } catch {}
    ttsClearHighlight();
    setTtsState("off");
  }

  // Wrap the sentence's DOM range in <span class="tts-hl"> directly in the
  // rendered contents (epubjs annotation attachment proved unreliable for
  // spine-section CFIs here). Whitespace-normalized text walk locates the
  // range across text nodes/inline tags.
  function ttsDomRange(doc: Document, sentenceRaw: string): Range | null {
    if (!doc?.body) return null;
    const sentence = sentenceRaw.replace(/\s+/g, " ").trim().toLowerCase();
    if (!sentence) return null;
    const walker = doc.createTreeWalker(doc.body, 4 /* NodeFilter.SHOW_TEXT */);
    let norm = "";
    const indexMap: { node: Text; raw: number }[] = [];
    let node: Node | null;
    while ((node = walker.nextNode())) {
      const data = (node as Text).data || "";
      let prevSpace = false;
      for (let i = 0; i < data.length; i++) {
        const ch = data[i];
        if (/\s/.test(ch)) {
          if (!prevSpace && norm.length > 0) {
            norm += " ";
            indexMap.push({ node: node as Text, raw: i });
          }
          prevSpace = true;
        } else {
          norm += ch.toLowerCase();
          indexMap.push({ node: node as Text, raw: i });
          prevSpace = false;
        }
      }
    }
    let from = norm.indexOf(sentence);
    let len = sentence.length;
    if (from < 0) {
      from = norm.indexOf(sentence.slice(0, 60));
      len = Math.min(60, sentence.length);
    }
    if (from < 0 || from >= indexMap.length) return null;
    const endIdx = Math.min(from + len - 1, indexMap.length - 1);
    const range = doc.createRange();
    range.setStart(indexMap[from].node, indexMap[from].raw);
    range.setEnd(indexMap[endIdx].node, indexMap[endIdx].raw + 1);
    return range;
  }

  function ttsUnwrap(container: Document | null | undefined) {
    if (!container) return;
    container.querySelectorAll("span.tts-hl").forEach((span) => {
      const parent = span.parentNode;
      if (!parent) return;
      while (span.firstChild) parent.insertBefore(span.firstChild, span);
      parent.removeChild(span);
      parent.normalize();
    });
  }

  function ttsHighlight(sentence: string) {
    const t = ttsRef.current;
    const rendition = renditionRef.current as any;
    ttsClearHighlight();
    const contents = rendition?.getContents?.()?.[0];
    const doc = contents?.document as Document | undefined;
    if (!doc) return;
    try {
      const range = ttsDomRange(doc, sentence);
      if (!range) return;
      const span = doc.createElement("span");
      span.className = "tts-hl";
      span.style.background = "rgba(140, 130, 115, 0.45)";
      span.style.borderRadius = "3px";
      // surroundContents throws on partial overlaps; fall back to per-node wrap.
      try {
        range.surroundContents(span);
      } catch {
        const nodes: Text[] = [];
        let n: Node | null = range.startContainer;
        while (n) {
          if (n === range.endContainer) { nodes.push(n as Text); break; }
          if (n.nodeType === 3) nodes.push(n as Text);
          n = doc.createTreeWalker(range.commonAncestorContainer, 4).nextNode();
          // linear scan fallback below handles collection
          break;
        }
        void nodes;
        const walker = doc.createTreeWalker(range.commonAncestorContainer, 4);
        const all: Text[] = [];
        let cur: Node | null;
        while ((cur = walker.nextNode())) all.push(cur as Text);
        const startNode = range.startContainer as Text;
        const endNode = range.endContainer as Text;
        let active = false;
        for (const tn of all) {
          if (tn === startNode) active = true;
          if (!active) continue;
          let from = tn === startNode ? range.startOffset : 0;
          let to = tn === endNode ? range.endOffset : tn.data.length;
          if (from >= to) { if (tn === endNode) break; continue; }
          const after = tn.splitText(to);
          tn.splitText(from);
          const seg = tn.nextSibling;
          if (seg && seg !== after) {
            const s2 = doc.createElement("span");
            s2.className = "tts-hl";
            s2.style.background = "rgba(140, 130, 115, 0.45)";
            s2.style.borderRadius = "3px";
            seg.parentNode?.replaceChild(s2, seg);
            s2.appendChild(seg);
          }
          if (tn === endNode) break;
        }
      }
      t.hlCfi = "dom";
    } catch {}
  }

  function ttsAudioEl(): HTMLAudioElement {
    const t = ttsRef.current;
    if (!t.audio) t.audio = new Audio();
    return t.audio;
  }

  function ttsEdgeUrl(idx: number, voiceName: string, text: string): Promise<string> {
    const t = ttsRef.current;
    let p = t.edgeCache.get(idx);
    if (!p) {
      const ratePct = Math.round(((prefsRef.current.ttsRate || 1) - 1) * 100);
      p = api.synthesize(text, voiceName, ratePct).then((blob) => URL.createObjectURL(blob));
      t.edgeCache.set(idx, p);
    }
    return p;
  }

  async function ttsSpeakEdgeCurrent(voiceName: string, sentence: string, advance: () => void, fail: (err: string) => void) {
    const t = ttsRef.current;
    const token = t.token;
    const idx = t.idx;
    try {
      const url = await ttsEdgeUrl(idx, voiceName, sentence);
      if (ttsRef.current.token !== token) return;
      const audio = ttsAudioEl();
      audio.src = url;
      audio.playbackRate = prefsRef.current.ttsRate || 1;
      audio.onended = () => { ttsRef.current.errStreak = 0; advance(); };
      audio.onerror = () => fail("audio-error");
      await audio.play();
      const nextText = t.sentences[idx + 1];
      if (nextText) void ttsEdgeUrl(idx + 1, voiceName, nextText).catch(() => "");
    } catch {
      fail("edge-fetch");
    }
  }

  function ttsSpeakCurrent() {
    const t = ttsRef.current;
    const rendition = renditionRef.current as any;
    if (!t.active || !rendition) return;
    if (t.idx >= t.sentences.length) {
      t.advancing = true;
      rendition.next();
      return;
    }
    const sentence = t.sentences[t.idx];
    ttsHighlight(sentence);
    const token = t.token;
    const advance = () => {
      if (ttsRef.current.token !== token) return;
      ttsRef.current.idx++;
      setTtsTick((x) => x + 1);
      ttsSpeakCurrent();
    };
    const fail = (err: string) => {
      if (ttsRef.current.token !== token) return;
      // Instant failures (no voices, not-allowed, synthesis-failed) must
      // not burn through sentences and chapters: stop after 3 in a row.
      if (++ttsRef.current.errStreak >= 3) {
        stopTts();
        setStatus(`Read-aloud stopped: speech error (${err})`);
        setTtsNotice(`Read-aloud stopped: speech error (${err}). If this keeps happening, this browser may have no usable voice — on Linux, install espeak-ng + speech-dispatcher (sudo pacman -S espeak-ng speech-dispatcher), restart the browser, then reload.`);
        return;
      }
      advance();
    };
    const selectedVoice = prefsRef.current.ttsVoice || "";
    const edgeVoice = selectedVoice.startsWith("edge:")
      ? selectedVoice.slice(5)
      : (!selectedVoice && edgeAvailable && edgeVoices.length > 0 ? edgeVoices[0] : null);
    if (edgeVoice) {
      t.engine = "edge";
      void ttsSpeakEdgeCurrent(edgeVoice, sentence, advance, fail);
      return;
    }
    t.engine = "speech";
    const u = new SpeechSynthesisUtterance(sentence);
    u.rate = prefsRef.current.ttsRate || 1;
    const voice = ttsVoices.find((v) => v.voiceURI === prefsRef.current.ttsVoice);
    if (voice) u.voice = voice;
    u.onend = () => { ttsRef.current.errStreak = 0; advance(); };
    u.onerror = (e) => {
      if (e.error === "canceled" || e.error === "interrupted") return;
      fail(e.error);
    };
    try { window.speechSynthesis.speak(u); } catch { fail("speak-threw"); }
  }

  async function ttsStartChapter(fromNext: boolean) {
    const t = ttsRef.current;
    const rendition = renditionRef.current as any;
    const book = bookRef.current as any;
    if (!t.active || !rendition || !book?.spine) return;
    const loc = rendition.currentLocation?.();
    const href = loc?.start?.href;
    if (!href) return;
    const resolved = resolveSpineHref(book, href) || href;
    const section = book.spine.get(resolved) || book.spine.get(href);
    if (!section?.document) {
      window.setTimeout(() => { if (ttsRef.current.active) void ttsStartChapter(fromNext); }, 350);
      return;
    }
    const text = (section.document.body?.textContent || "").replace(/\s+/g, " ").trim();
    t.section = section;
    t.href = href;
    t.sentences = splitSentences(text);
    if (t.sentences.length === 0) {
      // Section parsed but not rendered yet (or an image-only chapter):
      // retry a bounded number of times instead of advancing blindly.
      t.emptyRetries = (t.emptyRetries || 0) + 1;
      if (t.emptyRetries > 12) {
        t.emptyRetries = 0;
        stopTts();
        setStatus("Read-aloud: no text found in this chapter yet");
        return;
      }
      window.setTimeout(() => { if (ttsRef.current.active) void ttsStartChapter(fromNext); }, 400);
      return;
    }
    t.emptyRetries = 0;
    for (const p of t.edgeCache.values()) void p.then((u) => URL.revokeObjectURL(u)).catch(() => {});
    t.edgeCache.clear();
    if (fromNext) {
      t.idx = 0;
    } else {
      // Approximate the start offset from the displayed page fraction within
      // the chapter (epubjs gives no char offset for the visible location).
      const disp = loc?.start?.displayed;
      const frac = disp?.page && disp?.total ? disp.page / disp.total : 0;
      t.idx = Math.min(
        Math.max(0, Math.floor(frac * t.sentences.length)),
        Math.max(0, t.sentences.length - 1)
      );
    }
    setTtsTick((x) => x + 1);
    ttsSpeakCurrent();
  }

  function toggleListen() {
    if (ttsState === "playing") {
      if (ttsRef.current.engine === "edge") { try { ttsRef.current.audio?.pause(); } catch {} }
      else { try { window.speechSynthesis.pause(); } catch {} }
      setTtsState("paused");
      return;
    }
    if (ttsState === "paused") {
      if (ttsRef.current.engine === "edge") { void ttsRef.current.audio?.play().catch(() => {}); }
      else { try { window.speechSynthesis.resume(); } catch {} }
      setTtsState("playing");
      return;
    }
    if (!current || !renditionRef.current) return;
    const synth = window.speechSynthesis;
    const voices = synth?.getVoices() ?? [];
    const selectedVoice = prefsRef.current.ttsVoice || "";
    const edgeReady = edgeAvailable && (selectedVoice.startsWith("edge:") || !selectedVoice);
    if (!edgeReady && (!synth || voices.length === 0)) {
      setStatus("Read-aloud: no speech voices available in this browser");
      setTtsNotice("This browser has no speech voices installed, so Listen can't speak. On Linux: sudo pacman -S espeak-ng speech-dispatcher, then restart the browser and reload this page. Chrome/Edge on Windows and macOS include voices already.");
      return;
    }
    if (ttsVoices.length === 0) setTtsVoices(voices);
    setTtsNotice(null);
    const t = ttsRef.current;
    t.token++;
    t.active = true;
    t.advancing = false;
    t.errStreak = 0;
    t.idx = 0;
    setTtsState("playing");
    void ttsStartChapter(false);
  }

  function closeDrawers(refocus = true) {
    setTocOpen(false); setAppearanceOpen(false); setPairingOpen(false); setLibrarySearchOpen(false); setHistoryOpen(false); setStatsOpen(false);
    setPrefs((prev) => (prev.pinnedDrawer === "none" ? prev : { ...prev, pinnedDrawer: "none" as const }));
    if (refocus) lastToggleRef.current?.focus();
  }

  function cycleSidebarMode() {
    setPrefs((prev) => ({ ...prev, sidebarMode: prev.sidebarMode === "open" ? "rail" : "open" }));
  }

  function toggleDrawer(which: "toc" | "appearance" | "pairing") {
    const open = which === "toc" ? tocOpen : which === "appearance" ? appearanceOpen : pairingOpen;
    if (which === "toc") { setTocOpen(!open); setAppearanceOpen(false); setPairingOpen(false); setLibrarySearchOpen(false); }
    else if (which === "appearance") { setAppearanceOpen(!open); setTocOpen(false); setPairingOpen(false); setLibrarySearchOpen(false); }
    else { setPairingOpen(!open); setTocOpen(false); setAppearanceOpen(false); setLibrarySearchOpen(false); }
    if (open) setPrefs((prev) => (prev.pinnedDrawer === "none" ? prev : { ...prev, pinnedDrawer: "none" as const }));
  }

  function togglePin(which: "toc" | "appearance") {
    setPrefs((prev) => ({ ...prev, pinnedDrawer: prev.pinnedDrawer === which ? "none" as const : which }));
    if (which === "toc") { setTocOpen(true); setAppearanceOpen(false); setPairingOpen(false); setLibrarySearchOpen(false); }
    else { setAppearanceOpen(true); setTocOpen(false); setPairingOpen(false); setLibrarySearchOpen(false); }
  }

  function scrubTo(clientX: number, el: HTMLElement) {
    const rendition = renditionRef.current;
    if (!rendition || !locationsReady.current) { setStatus("Locations not ready yet — jump unavailable."); return; }
    const rect = el.getBoundingClientRect();
    if (rect.width <= 0) return;
    const ratio = clamp((clientX - rect.left) / rect.width, 0, 1);
    const cfi = (bookRef.current as any)?.locations?.cfiFromPercentage?.(ratio);
    if (!cfi) return;
    lastLocalNavAt.current = Date.now();
    void rendition.display(cfi);
  }

  useEffect(() => {
    const open = tocOpen ? tocDrawerRef.current : appearanceOpen ? appearanceDrawerRef.current : pairingOpen ? pairingDrawerRef.current : null;
    if (open) open.querySelector<HTMLElement>("button, input, select, [href]")?.focus();
  }, [tocOpen, appearanceOpen, pairingOpen]);

  function scheduleSave(rec: ProgressRec) {
    if (saveTimer.current) window.clearTimeout(saveTimer.current);
    saveTimer.current = window.setTimeout(() => saveMut.mutate(rec), 500);
  }

  function injectCustomFont(rendition: Rendition | null, fontFamily: string) {
    if (!rendition || !fontFamily) return;
    const ext = fontFamily.split(".").pop()?.toLowerCase();
    const format = ext === "woff2" ? "woff2" : ext === "woff" ? "woff" : ext === "otf" ? "opentype" : "truetype";
    const newsreaderFaces = [
      '@font-face { font-family: "Newsreader"; src: url("/static/fonts/newsreader-400.woff2") format("woff2"); font-weight: 400 700; font-style: normal; }',
      '@font-face { font-family: "Newsreader"; src: url("/static/fonts/newsreader-400i.woff2") format("woff2"); font-weight: 400 700; font-style: italic; }',
    ].join("\n");
    const customFace = FONT_STACKS[fontFamily] ? "" : `@font-face { font-family: "ShadowCustom"; src: url("/api/fonts/${encodeURIComponent(fontFamily)}") format("${format}"); }`;
    const css = newsreaderFaces + (customFace ? "\n" + customFace : "");
    try {
      const contents: any[] = (rendition as any).getContents?.() || [];
      for (const c of contents) {
        const doc = c?.document as Document | undefined;
        if (!doc?.head || doc.getElementById("shadow-custom-font")) continue;
        const style = doc.createElement("style");
        style.id = "shadow-custom-font";
        style.textContent = css;
        doc.head.appendChild(style);
      }
    } catch {}
  }

  function attachRenditionHandlers(rendition: Rendition) {
    const seqAtAttach = openSeqRef.current;
    rendition.on("relocated", (loc: Loc) => {
      if (seqAtAttach !== openSeqRef.current) return;
      // TTS (spec #51): auto-advance continues into the next chapter; any
      // other chapter change (manual nav) stops speech. Page turns within
      // the chapter keep speaking.
      const tts = ttsRef.current;
      if (tts.active) {
        const fromNext = tts.advancing;
        tts.advancing = false;
        if (fromNext) void ttsStartChapter(true);
        else if (loc?.start?.href && tts.href && loc.start.href !== tts.href) stopTts();
      }
      const cur = currentRef.current;
      if (!cur) return;
      const b = bookRef.current as any;
      let percent = 0;
      if (b?.locations?.total && loc?.start?.location) percent = loc.start.location / b.locations.total;
      else if (typeof loc?.start?.percentage === "number") percent = loc.start.percentage;
      // Never zero out a known percent: locations may be unavailable/partial
      // (huge omnibuses), in which case epubjs reports percentage 0.
      if (!percent) percent = (qc.getQueryData(["books"]) as any)?.progress?.books?.[cur.id]?.percent || 0;
      const rec = makeProgressRecord(cur, loc?.start?.cfi || null, percent, loc?.start?.href || null, spineIndexOf(b, loc?.start?.href || null), charStatsAtCfi(rendition, loc?.start?.cfi || null));
      const loadedRec = (qc.getQueryData(["books"]) as any)?.progress?.books?.[cur.id];
      let skipSave = false;
      const guard = openSaveGuardRef.current;
      if (guard.bookId === cur.id && !guard.done) {
        guard.done = true;
        // Phone chapterIndex is TOC-based, PC's is spine-based; compare by
        // normalized chapter href (or index when hrefs are unavailable).
        const normHref = (h: any) => (typeof h === "string" ? h.split("#")[0].replace(/^\.\//, "").replace(/^EPUB\//, "") : "");
        const sameHref = !!loadedRec?.chapterHref && !!rec.chapterHref && normHref(loadedRec.chapterHref) === normHref(rec.chapterHref);
        if (loadedRec && (sameHref || loadedRec.chapterIndex === rec.chapterIndex) && Math.abs((loadedRec.percent || 0) - (rec.percent || 0)) < 0.001) {
          skipSave = true;
        }
      }
      qc.setQueryData(["books"], (old: any) => old ? { ...old, progress: { ...old.progress, books: { ...old.progress.books, [cur.id]: rec } } } : old);
      updateChapter(loc);
      // Locations not ready yet: percentage is unknown, don't overwrite a good record with 0.
      if (!b?.locations?.total && typeof loc?.start?.percentage !== "number" && !loc?.start?.location) return;
      if (pendingPhonePercent.current != null) { setStatus("Syncing to phone position…"); return; }
      lastLocalNavAt.current = Date.now(); setStatus(`Reading · ${pctLabel(rec)}`); if (!skipSave) scheduleSave(rec);
    });
    rendition.on("rendered", () => {
      setLoadingBook(false);
      injectCustomFont(renditionRef.current, prefsRef.current.fontFamily);
    });
    rendition.on("selected", (cfiRange: string, contents: any) => {
      const view = contents?.document?.defaultView || contents?.window;
      const text = (view?.getSelection?.()?.toString() || "").trim();
      if (text) { setPendingSel({ cfiRange, text }); setNoteDraft(""); }
    });
  }

  async function applySpread(next: boolean, themePrefs: ReaderPrefs) {
    const rendition = renditionRef.current;
    const book = bookRef.current;
    const viewer = viewerRef.current;
    if (!rendition || !book || !viewer) return;
    const cfi = (rendition as any).currentLocation?.()?.start?.cfi as string | undefined;
    try { rendition.destroy(); } catch {}
    viewer.innerHTML = "";
    const rec2 = book.renderTo(viewer, { width: "100%", height: "100%", spread: next ? "auto" : "none", flow: "scrolled-doc", allowScriptedContent: false });
    renditionRef.current = rec2;
    applyTheme(rec2, themePrefs);
    attachRenditionHandlers(rec2);
    injectCustomFont(rec2, themePrefs.fontFamily);
    if (cfi) { try { await rec2.display(cfi); } catch {} }
  }

  const bookHighlights = useMemo(() => {
    if (!current) return [] as HighlightRec[];
    return Object.values(highlightsQ.data?.highlights || {})
      .filter((r) => r.bookId === current.id && !r.deleted)
      .sort((a, b) => (a.createdAt || 0) - (b.createdAt || 0));
  }, [highlightsQ.data, current]);

  function highlightLabel(href: string | null | undefined): string {
    const book = bookRef.current as any;
    if (!book || !href) return "Chapter";
    try {
      const item = book.navigation?.get?.(href);
      const label = item?.label || (book.navigation?.toc || []).find((n: any) => n.href === href)?.label;
      return label ? String(label).trim() : href.split("/").pop() || href;
    } catch { return href; }
  }

  useEffect(() => {
    const rendition = renditionRef.current;
    if (!rendition || !current) return;
    for (const rec of bookHighlights) {
      if (appliedHlRef.current.has(rec.id)) continue;
      try {
        rendition.annotations.highlight(rec.cfi, { id: rec.id }, () => setHighlightsOpen(true), "shadow-hl", { fill: HL_FILLS[rec.color || "yellow"] || HL_FILLS.yellow, "fill-opacity": "0.45", "mix-blend-mode": "multiply" });
        appliedHlRef.current.add(rec.id);
      } catch {}
    }
  }, [bookHighlights, current]);

  async function savePendingHighlight() {
    const cur = currentRef.current;
    if (!cur || !pendingSel) return;
    const now = Date.now();
    const rec: HighlightRec = {
      id: crypto.randomUUID(),
      bookId: cur.id,
      name: cur.name,
      chapterHref: currentHrefRef.current,
      cfi: pendingSel.cfiRange,
      text: pendingSel.text,
      note: noteDraft.trim() || undefined,
      color: "yellow",
      createdAt: now,
      updatedAt: now,
      device: "pc",
    };
    try {
      await api.saveHighlights([rec]);
      await qc.invalidateQueries({ queryKey: ["highlights"] });
    } catch (e) { setStatus("Highlight save failed: " + statusFromError(e)); return; }
    try {
      renditionRef.current?.annotations.highlight(rec.cfi, { id: rec.id }, () => setHighlightsOpen(true), "shadow-hl", { fill: HL_FILLS.yellow, "fill-opacity": "0.45", "mix-blend-mode": "multiply" });
      appliedHlRef.current.add(rec.id);
    } catch {}
    setPendingSel(null);
    setStatus("Highlighted.");
  }

  async function deleteHighlight(rec: HighlightRec) {
    try {
      await api.saveHighlights([{ ...rec, deleted: true, updatedAt: Date.now(), device: "pc" }]);
      await qc.invalidateQueries({ queryKey: ["highlights"] });
    } catch (e) { setStatus("Highlight delete failed: " + statusFromError(e)); return; }
    try { renditionRef.current?.annotations.remove(rec.cfi, "highlight"); } catch {}
    appliedHlRef.current.delete(rec.id);
  }

  async function runFind() {
    const book = bookRef.current as any;
    const q = findQuery.trim().toLowerCase();
    if (!book || q.length < 2) return;
    const seq = ++findSeqRef.current;
    const items: any[] = book.spine?.spineItems || [];
    const curIdx = spineIndexOf(book, currentHrefRef.current) ?? 0;
    const order: number[] = [curIdx, ...items.map((_: any, i: number) => i).filter((i: number) => i !== curIdx)];
    const results: FindHit[] = [];
    setFindSearching(true);
    setFindResults([]);
    setFindProgress(`Searching 0/${items.length}…`);
    for (let n = 0; n < order.length; n++) {
      if (seq !== findSeqRef.current || bookRef.current !== book) { setFindSearching(false); return; }
      const sec = items[order[n]];
      try {
        await sec.load(book.load.bind(book));
        const matches: any[] = sec.find(findQuery.trim()) || [];
        const navItem = book.navigation?.get?.(sec.href);
        const label = String(navItem?.label || (sec.href.split("/").pop() || sec.href)).trim();
        for (const mt of matches.slice(0, 5)) {
          if (results.length >= 100) break;
          results.push({
            href: sec.href,
            label,
            snippet: String(mt.excerpt || "").replace(/\s+/g, " ").trim(),
            cfi: typeof mt.cfi === "string" ? mt.cfi : undefined,
          });
        }
      } catch {}
      try { sec.unload?.(); } catch {}
      setFindResults([...results]);
      setFindProgress(`Searching ${n + 1}/${items.length}… ${results.length} match${results.length === 1 ? "" : "es"}`);
      if (results.length >= 100) break;
      await new Promise((r) => window.setTimeout(r, 0));
    }
    if (seq === findSeqRef.current) {
      setFindSearching(false);
      setFindProgress(`${results.length} match${results.length === 1 ? "" : "es"}`);
    }
  }

  function updateChapter(loc: Loc) {
    const book = bookRef.current as any;
    const href = loc?.start?.href;
    if (href) { currentHrefRef.current = href; setCurrentPath(href); }
    if (!book || !href) { setChapter("Reading"); return; }
    try {
      const item = book.navigation?.get?.(href);
      const label = item?.label || (book.navigation?.toc || []).find((n: any) => n.href === href)?.label;
      setChapter(label ? String(label).trim() : "Reading");
    } catch { setChapter("Reading"); }
  }
  function resolveSpineHref(book: any, href: string | null): string | null {
    if (!book || !href) return null;
    try {
      const direct = book.spine?.get?.(href);
      if (direct?.href) return direct.href;
      // Phone hrefs carry the OPF directory prefix ("EPUB/Text/..."); epubjs
      // spine hrefs are relative to it ("Text/..."). Match by suffix/basename.
      const norm = href.replace(/^\.\//, "").replace(/^\//, "");
      const items: any[] = book.spine?.spineItems || [];
      const hit = items.find((it: any) => it.href === norm || it.href.endsWith("/" + norm) || norm.endsWith("/" + it.href));
      if (hit?.href) return hit.href;
      const base = norm.split("/").pop();
      const byBase = items.find((it: any) => it.href.split("/").pop() === base);
      return byBase?.href ?? null;
    } catch { return null; }
  }
  function spineIndexOf(book: any, href: string | null): number | null {
    const resolved = resolveSpineHref(book, href);
    if (!book || !resolved) return null;
    try {
      const item = book.spine?.get?.(resolved);
      return typeof item?.index === "number" ? item.index : null;
    } catch { return null; }
  }
  function chapterTextLength(doc: Document): number {
    const walker = doc.createTreeWalker(doc.body, NodeFilter.SHOW_TEXT);
    let total = 0;
    let n: Node | null;
    while ((n = walker.nextNode())) total += n.nodeValue?.length ?? 0;
    return total;
  }
  function textNodeAtChar(doc: Document, target: number): { node: Node; offset: number } | null {
    const walker = doc.createTreeWalker(doc.body, NodeFilter.SHOW_TEXT);
    let remaining = Math.max(0, target);
    let n: Node | null;
    let last: Node | null = null;
    while ((n = walker.nextNode())) {
      last = n;
      const len = n.nodeValue?.length ?? 0;
      if (remaining <= len) return { node: n, offset: Math.min(remaining, len) };
      remaining -= len;
    }
    return last ? { node: last, offset: last.nodeValue?.length ?? 0 } : null;
  }
  // Intra-chapter position for a CFI, so the phone can resume at the exact
  // line instead of the chapter start.
  function charStatsAtCfi(renditionAny: any, cfi: string | null | undefined) {
    if (!cfi || !renditionAny?.getRange) return null;
    try {
      const range = renditionAny.getRange(cfi);
      const node = range?.startContainer as Node | undefined;
      const doc = (node as any)?.ownerDocument as Document | undefined;
      if (!range || !node || !doc?.body) return null;
      const walker = doc.createTreeWalker(doc.body, NodeFilter.SHOW_TEXT);
      let total = 0;
      let offset: number | null = null;
      let n: Node | null;
      while ((n = walker.nextNode())) {
        const len = n.nodeValue?.length ?? 0;
        if (offset == null && n === node) offset = total + range.startOffset;
        total += len;
      }
      if (offset == null || total <= 0) return null;
      return { scrollOffset: offset, intraPercent: offset / total };
    } catch { return null; }
  }
  // Phone records carry a char offset / intra-chapter fraction instead of a
  // CFI: display the chapter, then convert the offset to a CFI in place.
  async function displayExactOffset(rec: ProgressRec): Promise<boolean> {
    const rendition = renditionRef.current as any;
    const book = bookRef.current as any;
    if (!rendition || !book) return false;
    if (typeof rec.intraPercent !== "number" && typeof rec.scrollOffset !== "number") return false;
    const resolved = resolveSpineHref(book, rec.chapterHref || null);
    if (!resolved) return false;
    try { await rendition.display(resolved); } catch { return false; }
    const sectionIdx = spineIndexOf(book, resolved);
    const all = rendition.getContents?.() || [];
    const contents = all.find((c: any) => c.sectionIndex === sectionIdx) || all[0];
    const doc = contents?.document as Document | undefined;
    if (!doc?.body || !contents?.cfiFromRange) return false;
    const total = chapterTextLength(doc);
    if (total <= 0) return false;
    // intraPercent 0 with a positive scrollOffset is a stale field a merge
    // paired with a newer offset (see syncstore position-field cleanup);
    // trust the offset, not the zero.
    const staleIntra = rec.intraPercent === 0 && typeof rec.scrollOffset === "number" && rec.scrollOffset > 0;
    const target = typeof rec.intraPercent === "number" && !staleIntra
      ? Math.round(rec.intraPercent * total)
      : Math.min(rec.scrollOffset as number, total);
    const hit = textNodeAtChar(doc, Math.min(Math.max(target, 0), total));
    if (!hit) return false;
    try {
      const range = doc.createRange();
      range.setStart(hit.node, hit.offset);
      range.collapse(true);
      const cfiStr = contents.cfiFromRange(range)?.toString?.();
      if (!cfiStr) return false;
      await rendition.display(cfiStr);
      return true;
    } catch { return false; }
  }
  async function displayRec(rec: ProgressRec): Promise<boolean> {
    const rendition = renditionRef.current; const book = bookRef.current as any;
    if (!rendition || !book) return false;
    const tryCfi = async (cfi: string | null | undefined) => { if (!cfi) return false; try { await rendition.display(cfi); return true; } catch { return false; } };
    const tryHref = async (href: string | null | undefined) => { if (!href) return false; const resolved = resolveSpineHref(book, href); if (!resolved) return false; try { await rendition.display(resolved); return true; } catch { return false; } };
    const tryPct = async (p: number | undefined) => {
      if (typeof p !== "number" || p <= 0 || !book.locations?.total) return false;
      const cfi = book.locations.cfiFromPercentage(p);
      return tryCfi(cfi);
    };
    // Exact positions first (cfi, then chapter href); percent assumes uniform
    // chapter sizes and lands in the wrong chapter when they vary.
    if (await tryCfi(rec.cfi)) return true;
    if (await displayExactOffset(rec)) return true;
    if (await tryHref(rec.chapterHref)) return true;
    return tryPct(rec.percent);
  }

  async function openBook(next: Book, href?: string) {
    stopTts();
    openSaveGuardRef.current = { bookId: next.id, done: false };
    const seq = ++openSeqRef.current;
    const same = current?.id === next.id;
    targetHrefRef.current = href || null;
    setCurrent(next); setError(""); setStatus("Loading…"); setLoadingBook(true); setSidebarOpen(false); setTocQuery("");
    if (same && renditionRef.current) { if (href) renditionRef.current.display(href).catch(() => setStatus("Could not open that chapter.")); setLoadingBook(false); return; }
    try { bookRef.current?.destroy(); } catch {}
    if (viewerRef.current) viewerRef.current.innerHTML = "";
    locationsReady.current = false; pendingPhonePercent.current = null; restoredByHrefRef.current = false; appliedHlRef.current = new Set(); setPendingSel(null);
    const book = ePub(`/api/book?name=${encodeURIComponent(next.name)}`);
    const rendition = book.renderTo(viewerRef.current as Element, { width: "100%", height: "100%", spread: prefs.spread ? "auto" : "none", flow: "scrolled-doc", allowScriptedContent: false });
    bookRef.current = book; renditionRef.current = rendition;
    applyTheme(rendition, prefs);
    try {
      await book.ready;
      if (seq !== openSeqRef.current) { try { book.destroy(); } catch {} return; }
      const rec = (qc.getQueryData(["books"]) as any)?.progress?.books?.[next.id] as ProgressRec | undefined;
      const fromPhone = rec?.device && rec.device !== "pc";
      // Arm the phone-position guard BEFORE the initial display fires relocated
      // events, so they cannot overwrite the phone's record with chapter one.
      pendingPhonePercent.current = (!href && fromPhone && typeof rec?.percent === "number" && rec.percent > 0) ? rec.percent : null;
      let displayed = false;
      if (href) { try { await rendition.display(href); displayed = true; } catch {} }
      // A CFI preserved from a previous chapter's record points at the wrong
      // chapter; only trust it when its spine position matches the href's.
      const cfiSpine = (() => { const m = rec?.cfi?.match(/epubcfi\(\/6\/(\d+)!/); return m ? Math.floor(Number(m[1]) / 2) - 1 : null; })();
      const hrefSpine = rec?.chapterHref ? spineIndexOf(book, rec.chapterHref) : null;
      const cfiMatchesHref = !rec?.chapterHref || cfiSpine == null || hrefSpine == null || cfiSpine === hrefSpine;
      if (!displayed && rec?.cfi && !fromPhone && cfiMatchesHref) { try { await rendition.display(rec.cfi); displayed = true; } catch { displayed = false; } }
      if (!displayed && rec?.chapterHref && (typeof rec.intraPercent === "number" || typeof rec.scrollOffset === "number")) {
        try {
          if (await displayExactOffset(rec)) {
            displayed = true; restoredByHrefRef.current = true;
            if (fromPhone) { pendingPhonePercent.current = null; setStatus("Synced to phone position."); }
          }
        } catch {}
      }
      if (!displayed && rec?.chapterHref) {
        // Instant exact restore: don't wait for locations generation on huge books.
        const resolved = resolveSpineHref(book, rec.chapterHref);
        if (resolved) {
          try {
            await rendition.display(resolved);
            displayed = true; restoredByHrefRef.current = true;
            if (fromPhone) { pendingPhonePercent.current = null; setStatus("Synced to phone position."); }
          } catch {}
        }
      }
      if (!displayed) await rendition.display();
      setToc((book.navigation?.toc as TocItem[]) || []);
      setStatus("Opened. Position syncs automatically.");
    } catch (e) {
      if (seq !== openSeqRef.current) return;
      setError("Could not open book: " + statusFromError(e)); setStatus("Open failed."); setLoadingBook(false); return;
    }

    attachRenditionHandlers(rendition);

    book.ready.then(() => (book as any).locations.generate(160)).then(async () => {
      if (seq !== openSeqRef.current) return;
      locationsReady.current = true;
      const hrefTargeted = Boolean(targetHrefRef.current);
      targetHrefRef.current = null;
      const latest = (qc.getQueryData(["books"]) as any)?.progress?.books?.[next.id] as ProgressRec | undefined;
      const fromPhone = (latest?.device && latest.device !== "pc") || pendingPhonePercent.current != null;
      const targetPct = pendingPhonePercent.current != null ? pendingPhonePercent.current : latest?.percent;
      let restoredByHref = restoredByHrefRef.current;
      const resolvedHref = resolveSpineHref(book as any, latest?.chapterHref || null);
      if (!hrefTargeted && resolvedHref && !restoredByHref) {
        // Chapter href is exact on both devices; percent assumes uniform chapters.
        // Skipped when the exact intra-chapter offset was already applied.
        try { await rendition.display(resolvedHref); restoredByHref = true; pendingPhonePercent.current = null; setStatus("Synced to phone position."); } catch { restoredByHref = false; }
      }
      if (!restoredByHref && !hrefTargeted && (fromPhone || !latest?.cfi) && typeof targetPct === "number" && targetPct > 0) {
        const cfi = (book as any).locations.cfiFromPercentage(targetPct);
        if (cfi) { try { await rendition.display(cfi); pendingPhonePercent.current = null; setStatus(`Synced to phone position · ${Math.round(targetPct * 100)}%`); } catch { pendingPhonePercent.current = null; } }
        else pendingPhonePercent.current = null;
      } else if (!restoredByHref) {
        const loc = (rendition as any).currentLocation?.();
        if (loc?.start) {
          const percent = (book as any).locations?.total ? loc.start.location / (book as any).locations.total : (latest?.percent || 0);
          scheduleSave(makeProgressRecord(next, loc.start.cfi || null, percent, loc.start.href || null, spineIndexOf(book as any, loc.start.href || null), charStatsAtCfi(rendition, loc.start.cfi || null)));
        }
        pendingPhonePercent.current = null;
      }
    }).catch(() => {});
  }

  async function onUploadFont(file: File | null) {
    if (!file) return;
    try {
      await api.uploadFont(file);
      await qc.invalidateQueries({ queryKey: ["fonts"] });
      setPrefs((prev) => ({ ...prev, fontFamily: file.name }));
      injectCustomFont(renditionRef.current, file.name);
      setStatus(`Font ${file.name} added and selected.`);
    } catch (e) { setStatus("Font upload failed: " + statusFromError(e)); }
  }

  async function onUploadFiles(files: FileList | File[] | null) {
    const list = [...(files || [])].filter((f) => f.name.toLowerCase().endsWith(".epub"));
    if (!list.length) {
      if (files?.length) setStatus("Only .epub files are supported.");
      return;
    }
    const dupes = list.filter((f) => booksRef.current.some((b) => b.name === f.name));
    if (dupes.length) {
      const ok = window.confirm(`${dupes.length} already in library: ${dupes.map((d) => d.name).join(", ")}. Upload anyway (overwrite)?`);
      if (!ok) { setStatus("Upload cancelled."); return; }
    }
    let done = 0;
    let failed = 0;
    for (const f of list) {
      setStatus(`Uploading ${f.name} (${done + failed + 1}/${list.length})…`);
      const ok = await uploadWithProgress(f, (pct) => setStatus(`Uploading ${f.name} (${done + failed + 1}/${list.length}) · ${pct}%`));
      if (ok) done++; else failed++;
    }
    await qc.invalidateQueries({ queryKey: ["books"] });
    const fresh = await api.books();
    qc.setQueryData(["books"], fresh);
    if (list.length === 1 && done === 1) {
      const uploaded = fresh.books.find((b) => b.name === list[0].name);
      if (uploaded) await openBook(uploaded);
    }
    setStatus(failed ? `Uploaded ${done}, ${failed} failed.` : `Uploaded ${done} book${done === 1 ? "" : "s"}.`);
  }

  async function downloadBackup() {
    try {
      const blob = await api.progressBackup();
      const url = URL.createObjectURL(blob);
      const a = document.createElement("a");
      a.href = url; a.download = "shadownovels-progress-backup.json"; a.click();
      URL.revokeObjectURL(url);
      setStatus("Progress backup downloaded.");
    } catch (e) { setStatus("Backup download failed: " + statusFromError(e)); }
  }

  async function finishRestore() {
    await qc.invalidateQueries({ queryKey: ["books"] });
    await qc.invalidateQueries({ queryKey: ["progress-backups"] });
    setStatus("Progress restored from backup.");
    setSyncNote("Progress restored from backup.");
  }

  async function restoreBackup(file?: File | null) {
    if (!file) return;
    try {
      const payload = JSON.parse(await file.text()) as unknown;
      await api.restoreProgress(payload);
      await finishRestore();
    } catch (e) { setStatus("Restore failed: " + statusFromError(e)); }
  }

  async function restoreBackupByName(name: string) {
    try {
      await api.restoreProgressBackup(name);
      await finishRestore();
    } catch (e) { setStatus("Restore failed: " + statusFromError(e)); }
  }

  async function syncNow() {
    setSyncNote("Syncing…");
    try {
      const before = JSON.stringify((qc.getQueryData(["books"]) as any)?.progress?.books || {});
      await qc.invalidateQueries({ queryKey: ["books"] });
      const fresh = await api.books();
      qc.setQueryData(["books"], fresh);
      const after = JSON.stringify(fresh.progress?.books || {});
      setSyncNote("Ready");
      if (after !== before) setStatus("Synced."); else setStatus("Already up to date.");
    } catch (e) { setSyncNote("Error"); setStatus("Sync failed: " + statusFromError(e)); }
  }

  const pairUrl = pickBestUrl(infoQ.data);
  const pairToken = infoQ.data?.token || pageToken();
  const appLink = `shadownovels://connect?url=${encodeURIComponent(pairUrl)}${pairToken ? `&token=${encodeURIComponent(pairToken)}` : ""}`;
  const pairPayload = appLink;
  const gridCols = prefs.sidebarMode === "rail" ? "app-grid-rail" : "app-grid-open";
  const chromeCls = !prefs.autoHideChrome || chromeVisible ? "opacity-100" : "opacity-0 pointer-events-none";
  const relAgo = (ts: number) => {
    const s = Math.max(0, Math.round((Date.now() - ts) / 1000));
    if (s < 60) return `${s}S AGO`;
    const m = Math.floor(s / 60);
    if (m < 60) return `${m}M AGO`;
    const h = Math.floor(m / 60);
    if (h < 24) return `${h}H AGO`;
    return `${Math.floor(h / 24)}D AGO`;
  };
  const relSync = !online ? "Offline" : lastEventAt ? `Synced ${relAgo(lastEventAt)}` : "Local network";
  // Percent is unknown (0) until epubjs finishes generating locations; until
  // then show the chapter fraction (9/3573 ≈ 0.25%) instead of a flat 0%.
  const recPct = currentRec?.percent || 0;
  const footerPercent = recPct > 0 ? recPct : currentChapter.idx >= 0 && totalChapters > 0 ? currentChapter.no / totalChapters : 0;
  const footerCenter = current ? [
    currentChapter.idx >= 0 && totalChapters > 0 ? `CHAPTER ${currentChapter.no} OF ${totalChapters.toLocaleString()}` : chapter.toUpperCase(),
    pctLabel({ percent: footerPercent }),
    currentRec?.updatedAt ? `SAVED TO ${currentRec.device === "pc" ? "PC" : (currentRec.device || "phone").toUpperCase()} · ${new Date(currentRec.updatedAt).toLocaleTimeString([], { hour: "numeric", minute: "2-digit" })}` : null,
  ].filter(Boolean).join(" · ") : "";
  const menuItemCls = "flex w-full items-center justify-between rounded-xl px-3 py-2 text-left font-serif text-base hover:bg-raised";
  return (
    <IconContext.Provider value={{ size: 16, weight: "regular" }}>
    <div className="min-h-screen bg-surface text-ink">
      <div className={`app-grid ${sidebarResizing ? "" : "app-grid-anim"} ${gridCols}`} style={{ "--sidebar-w": `${prefs.sidebarWidth}px` } as CSSProperties} onTransitionEnd={(e) => { if (e.propertyName.includes("grid-template-columns")) { try { (renditionRef.current as any)?.resize?.(); } catch { /* epubjs not ready yet */ } } }}>
        <Sidebar
          open={sidebarOpen}
          mode={prefs.sidebarMode}
          onCycleMode={() => cycleSidebarMode()}
          sidebarWidth={prefs.sidebarWidth}
          onSidebarWidthChange={(w) => setPrefs((prev) => ({ ...prev, sidebarWidth: w }))}
          onSidebarResizeActiveChange={(active) => { setSidebarResizing(active); if (!active) { try { (renditionRef.current as any)?.resize?.(); } catch { /* epubjs not ready yet */ } } }}
          onCloseSidebar={() => { setSidebarOpen(false); lastToggleRef.current?.focus(); }}
          search={search} onSearchChange={setSearch} searchInputRef={searchInputRef}
          sort={sort} onSortChange={setSort}
          onRefresh={() => void qc.invalidateQueries({ queryKey: ["books"] })}
          shelfFilter={shelfFilter} onShelfFilterChange={setShelfFilter}
          shelfView={prefs.shelfView} onShelfViewChange={(v) => setPrefs((prev) => ({ ...prev, shelfView: v }))}
          bookCount={books.length} connectionText={relSync}
          items={items} currentId={current?.id} bookmarks={bookmarks} coverFailed={coverFailed}
          onCoverError={(id) => setCoverFailed((prev) => ({ ...prev, [id]: true }))}
          onOpenBook={(b) => void openBook(b)}
          onToggleBookmark={(b) => bookmarkMut.mutate({ id: b.id, name: b.name, bookmarkType: bookmarks[b.id]?.bookmarkType ? 0 : 1 })}
          confirmDeleteId={confirmDeleteId} onDeleteRequest={setConfirmDeleteId}
          onConfirmDelete={(name) => deleteMut.mutate(name)} onCancelDelete={() => setConfirmDeleteId(null)}
        />

        <main className="min-w-0 flex min-h-screen flex-col bg-surface">
          <header className={`relative flex items-center justify-between gap-3 border-b border-line bg-panel px-4 py-3 transition-opacity duration-300 ${chromeCls}`}>
            <div className="flex min-w-0 items-center gap-3">
              <button aria-expanded={sidebarOpen} aria-controls="library-sidebar" className="flex items-center gap-1.5 rounded-full border border-line px-3.5 py-1.5 font-serif text-sm transition-transform hover:bg-raised active:scale-95 lg:hidden" onClick={(e) => { lastToggleRef.current = e.currentTarget; setSidebarOpen(true); }}><BooksIcon size={15} />Library</button>
              <div className="min-w-0 truncate font-serif text-lg font-semibold">{current ? bookLabel(current.name) : "No book open"}</div>
            </div>
            <div className="flex items-center gap-2">
              <button disabled={!current || loadingBook || !("speechSynthesis" in window)} aria-pressed={ttsState !== "off"} aria-label={ttsState === "playing" ? "Pause read-aloud" : ttsState === "paused" ? "Resume read-aloud" : "Listen to this chapter"} title="Read aloud" className="flex items-center gap-1.5 rounded-full border border-line px-4 py-1.5 font-serif text-sm transition-transform hover:bg-raised active:scale-95 disabled:opacity-40" onClick={toggleListen}>{ttsState === "playing" ? <PauseIcon size={15} /> : <PlayIcon size={15} />}{ttsState === "playing" ? "Pause" : ttsState === "paused" ? "Resume" : "Listen"}</button>
              <button aria-expanded={tocOpen} aria-controls="contents-drawer" className="flex items-center gap-1.5 rounded-full border border-line px-4 py-1.5 font-serif text-sm transition-transform hover:bg-raised active:scale-95" onClick={(e) => { lastToggleRef.current = e.currentTarget; toggleDrawer("toc"); }}><BookOpenTextIcon size={15} />Contents</button>
              <div className="relative">
                <button aria-expanded={moreOpen} aria-haspopup="menu" className="flex items-center gap-1.5 rounded-full border border-line px-4 py-1.5 font-serif text-sm transition-transform hover:bg-raised active:scale-95" onClick={() => setMoreOpen((v) => !v)}><DotsThreeIcon size={16} weight="bold" />More</button>
                {moreOpen && (
                  <>
                    <button aria-hidden="true" tabIndex={-1} className="fixed inset-0 z-30 cursor-default" onClick={() => setMoreOpen(false)} />
                    <div role="menu" className="anim-menu-in absolute right-0 top-full z-40 mt-2 w-56 rounded-2xl border border-line bg-panel p-1.5 shadow-2xl">
                      <button role="menuitem" className={menuItemCls} onClick={() => { setMoreOpen(false); lastToggleRef.current = null; toggleDrawer("appearance"); }}><span className="flex items-center gap-2"><PaletteIcon size={16} />Appearance</span></button>
                      <button role="menuitem" className={menuItemCls} onClick={() => { setMoreOpen(false); setFindOpen(true); setTocOpen(false); setAppearanceOpen(false); setPairingOpen(false); setHighlightsOpen(false); setLibrarySearchOpen(false); }}><span className="flex items-center gap-2"><MagnifyingGlassIcon size={16} />Find in book</span><span className="font-mono text-label text-muted">Ctrl+F</span></button>
                      <button role="menuitem" className={menuItemCls} onClick={() => { setMoreOpen(false); setHighlightsOpen(true); setFindOpen(false); setTocOpen(false); setAppearanceOpen(false); setPairingOpen(false); setLibrarySearchOpen(false); }}><span className="flex items-center gap-2"><HighlighterIcon size={16} />Highlights</span>{bookHighlights.length > 0 && <span className="font-mono text-label text-muted">{bookHighlights.length}</span>}</button>
                      <button role="menuitem" aria-expanded={historyOpen} className={menuItemCls} onClick={() => { setMoreOpen(false); setHistoryOpen(true); setStatsOpen(false); setFindOpen(false); setTocOpen(false); setAppearanceOpen(false); setPairingOpen(false); setHighlightsOpen(false); setLibrarySearchOpen(false); }}><span className="flex items-center gap-2"><ClockCounterClockwiseIcon size={16} />Reading history</span></button>
                      <button role="menuitem" aria-expanded={statsOpen} className={menuItemCls} onClick={() => { setMoreOpen(false); setStatsOpen(true); setHistoryOpen(false); setFindOpen(false); setTocOpen(false); setAppearanceOpen(false); setPairingOpen(false); setHighlightsOpen(false); setLibrarySearchOpen(false); }}><span className="flex items-center gap-2"><ChartBarIcon size={16} />Reading Status</span></button>
                      <button role="menuitem" className={menuItemCls} onClick={() => { setMoreOpen(false); setLibrarySearchOpen(true); setFindOpen(false); setTocOpen(false); setAppearanceOpen(false); setPairingOpen(false); setHighlightsOpen(false); }}><span className="flex items-center gap-2"><ListMagnifyingGlassIcon size={16} />Search chapters in library</span></button>
                      <button role="menuitem" className={menuItemCls} onClick={(e) => { setMoreOpen(false); lastToggleRef.current = e.currentTarget; setPairingOpen(true); setTocOpen(false); setAppearanceOpen(false); setFindOpen(false); setHighlightsOpen(false); setLibrarySearchOpen(false); }}><span className="flex items-center gap-2"><QrCodeIcon size={16} />Pair devices</span></button>
                      <button role="menuitem" className={menuItemCls} onClick={() => { setMoreOpen(false); uploadInputRef.current?.click(); }}><span className="flex items-center gap-2"><UploadSimpleIcon size={16} />Upload EPUB</span></button>
                      <button role="menuitem" className={menuItemCls} onClick={() => { setMoreOpen(false); void syncNow(); }}><span className="flex items-center gap-2"><ArrowsClockwiseIcon size={16} />Sync now</span></button>
                      <button role="menuitem" aria-pressed={isFullscreen} className={menuItemCls} onClick={() => { setMoreOpen(false); void toggleFullscreen(); }}><span className="flex items-center gap-2">{isFullscreen ? <CornersInIcon size={16} /> : <CornersOutIcon size={16} />}{isFullscreen ? "Exit fullscreen" : "Fullscreen"}</span></button>
                      <button role="menuitem" className={menuItemCls} onClick={() => { setMoreOpen(false); setHelpOpen(true); }}><span className="flex items-center gap-2"><KeyboardIcon size={16} />Keyboard shortcuts</span></button>
                    </div>
                  </>
                )}
              </div>
            </div>
          </header>
          {ttsNotice && (
            <div className="mx-4 mt-3 flex items-start gap-3 rounded-2xl border border-line bg-well px-4 py-3">
              <div className="min-w-0 flex-1 text-sm leading-snug text-soft">{ttsNotice}</div>
              <button aria-label="Dismiss read-aloud notice" title="Dismiss" className="flex shrink-0 items-center justify-center rounded-full border border-line p-1.5 font-serif text-sm transition-transform hover:bg-raised active:scale-95" onClick={() => setTtsNotice(null)}><XIcon size={14} /></button>
            </div>
          )}
          {updateNotice && (
            <div className="mx-4 mt-3 flex items-start gap-3 rounded-2xl border border-line bg-well px-4 py-3">
              <div className="min-w-0 flex-1 text-sm leading-snug text-soft">
                ShadowNovels {updateNotice.version} is available.{" "}
                {updateBusy ? <span>Updating… the server will restart.</span> : updateError ? <span>{updateError} </span> : null}
                {!updateBusy && (
                  <>
                    <button type="button" className="underline underline-offset-4 hover:text-ink" onClick={() => void applyPcUpdate()}>Update now</button>
                    {" · "}
                    <a className="underline underline-offset-4 hover:text-ink" href={updateNotice.url} target="_blank" rel="noreferrer">Release page</a>
                  </>
                )}
              </div>
              <button aria-label="Dismiss update notice" title="Dismiss" className="flex shrink-0 items-center justify-center rounded-full border border-line p-1.5 font-serif text-sm transition-transform hover:bg-raised active:scale-95" onClick={() => { try { localStorage.setItem("shadow_update_dismissed", updateNotice.version); } catch {} setUpdateNotice(null); }}><XIcon size={14} /></button>
            </div>
          )}
          <div className={`border-b border-line-deep bg-well px-4 py-2 transition-opacity duration-300 ${chromeCls}`}>
            <div role="slider" aria-label="Reading progress" aria-valuemin={0} aria-valuemax={100} aria-valuenow={pct} title="Click or drag to jump" className="cursor-pointer py-1"
              onPointerDown={(e) => { scrubbingRef.current = true; e.currentTarget.setPointerCapture(e.pointerId); scrubTo(e.clientX, e.currentTarget); }}
              onPointerMove={(e) => { if (scrubbingRef.current) scrubTo(e.clientX, e.currentTarget); }}
              onPointerUp={() => { scrubbingRef.current = false; }}
              onPointerCancel={() => { scrubbingRef.current = false; }}>
              <div className="h-[3px] overflow-hidden rounded bg-track-deep"><div className="h-full bg-ink" style={{ width: `${pct}%` }} /></div>
            </div>
          </div>

          {ttsState !== "off" && (
            <div className={`flex flex-wrap items-center gap-2 border-b border-line bg-panel px-4 py-2 transition-opacity duration-300 ${chromeCls}`}>
              <span className="font-mono text-label uppercase tracking-caption text-muted">
                Listening · sentence {Math.min(ttsRef.current.idx + 1, Math.max(1, ttsRef.current.sentences.length))}/{Math.max(1, ttsRef.current.sentences.length)}
              </span>
              <button className="rounded-full border border-line px-3 py-1 font-serif text-sm transition-transform hover:bg-raised active:scale-95" onClick={toggleListen}>{ttsState === "playing" ? "Pause" : "Resume"}</button>
              <button className="rounded-full border border-line px-3 py-1 font-serif text-sm transition-transform hover:bg-raised active:scale-95" onClick={stopTts}>Stop</button>
              <label className="flex items-center gap-1.5 font-mono text-label uppercase tracking-caption text-muted">
                Rate
                <select aria-label="Speech rate" className="rounded-full border border-line bg-well px-2 py-1 font-serif text-sm text-ink" value={prefs.ttsRate} onChange={(e) => setPrefs((prev) => ({ ...prev, ttsRate: Number(e.target.value) }))}>
                  {[0.8, 1, 1.25, 1.5].map((r) => <option key={r} value={r}>{r}×</option>)}
                </select>
              </label>
              <label className="flex min-w-0 items-center gap-1.5 font-mono text-label uppercase tracking-caption text-muted">
                Voice
                <select aria-label="Speech voice" className="max-w-56 truncate rounded-full border border-line bg-well px-2 py-1 font-serif text-sm text-ink" value={prefs.ttsVoice} onChange={(e) => setPrefs((prev) => ({ ...prev, ttsVoice: e.target.value }))}>
                  <option value="">System default</option>
                  {edgeVoices.map((v) => <option key={v} value={`edge:${v}`}>Neural · {v}</option>)}
                  {ttsVoices.map((v) => <option key={v.voiceURI} value={v.voiceURI}>{v.name} ({v.lang})</option>)}
                </select>
              </label>
            </div>
          )}

          <div className="relative flex min-h-0 flex-1">
            <section className="relative min-h-[60vh] flex-1 bg-canvas">
              {error && <div className="absolute left-4 right-4 top-4 z-10 rounded border border-danger-line bg-danger-surface px-4 py-3 font-mono text-xs text-danger-ink">{error}</div>}
              {!current && !loadingBook && (
                <div className="mx-auto max-w-xl px-6 py-16 text-center text-muted">
                  <div className="font-serif text-5xl font-bold text-ink">ShadowNovels</div>
                  <div className="mx-auto my-5 h-[3px] w-20 bg-line" />
                  <p className="text-lg text-ink">Your local shelf, on the big screen.</p>
                  <p className="mt-3 leading-7">Pick an EPUB from the library. Progress saves locally and syncs live with your phone over LAN.</p>
                  <p className="mt-3 font-mono text-xs">Tip: use ← / → to turn pages.</p>
                </div>
              )}
              <div ref={viewerRef} style={{ backgroundColor: current ? THEME_BGS[prefs.theme] : "transparent" }} className={`absolute inset-3 overflow-hidden transition-opacity sm:inset-5 ${current ? "rounded-3xl shadow-2xl" : ""} ${loadingBook ? "opacity-35" : "opacity-100"}`} />
              {finished && current && !loadingBook && (
                <div key={current.id} aria-hidden="true" className={`${stampAnimate ? "anim-stamp-in" : "stamp-settled"} pointer-events-none absolute right-6 top-6 z-10 flex items-center gap-1.5 rounded-lg border-2 px-3 py-1.5 font-mono text-label font-semibold uppercase tracking-caption sm:right-10 sm:top-10 ${prefs.theme === "dark" ? "border-accent text-accent" : "border-accent-deep text-accent-deep"}`}>
                  <SealCheckIcon size={15} weight="bold" />Finished
                </div>
              )}
            </section>

            {tocAnim.mounted && (
              <ContentsDrawer animClass={tocAnim.closing ? "anim-drawer-out" : undefined} rows={tocRows} totalChapters={totalChapters} tocQuery={tocQuery} onTocQueryChange={setTocQuery} isCurrent={isCurrentToc} onSelect={(item) => { void renditionRef.current?.display(item.href); if (prefs.pinnedDrawer !== "toc") setTocOpen(false); }} onClose={() => closeDrawers()} drawerRef={tocDrawerRef} pinned={prefs.pinnedDrawer === "toc"} onTogglePin={() => togglePin("toc")} />
            )}

            {appearanceAnim.mounted && (
              <AppearanceDrawer animClass={appearanceAnim.closing ? "anim-drawer-out" : undefined} prefs={prefs} fonts={fontsQ.data?.fonts || []} onUploadFont={(f) => void onUploadFont(f)} onPrefsChange={(patch) => { setPrefs((prev) => ({ ...prev, ...patch })); if (typeof patch.spread === "boolean" && patch.spread !== prefs.spread) void applySpread(patch.spread, { ...prefs, ...patch }); }} onClose={() => closeDrawers()} drawerRef={appearanceDrawerRef} pinned={prefs.pinnedDrawer === "appearance"} onTogglePin={() => togglePin("appearance")} />
            )}

            {findAnim.mounted && (
              <FindDrawer animClass={findAnim.closing ? "anim-drawer-out" : undefined} query={findQuery} onQueryChange={setFindQuery} onSearch={() => void runFind()} results={findResults} progress={findProgress} searching={findSearching} onSelect={(hit) => { void renditionRef.current?.display(hit.cfi || hit.href); setFindOpen(false); }} onClose={() => setFindOpen(false)} drawerRef={findDrawerRef} />
            )}

            {highlightsAnim.mounted && (
              <HighlightsDrawer animClass={highlightsAnim.closing ? "anim-drawer-out" : undefined}
                items={bookHighlights.map((rec) => ({ rec, label: highlightLabel(rec.chapterHref) }))}
                onSelect={(rec) => { const target = rec.cfi || rec.chapterHref; if (target) void renditionRef.current?.display(target); setHighlightsOpen(false); }}
                onDelete={(rec) => void deleteHighlight(rec)}
                onClose={() => setHighlightsOpen(false)}
                drawerRef={highlightsDrawerRef}
              />
            )}

            {pairingAnim.mounted && (
              <PairingDrawer animClass={pairingAnim.closing ? "anim-drawer-out" : undefined} pairUrl={pairUrl} appLink={appLink} pairPayload={pairPayload} urls={infoQ.data?.urls || [window.location.origin]} syncStatus={syncStatus} onClose={() => closeDrawers()} onDownloadBackup={() => void downloadBackup()} onRestore={(f) => void restoreBackup(f)} backups={backupsQ.data?.backups || []} onRestoreBackup={(n) => void restoreBackupByName(n)} historyBooks={(booksQ.data?.books || []).map((b) => ({ id: b.id, name: bookLabel(b.name) }))} onHistoryRestored={() => void qc.invalidateQueries({ queryKey: ["books"] })} drawerRef={pairingDrawerRef} />
            )}

            {historyAnim.mounted && (
              <HistoryDrawer animClass={historyAnim.closing ? "anim-drawer-out" : undefined} books={books} progress={progress} onOpenBook={(b) => { void openBook(b); setHistoryOpen(false); }} onClose={() => setHistoryOpen(false)} drawerRef={historyDrawerRef} />
            )}

            {statsAnim.mounted && (
              <StatsDrawer animClass={statsAnim.closing ? "anim-drawer-out" : undefined} books={books} progress={progress} onClose={() => setStatsOpen(false)} drawerRef={statsDrawerRef} />
            )}

            {librarySearchAnim.mounted && (
              <LibrarySearchDrawer animClass={librarySearchAnim.closing ? "anim-drawer-out" : undefined} query={globalQ} onQueryChange={setGlobalQ} results={globalResults} fetching={globalSearchQ.isFetching} onSelect={(hit) => { const b = books.find((x) => x.id === hit.id); if (b) void openBook(b, hit.href); setLibrarySearchOpen(false); }} onClose={() => setLibrarySearchOpen(false)} drawerRef={librarySearchDrawerRef} />
            )}

          </div>

          <footer className={`flex items-center justify-between gap-3 border-t border-line bg-panel px-4 py-2.5 transition-opacity duration-300 ${chromeCls}`}>
            <button className="flex items-center gap-1 font-serif text-sm text-soft transition-transform hover:text-ink active:scale-95 disabled:opacity-40" disabled={!current} onClick={() => stepChapter(-1)}><CaretLeftIcon size={15} />Previous chapter</button>
            <span className="hidden font-mono text-label uppercase tracking-caption text-muted sm:block">{footerCenter || syncNote}</span>
            <span role="status" className="sr-only">{status}</span>
            <button className="flex items-center gap-1 font-serif text-sm text-soft transition-transform hover:text-ink active:scale-95 disabled:opacity-40" disabled={!current} onClick={() => stepChapter(1)}>Next chapter<CaretRightIcon size={15} /></button>
          </footer>

          {pendingSel && current && (
            <div className="anim-pop-in fixed bottom-16 left-1/2 z-40 w-[min(520px,calc(100vw-24px))] -translate-x-1/2 rounded-2xl border border-line bg-panel p-3 shadow-2xl">
              <div className="line-clamp-2 text-sm text-soft">“{pendingSel.text}”</div>
              <div className="mt-2 flex gap-2">
                <input value={noteDraft} onChange={(e) => setNoteDraft(e.target.value)} placeholder="Note (optional)" className="min-w-0 flex-1 rounded border border-line bg-well px-3 py-2 text-sm text-ink" onKeyDown={(e) => { if (e.key === "Enter") void savePendingHighlight(); }} />
                <button className="flex items-center gap-1.5 rounded-full border border-ink bg-ink px-4 py-2 font-serif text-sm font-semibold text-canvas transition-transform hover:bg-soft active:scale-95" onClick={() => void savePendingHighlight()}><HighlighterIcon size={15} />Highlight</button>
                <button className="flex items-center gap-1.5 rounded-full border border-line px-4 py-2 font-serif text-sm transition-transform hover:bg-raised active:scale-95" onClick={() => setPendingSel(null)}><XIcon size={14} />Cancel</button>
              </div>
            </div>
          )}

          {helpOpen && (
            <HelpDialog innerRef={helpRef} onClose={() => { setHelpOpen(false); helpBtnRef.current?.focus(); }} />
          )}

          <input ref={uploadInputRef} type="file" multiple accept=".epub,application/epub+zip" className="hidden" onChange={(e) => { void onUploadFiles(e.target.files); e.currentTarget.value = ""; }} />

          {dragActive && (
            <div className="pointer-events-none fixed inset-3 z-50 flex items-center justify-center rounded border-2 border-dashed border-soft bg-panel/85">
              <div className="text-center">
                <div className="font-serif text-2xl font-bold">Drop EPUBs to add them</div>
                <div className="mt-1 font-mono text-xs text-muted">They’ll appear in your library as soon as the upload finishes.</div>
              </div>
            </div>
          )}

        </main>
      </div>
    </div>
    </IconContext.Provider>
  );
}
