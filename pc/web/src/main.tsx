import React, { useEffect, useState } from "react";
import ReactDOM from "react-dom/client";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { App } from "./App";
import "./styles.css";

export type Book = { name: string; id: string; size: number; mtimeMs: number; title?: string | null; author?: string | null; hasCover?: boolean; chapters?: number };
export type BookmarkRec = { id: string; name: string; bookmarkType: number; updatedAt?: number; device?: string };
export type BookmarksPayload = { version: number; books: Record<string, BookmarkRec> };
export type ChapterHit = { name: string; id: string; bookTitle: string; chapter: string; href: string };
export type ProgressRec = {
  id: string;
  name: string;
  percent?: number;
  cfi?: string | null;
  chapterHref?: string | null;
  chapterIndex?: number | null;
  scrollOffset?: number | null;
  intraPercent?: number | null;
  updatedAt?: number;
  device?: string;
};
export type ProgressPayload = { version: number; books: Record<string, ProgressRec> };
export type ProgressBackupEntry = { name: string; savedAt: number; bookCount: number };
export type BooksResponse = { books: Book[]; progress: ProgressPayload };
export type InfoResponse = { name: string; version: string; port: number; urls: string[]; token?: string };

/** Pairing token injected into the page by the server for loopback sessions (spec #39). */
export function pageToken(): string | null {
  const t = (window as unknown as { __SN_TOKEN__?: string }).__SN_TOKEN__;
  return t && t.length ? t : null;
}

function fetchAuth(input: RequestInfo | URL, init?: RequestInit): Promise<Response> {
  const headers: Record<string, string> = { ...((init?.headers as Record<string, string> | undefined) || {}) };
  const t = pageToken();
  if (t) headers.Authorization = `Bearer ${t}`;
  return window.fetch(input, { ...init, headers });
}

const queryClient = new QueryClient({
  defaultOptions: { queries: { refetchOnWindowFocus: false, retry: 1 } },
});

async function asJson<T>(r: Response): Promise<T> {
  if (!r.ok) throw new Error((await r.text()) || r.statusText);
  return (await r.json()) as T;
}

export const api = {
  books: () => fetchAuth("/api/books").then((r) => asJson<BooksResponse>(r)),
  progress: () => fetchAuth("/api/progress").then((r) => asJson<ProgressPayload>(r)),
  info: () => fetchAuth("/api/info").then((r) => asJson<InfoResponse>(r)),
  bookmarks: () => fetchAuth("/api/bookmarks").then((r) => asJson<BookmarksPayload>(r)),
  saveBookmarks: (records: BookmarkRec[]) =>
    fetchAuth("/api/bookmarks", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ bookmarks: records }),
    }).then((r) => asJson<BookmarksPayload>(r)),
  deleteBook: (name: string) =>
    fetchAuth(`/api/book?name=${encodeURIComponent(name)}`, { method: "DELETE" }).then((r) => asJson<{ ok: boolean; name: string; id: string }>(r)),
  searchChapters: (q: string) =>
    fetchAuth(`/api/search?q=${encodeURIComponent(q)}`).then((r) => asJson<{ results: ChapterHit[] }>(r)),
  progressBackups: () => fetchAuth("/api/progress/backups").then((r) => asJson<{ backups: ProgressBackupEntry[] }>(r)),
  restoreProgressBackup: (name: string) =>
    fetchAuth("/api/progress/restore", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ backup: name }),
    }).then((r) => asJson<ProgressPayload>(r)),
  progressHistory: (book: string) =>
    fetchAuth(`/api/progress/history?book=${encodeURIComponent(book)}`).then((r) =>
      asJson<{ book: string; entries: { recordedAt: number; record: ProgressRec }[] }>(r)
    ),
  restoreHistoryProgress: (book: string, recordedAt: number) =>
    fetchAuth("/api/progress/history/restore", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ book, recordedAt }),
    }).then((r) => asJson<ProgressPayload>(r)),
  progressBackup: async (): Promise<Blob> => {
    const r = await fetchAuth("/api/progress/backup/latest");
    if (!r.ok) throw new Error((await r.text()) || r.statusText);
    return r.blob();
  },
  restoreProgress: (payload: unknown) =>
    fetchAuth("/api/progress/restore", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify(payload),
    }).then((r) => asJson<ProgressPayload>(r)),
  saveProgress: (book: ProgressRec) =>
    fetchAuth("/api/progress", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ book }),
    }).then((r) => asJson<ProgressPayload>(r)),
  highlights: () => fetchAuth("/api/highlights").then((r) => asJson<HighlightsPayload>(r)),
  stats: () => fetchAuth("/api/stats").then((r) => asJson<{ stats: StatsSnapshot }>(r)),
  ttsStatus: () => fetchAuth("/api/tts/status").then((r) => asJson<{ available: boolean; voices: string[] }>(r)),
  updateCheck: () => fetchAuth("/api/update-check").then((r) => asJson<{ current: string; latest: string | null; newer: boolean; url: string | null; assetUrl?: string | null }>(r)),
  applyUpdate: () =>
    fetchAuth("/api/update-apply", { method: "POST", headers: { "Content-Type": "application/json" }, body: "{}" }).then(async (r) => {
      if (!r.ok) throw new Error((await r.text()) || r.statusText);
      return asJson<{ ok: boolean; version?: string; files?: number }>(r);
    }),
  synthesize: async (text: string, voice: string, ratePct: number): Promise<Blob> => {
    const r = await fetchAuth("/api/tts/synthesize", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ text, voice, rate: ratePct }),
    });
    if (!r.ok) throw new Error("synthesis failed");
    return r.blob();
  },
  saveHighlights: (records: HighlightRec[]) =>
    fetchAuth("/api/highlights", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ highlights: records }),
    }).then((r) => asJson<HighlightsPayload>(r)),
  upload: async (file: File) => {
    const r = await fetchAuth(`/api/upload?name=${encodeURIComponent(file.name)}`, {
      method: "POST",
      headers: { "Content-Type": "application/epub+zip" },
      body: file,
    });
    return asJson<{ ok: boolean; name: string; size: number }>(r);
  },
  fonts: () => fetchAuth("/api/fonts").then((r) => asJson<{ fonts: string[] }>(r)),
  uploadFont: async (file: File) => {
    const r = await fetchAuth(`/api/fonts?name=${encodeURIComponent(file.name)}`, {
      method: "POST",
      body: file,
    });
    return asJson<{ ok: boolean; name: string; size: number }>(r);
  },
};

export function pctValue(rec?: ProgressRec | null): number {
  if (!rec || typeof rec.percent !== "number") return 0;
  return Math.max(0, Math.min(100, Math.round(rec.percent * 100)));
}
/** Display label that keeps early progress visible: 0.29% at chapter 9 of 3573, not a misleading 0%. */
export function pctLabel(rec?: Pick<ProgressRec, "percent"> | null): string {
  if (!rec || typeof rec.percent !== "number") return "0%";
  const p = Math.max(0, Math.min(100, rec.percent * 100));
  if (p === 0) return "0%";
  if (p < 1) return `${parseFloat(p.toFixed(2))}%`;
  if (p < 10) return `${parseFloat(p.toFixed(1))}%`;
  return `${Math.round(p)}%`;
}
export function bookLabel(name: string): string {
  const base = name.split("/").pop() || name;
  return base.replace(/\.epub$/i, "");
}

export function fmtWhen(ts?: number): string | null { return ts ? new Date(ts).toLocaleString() : null; }
export function recMeta(rec?: ProgressRec | null): string {
  if (!rec) return "Not started";
  return [pctLabel(rec), rec.device && rec.device !== "pc" ? rec.device : null].filter(Boolean).join(" · ");
}

export type HighlightRec = {
  id: string;
  bookId: string;
  name?: string;
  chapterHref?: string | null;
  chapterIndex?: number | null;
  cfi: string;
  text: string;
  note?: string;
  color?: string;
  createdAt?: number;
  updatedAt?: number;
  device?: string;
  deleted?: boolean;
};
export type HighlightsPayload = { version: number; highlights: Record<string, HighlightRec> };

export type WrappedStats = {
  totalBooks: number;
  inProgress: number;
  finished: number;
  notStarted: number;
  highlightCount: number;
  activeDays30: number;
  activity14: number[]; // history entries per day, oldest first, len 14
  largestBook: string | null;
  largestSizeMb: number;
};

/** Conservative sentence splitter for TTS (spec #51). Abbreviations may
 * split early; acceptable for read-aloud cadence. */
export function splitSentences(text: string): string[] {
  const clean = text.replace(/\s+/g, " ").trim();
  if (!clean) return [];
  const parts = clean.match(/[^.!?…]+[.!?…]+["”'’)\]]*\s*|[^.!?…]+$/g) || [clean];
  return parts.map((s) => s.trim()).filter(Boolean);
}

export function highlightChapterLabel(rec: HighlightRec): string {
  if (rec.chapterIndex != null) return `Ch. ${rec.chapterIndex + 1}`;
  if (rec.chapterHref) {
    const base = rec.chapterHref.split("/").pop() || "";
    return base.replace(/\.(xhtml|html)$/i, "");
  }
  return "Unknown chapter";
}

function liveHighlights(recs: HighlightRec[]): HighlightRec[] {
  return recs
    .filter((r) => !r.deleted && (r.text || "").trim().length > 0)
    .sort((a, b) => (a.createdAt || 0) - (b.createdAt || 0));
}

/** Markdown export for one book's highlights (spec #53 / backlog #19). */
export function highlightsToMarkdown(recs: HighlightRec[], bookName: string): string {
  const live = liveHighlights(recs);
  const lines: string[] = [`# ${bookName || "Highlights"}`, ""];
  for (const r of live) {
    for (const line of r.text.split(/\r?\n/)) lines.push(`> ${line}`);
    if (r.note) lines.push(`> — note: ${r.note}`);
    const when = r.createdAt ? new Date(r.createdAt).toISOString().slice(0, 10) : "";
    lines.push(`> — ${highlightChapterLabel(r)}${when ? ` · ${when}` : ""}`);
    lines.push("");
  }
  return lines.join("\n");
}

export function downloadTextFile(filename: string, text: string, mime: string): void {
  const blob = new Blob([text], { type: mime });
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = filename;
  a.click();
  URL.revokeObjectURL(url);
}

/** Reading Wrapped aggregation (spec #54 / backlog #20). Pure over already-synced data. */
export function computeWrapped(
  books: Book[],
  progress: Record<string, ProgressRec>,
  highlightCount: number,
  histories: Record<string, { recordedAt: number }[]>,
  now: number
): WrappedStats {
  let inProgress = 0;
  let finished = 0;
  let notStarted = 0;
  let largest: Book | null = null;
  for (const b of books) {
    const pct = progress[b.id]?.percent || 0;
    if (pct >= 0.995) finished++;
    else if (pct > 0) inProgress++;
    else notStarted++;
    if (!largest || b.size > largest.size) largest = b;
  }
  const dayMs = 24 * 60 * 60 * 1000;
  const dayKey = (t: number) => Math.floor(t / dayMs);
  const today = dayKey(now);
  const activeDays = new Set<number>();
  const activity14 = new Array<number>(14).fill(0);
  for (const entries of Object.values(histories)) {
    for (const e of entries) {
      const d = dayKey(e.recordedAt);
      if (d > today - 30 && d <= today) activeDays.add(d);
      const ago = today - d;
      if (ago >= 0 && ago < 14) activity14[13 - ago]++;
    }
  }
  return {
    totalBooks: books.length,
    inProgress,
    finished,
    notStarted,
    highlightCount,
    activeDays30: activeDays.size,
    activity14,
    largestBook: largest ? largest.title || bookLabel(largest.name) : null,
    largestSizeMb: largest ? Math.round((largest.size / (1024 * 1024)) * 10) / 10 : 0,
  };
}

export type SidebarMode = "open" | "rail";
export const SIDEBAR_WIDTH_DEFAULT = 320;
export const SIDEBAR_WIDTH_MIN = 240;
export const SIDEBAR_WIDTH_MAX = 520;
export type PinnedDrawer = "none" | "toc" | "appearance";
export type ReaderPrefs = {
  theme: "paper" | "sepia" | "dark"; fontSize: number; lineHeight: number; width: number;
  sidebarMode: SidebarMode; sidebarWidth: number; pinnedDrawer: PinnedDrawer; autoHideChrome: boolean;
  spread: boolean; fontFamily: string; shelfView: "list" | "gallery";
  ttsRate: number; ttsVoice: string;
};
export const defaultPrefs: ReaderPrefs = {
  theme: "paper", fontSize: 19, lineHeight: 1.75, width: 860,
  sidebarMode: "open", sidebarWidth: SIDEBAR_WIDTH_DEFAULT, pinnedDrawer: "none", autoHideChrome: true,
  spread: false, fontFamily: "serif", shelfView: "list",
  ttsRate: 1, ttsVoice: "",
};
export const PREFS_KEY = "shadownovels.reader.prefs";
export function loadPrefs(): ReaderPrefs {
  try {
    const p = { ...defaultPrefs, ...(JSON.parse(localStorage.getItem(PREFS_KEY) || "{}") as Partial<ReaderPrefs>) };
    if (p.sidebarMode !== "open" && p.sidebarMode !== "rail") p.sidebarMode = "open";
    p.sidebarWidth = typeof p.sidebarWidth === "number" && Number.isFinite(p.sidebarWidth) ? clamp(Math.round(p.sidebarWidth), SIDEBAR_WIDTH_MIN, SIDEBAR_WIDTH_MAX) : SIDEBAR_WIDTH_DEFAULT;
    return p;
  }
  catch { return { ...defaultPrefs }; }
}
export function savePrefs(prefs: ReaderPrefs): void { localStorage.setItem(PREFS_KEY, JSON.stringify(prefs)); }

/**
 * Keeps a panel mounted for its exit animation: `closing` is true during the
 * 200ms drawer-out run, then the panel unmounts. Reduced-motion users get an
 * instant unmount (the CSS animation is disabled for them too).
 */
export function useAnimatedOpen(open: boolean, duration = 200): { mounted: boolean; closing: boolean } {
  const [mounted, setMounted] = useState(open);
  const [closing, setClosing] = useState(false);
  useEffect(() => {
    if (open) { setMounted(true); setClosing(false); return; }
    if (!mounted) return;
    const reduced = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    if (reduced) { setMounted(false); return; }
    setClosing(true);
    const timer = window.setTimeout(() => { setMounted(false); setClosing(false); }, duration);
    return () => window.clearTimeout(timer);
  }, [open, mounted, duration]);
  return { mounted, closing };
}

export function subscribeEvents(onProgress: () => void, onBooks: () => void, onBookmarks?: () => void, onHighlights?: () => void): () => void {
  let es: EventSource | null = null;
  let closed = false;
  let timer: number | null = null;
  const connect = () => {
    if (closed) return;
    const tok = pageToken();
    es = new EventSource(tok ? `/api/events?token=${encodeURIComponent(tok)}` : "/api/events");
    es.addEventListener("progress", onProgress);
    es.addEventListener("books", onBooks);
    if (onBookmarks) es.addEventListener("bookmarks", onBookmarks);
    if (onHighlights) es.addEventListener("highlights", onHighlights);
    es.onerror = () => {
      es?.close();
      if (!closed) timer = window.setTimeout(connect, 3000);
    };
  };
  connect();
  return () => {
    closed = true;
    if (timer) window.clearTimeout(timer);
    es?.close();
  };
}

export function pickBestUrl(info?: InfoResponse): string {
  if (!info) return window.location.origin;
  const urls = info.urls || [];
  const nonLocal = urls.find((u) => !u.includes("127.0.0.1") && !u.includes("localhost"));
  return nonLocal || urls[0] || window.location.origin;
}

export type SortMode = "recent" | "title" | "progress" | "longest" | "highlighted";
export type ShelfFilter = "all" | "reading" | "finished" | "notstarted" | "bookmarked" | "recentfinished" | "onhold" | "plan";
export function sortBooks(books: Book[], progress: Record<string, ProgressRec>, q: string, mode: SortMode, filter: ShelfFilter = "all", bookmarks?: Record<string, BookmarkRec>, highlightCounts?: Record<string, number>): Array<Book & { rec?: ProgressRec }> {
  const query = q.trim().toLowerCase();
  let items = books.map((b) => ({ ...b, rec: progress[b.id] }));
  if (query) items = items.filter((b) => bookLabel(b.name).toLowerCase().includes(query) || b.name.toLowerCase().includes(query) || (b.title || "").toLowerCase().includes(query) || (b.author || "").toLowerCase().includes(query));
  if (filter === "reading") items = items.filter((b) => { const p = pctValue(b.rec); return p > 0 && p < 100; });
  else if (filter === "finished") items = items.filter((b) => pctValue(b.rec) >= 100);
  else if (filter === "recentfinished") items = items.filter((b) => pctValue(b.rec) >= 100);
  else if (filter === "notstarted") items = items.filter((b) => !b.rec || pctValue(b.rec) === 0);
  else if (filter === "bookmarked") items = items.filter((b) => Boolean(bookmarks?.[b.id]?.bookmarkType));
  else if (filter === "onhold") items = items.filter((b) => bookmarks?.[b.id]?.bookmarkType === 4);
  else if (filter === "plan") items = items.filter((b) => bookmarks?.[b.id]?.bookmarkType === 1);
  items.sort((a, b) => {
    if (filter === "recentfinished") return (b.rec?.updatedAt || 0) - (a.rec?.updatedAt || 0);
    if (mode === "title") return bookLabel(a.name).localeCompare(bookLabel(b.name));
    if (mode === "progress") return pctValue(b.rec) - pctValue(a.rec) || (b.rec?.updatedAt || 0) - (a.rec?.updatedAt || 0);
    if (mode === "longest") return (b.chapters || 0) - (a.chapters || 0) || bookLabel(a.name).localeCompare(bookLabel(b.name));
    if (mode === "highlighted") return (highlightCounts?.[b.id] || 0) - (highlightCounts?.[a.id] || 0) || (b.rec?.updatedAt || 0) - (a.rec?.updatedAt || 0);
    return (b.rec?.updatedAt || 0) - (a.rec?.updatedAt || 0) || bookLabel(a.name).localeCompare(bookLabel(b.name));
  });
  return items;
}

/** Phone reading-stats snapshot synced via /api/stats (spec #110). */
export type StatsSnapshot = {
  totalMs?: number;
  totalChapters?: number;
  currentStreak?: number;
  bestStreak?: number;
  todayMinutes?: number;
  weekMinutes?: number;
  monthMinutes?: number;
  weekHeightsMs?: number[];
  dailyGoalMin?: number;
  weeklyGoalMin?: number;
  customizations?: number;
  midnightOil?: number;
  updatedAt?: number;
};

export type StatsView = {
  level: number;
  levelTitle: string;
  levelProgress: number;
  progressHours: number;
  totalHours: number;
  streak: number;
  bestStreak: number;
  chapters: number;
  paceMinutes: number;
  todayMinutes: number;
  weekMinutes: number;
  dailyGoalMin: number;
  weeklyGoalMin: number;
  weekBarsMin: number[];
};

/** Mirrors the phone Reading Status formulas (5h per level, pace = minutes/chapters). */
export function computeStatsView(s: StatsSnapshot): StatsView {
  const totalMs = s.totalMs || 0;
  const totalHours = Math.floor(totalMs / 3600000);
  const level = Math.floor(totalHours / 5) + 1;
  const titles = ["Novice", "Apprentice", "Scholar", "Sage", "Legend"];
  const totalMinutes = Math.floor(totalMs / 60000);
  const chapters = s.totalChapters || 0;
  return {
    level,
    levelTitle: titles[Math.min(level - 1, titles.length - 1)] || titles[0],
    levelProgress: (totalHours % 5) / 5,
    progressHours: totalHours % 5,
    totalHours,
    streak: s.currentStreak || 0,
    bestStreak: s.bestStreak || 0,
    chapters,
    paceMinutes: chapters > 0 ? Math.floor(totalMinutes / chapters) : 0,
    todayMinutes: s.todayMinutes || 0,
    weekMinutes: s.weekMinutes || 0,
    dailyGoalMin: s.dailyGoalMin || 30,
    weeklyGoalMin: s.weeklyGoalMin || 180,
    weekBarsMin: (s.weekHeightsMs || []).map((ms) => Math.round(ms / 60000)),
  };
}

export function clamp(n: number, min: number, max: number): number {
  return Math.max(min, Math.min(max, n));
}

export function makeProgressRecord(
  book: Book,
  cfi: string | null,
  percent: number,
  href: string | null,
  chapterIndex: number | null = null,
  exact?: { scrollOffset: number; intraPercent: number } | null,
): ProgressRec {
  return {
    id: book.id,
    name: book.name,
    cfi,
    percent: clamp(percent, 0, 1),
    chapterHref: href,
    chapterIndex,
    scrollOffset: exact?.scrollOffset ?? null,
    intraPercent: exact?.intraPercent ?? null,
    updatedAt: Date.now(),
    device: "pc",
  };
}

export function statusFromError(e: unknown): string {
  if (e instanceof Error && e.message) return e.message;
  return "Something went wrong";
}

export function isEditableTarget(target: EventTarget | null): boolean {
  const el = target as HTMLElement | null;
  if (!el) return false;
  const tag = el.tagName;
  return tag === "INPUT" || tag === "TEXTAREA" || tag === "SELECT" || el.isContentEditable;
}

export function connectionLabel(online: boolean, lastEventAt: number | null): string {
  if (!online) return "Offline";
  if (!lastEventAt) return "Connected";
  const seconds = Math.floor((Date.now() - lastEventAt) / 1000);
  if (seconds < 10) return "Live";
  return `Live ${seconds}s ago`;
}

if ("serviceWorker" in navigator) {
  window.addEventListener("load", () => {
    navigator.serviceWorker.register("/sw.js").catch(() => {});
  });
}

ReactDOM.createRoot(document.getElementById("root")!).render(
  <React.StrictMode>
    <QueryClientProvider client={queryClient}>
      <App />
    </QueryClientProvider>
  </React.StrictMode>,
);
