import { useCallback, useEffect, useMemo, useRef, useState, type RefObject } from "react";
import { QRCodeSVG } from "qrcode.react";
import { CopyIcon, DownloadSimpleIcon, MagnifyingGlassIcon, PushPinIcon, TrashIcon, UploadSimpleIcon, XIcon } from "@phosphor-icons/react";
import { api, bookLabel, computeStatsView, computeWrapped, downloadTextFile, fmtWhen, highlightsToMarkdown, pageToken, pctLabel, pctValue, type Book, type ChapterHit, type HighlightRec, type ProgressBackupEntry, type ProgressRec, type ReaderPrefs, type StatsSnapshot, type WrappedStats } from "./main";

export type TocItem = { id: string; href: string; label: string; subitems?: TocItem[] };

export type ContentsRow =
  | { kind: "group"; label: string; count: number }
  | { kind: "chapter"; item: TocItem; num: number; label: string };

type ContentsDrawerProps = {
  rows: ContentsRow[];
  totalChapters: number;
  tocQuery: string;
  onTocQueryChange: (value: string) => void;
  isCurrent: (item: TocItem) => boolean;
  onSelect: (item: TocItem) => void;
  onClose: () => void;
  drawerRef: RefObject<HTMLElement | null>;
  pinned: boolean;
  onTogglePin: () => void;
  animClass?: string;
};

const TOC_PAD = 8;
const TOC_OVERSCAN = 320;

export function ContentsDrawer(p: ContentsDrawerProps) {
  const rootCls = `${p.animClass ?? "anim-drawer-in"} ${p.pinned ? "relative flex w-full max-w-[360px] shrink-0 flex-col border-l border-line bg-panel max-lg:fixed max-lg:inset-y-0 max-lg:right-0 max-lg:z-20 max-lg:shadow-2xl" : "absolute inset-y-0 right-0 z-20 flex w-full max-w-[360px] flex-col border-l border-line bg-panel shadow-2xl"}`;
  // Virtualized list (spec #46 / backlog #9): only rows intersecting the
  // viewport (+overscan) are mounted; heights are measured from the first
  // rendered row of each kind, then prefix-summed for spacer offsets.
  const scrollRef = useRef<HTMLDivElement | null>(null);
  const [vp, setVp] = useState({ top: 0, h: 600 });
  const [heights, setHeights] = useState({ group: 36, chapter: 40 });
  const measured = useRef({ group: false, chapter: false });
  const rafPending = useRef(false);

  const offsets = useMemo(() => {
    const out = new Array<number>(p.rows.length + 1).fill(0);
    for (let i = 0; i < p.rows.length; i++) {
      out[i + 1] = out[i] + (p.rows[i].kind === "group" ? heights.group : heights.chapter);
    }
    return out;
  }, [p.rows, heights]);

  const currentIdx = useMemo(
    () => p.rows.findIndex((r) => r.kind === "chapter" && p.isCurrent(r.item)),
    [p.rows, p.isCurrent]
  );

  const jumpToCurrent = useCallback(() => {
    const c = scrollRef.current;
    if (!c || currentIdx < 0) return;
    c.scrollTop = Math.max(0, TOC_PAD + offsets[currentIdx] - c.clientHeight / 2);
  }, [currentIdx, offsets]);

  const jumpKeyRef = useRef("");
  useEffect(() => {
    if (p.tocQuery || currentIdx < 0) return;
    const first = p.rows.find((r) => r.kind === "chapter");
    const key = `${p.rows.length}|${currentIdx}|${first && first.kind === "chapter" ? first.item.href : ""}`;
    if (jumpKeyRef.current === key) return;
    jumpKeyRef.current = key;
    jumpToCurrent();
  }, [p.rows, p.tocQuery, currentIdx, jumpToCurrent]);

  useEffect(() => {
    const el = scrollRef.current;
    if (!el) return;
    setVp({ top: el.scrollTop, h: el.clientHeight });
    const ro = new ResizeObserver(() => setVp({ top: el.scrollTop, h: el.clientHeight }));
    ro.observe(el);
    return () => ro.disconnect();
  }, []);

  const onScroll = () => {
    if (rafPending.current) return;
    rafPending.current = true;
    requestAnimationFrame(() => {
      rafPending.current = false;
      const el = scrollRef.current;
      if (el) setVp({ top: el.scrollTop, h: el.clientHeight });
    });
  };

  const start = useMemo(() => {
    const from = Math.max(0, vp.top - TOC_PAD - TOC_OVERSCAN);
    let lo = 0;
    let hi = p.rows.length;
    while (lo < hi) {
      const mid = (lo + hi) >> 1;
      if (offsets[mid + 1] <= from) lo = mid + 1; else hi = mid;
    }
    return lo;
  }, [vp.top, offsets, p.rows.length]);

  const end = useMemo(() => {
    const to = vp.top - TOC_PAD + vp.h + TOC_OVERSCAN;
    let lo = start;
    let hi = p.rows.length;
    while (lo < hi) {
      const mid = (lo + hi) >> 1;
      if (offsets[mid] < to) lo = mid + 1; else hi = mid;
    }
    return lo;
  }, [vp.top, vp.h, offsets, p.rows.length, start]);

  const measureChapter = (el: HTMLButtonElement | null) => {
    if (el && !measured.current.chapter) {
      measured.current.chapter = true;
      setHeights((h) => ({ ...h, chapter: el.offsetHeight || h.chapter }));
    }
  };
  const measureGroup = (el: HTMLDivElement | null) => {
    if (el && !measured.current.group) {
      measured.current.group = true;
      setHeights((h) => ({ ...h, group: el.offsetHeight || h.group }));
    }
  };
  return (
    <aside id="contents-drawer" ref={p.drawerRef} role="dialog" aria-label="Contents" className={rootCls}>
      <div className="flex items-start justify-between gap-3 border-b border-line p-4">
        <div className="font-serif text-2xl font-semibold">Contents</div>
        <div className="flex shrink-0 items-center gap-2">
          <button aria-pressed={p.pinned} title={p.pinned ? "Unpin panel" : "Pin panel beside the book"} className="flex items-center gap-1.5 rounded-full border border-line px-3.5 py-1.5 font-serif text-sm transition-transform hover:bg-raised active:scale-95" onClick={() => p.onTogglePin()}><PushPinIcon size={14} weight={p.pinned ? "fill" : "regular"} />{p.pinned ? "Unpin" : "Pin"}</button>
          <button aria-label="Close contents" title="Close" className="flex items-center justify-center rounded-full border border-line p-2 font-serif text-sm transition-transform hover:bg-raised active:scale-95" onClick={() => p.onClose()}><XIcon size={14} /></button>
        </div>
      </div>
      <div className="border-b border-line p-4">
        <label className="grid gap-1.5">
          <span className="font-mono text-label uppercase tracking-caption text-muted">Find a chapter</span>
          <input className="rounded-xl border border-line bg-well px-3.5 py-2.5 font-serif text-base italic outline-none placeholder:italic focus:border-soft" value={p.tocQuery} onChange={(e) => p.onTocQueryChange(e.target.value)} placeholder="Chapter title or number" />
        </label>
      </div>
      <div ref={scrollRef} onScroll={onScroll} className="relative min-h-0 flex-1 overflow-auto p-2">
        {p.totalChapters === 0 && <div className="p-3 font-serif text-sm text-muted">No table of contents found for this EPUB.</div>}
        {p.totalChapters > 0 && p.rows.length === 0 && <div className="p-3 font-serif text-sm text-muted">No chapters match this search.</div>}
        {p.rows.length > 0 && (
          <>
            <div style={{ height: offsets[start] }} aria-hidden="true" />
            {p.rows.slice(start, end).map((row, i) => {
              const idx = start + i;
              if (row.kind === "group") {
                return (
                  <div key={`group-${row.label}-${idx}`} ref={measureGroup} className="px-3 pt-4 pb-1 font-mono text-label uppercase tracking-caption text-muted">{row.label} · {row.count}</div>
                );
              }
              const active = p.isCurrent(row.item);
              return (
                <button key={row.item.id || row.item.href} ref={measureChapter} aria-current={active ? "true" : undefined} aria-posinset={row.num} aria-setsize={p.totalChapters} className={`flex w-full items-center justify-between gap-3 rounded-xl px-3 py-2 text-left ${active ? "bg-selected" : "hover:bg-row-hover"}`} onClick={() => p.onSelect(row.item)}>
                  <span className={`truncate font-serif text-base ${active ? "font-semibold text-ink" : "text-soft"}`}>{row.label}</span>
                  <span className="shrink-0 font-mono text-label text-muted">{String(row.num).padStart(3, "0")}</span>
                </button>
              );
            })}
            <div style={{ height: offsets[p.rows.length] - offsets[end] }} aria-hidden="true" />
          </>
        )}
      </div>
      <div className="flex items-center justify-between border-t border-line px-4 py-3 font-mono text-label uppercase tracking-caption text-muted">
        <span>{p.totalChapters.toLocaleString()} chapters</span>
        <button className="hover:text-ink" onClick={jumpToCurrent}>Jump to current</button>
      </div>
    </aside>
  );
}

type AppearanceDrawerProps = {
  prefs: ReaderPrefs;
  fonts: string[];
  onUploadFont: (file: File | null) => void;
  onPrefsChange: (patch: Partial<ReaderPrefs>) => void;
  onClose: () => void;
  drawerRef: RefObject<HTMLElement | null>;
  pinned: boolean;
  onTogglePin: () => void;
  animClass?: string;
};

export function AppearanceDrawer(p: AppearanceDrawerProps) {
  const prefs = p.prefs;
  return (
    <aside id="appearance-drawer" ref={p.drawerRef} role="dialog" aria-label="Appearance" className={`${p.animClass ?? "anim-drawer-in"} ${p.pinned ? "relative flex w-full max-w-[360px] shrink-0 flex-col border-l border-line bg-panel max-lg:fixed max-lg:inset-y-0 max-lg:right-0 max-lg:z-20 max-lg:shadow-2xl" : "absolute inset-y-0 right-0 z-20 flex w-full max-w-[360px] flex-col border-l border-line bg-panel shadow-2xl"}`}>
      <div className="flex items-start justify-between gap-3 border-b border-line p-4">
        <div className="font-serif text-2xl font-semibold">Reading view</div>
        <div className="flex shrink-0 items-center gap-2">
          <button aria-pressed={p.pinned} title={p.pinned ? "Unpin panel" : "Pin panel beside the book"} className="flex items-center gap-1.5 rounded-full border border-line px-3.5 py-1.5 font-serif text-sm transition-transform hover:bg-raised active:scale-95" onClick={() => p.onTogglePin()}><PushPinIcon size={14} weight={p.pinned ? "fill" : "regular"} />{p.pinned ? "Unpin" : "Pin"}</button>
          <button aria-label="Close appearance" title="Close" className="flex items-center justify-center rounded-full border border-line p-2 font-serif text-sm transition-transform hover:bg-raised active:scale-95" onClick={() => p.onClose()}><XIcon size={14} /></button>
        </div>
      </div>
      <div className="grid gap-4 overflow-auto p-4 font-mono text-xs text-soft">
        <div className="grid gap-2">
          <span className="font-mono text-label uppercase tracking-caption text-muted">Theme</span>
          <div className="grid grid-cols-3 gap-2" role="group" aria-label="Reading theme">
            {(["paper", "sepia", "dark"] as const).map((th) => (
              <button key={th} aria-pressed={prefs.theme === th} onClick={() => p.onPrefsChange({ theme: th })}
                className={`h-16 rounded-2xl border font-serif text-base ${prefs.theme === th ? "border-transparent ring-2 ring-soft" : "border-line"}`}
                style={{ background: th === "paper" ? "#EFE6D5" : th === "sepia" ? "#E7D8BE" : "#1c1a17", color: th === "dark" ? "#E7DDCC" : "#1A1612" }}>
                {th === "paper" ? "Paper" : th === "sepia" ? "Sepia" : "Dark"}
              </button>
            ))}
          </div>
        </div>
        <label className="grid gap-2"><span className="font-mono text-label uppercase tracking-caption text-muted">Typeface</span>
          <select className="rounded border border-line bg-well px-3 py-2" value={prefs.fontFamily} onChange={(e) => p.onPrefsChange({ fontFamily: e.target.value })}>
            <option value="serif">Newsreader (serif)</option>
            <option value="sans">Sans (clean)</option>
            <option value="mono">Mono</option>
            {p.fonts.map((f) => <option key={f} value={f}>{f}</option>)}
          </select>
        </label>
        <label className="flex cursor-pointer items-center justify-center gap-1.5 rounded border border-line px-3 py-2 text-center font-mono text-label transition-transform hover:bg-raised active:scale-[0.98]">
          <UploadSimpleIcon size={15} />Upload font (.ttf/.otf/.woff2)
          <input type="file" accept=".ttf,.otf,.woff,.woff2" className="hidden" onChange={(e) => { const f = e.target.files?.[0] ?? null; p.onUploadFont(f); e.currentTarget.value = ""; }} />
        </label>
        <label className="flex items-center justify-between gap-3">
          <span>Two-page spread</span>
          <input type="checkbox" checked={prefs.spread} onChange={(e) => p.onPrefsChange({ spread: e.target.checked })} />
        </label>
        <label className="grid gap-2"><span className="flex items-baseline justify-between"><span className="font-serif text-sm">Font size</span><span className="font-mono text-xs text-muted">{prefs.fontSize}px</span></span>
          <input type="range" min={15} max={28} step={1} value={prefs.fontSize} onChange={(e) => p.onPrefsChange({ fontSize: Number(e.target.value) })} />
        </label>
        <label className="grid gap-2"><span className="flex items-baseline justify-between"><span className="font-serif text-sm">Line height</span><span className="font-mono text-xs text-muted">{prefs.lineHeight}</span></span>
          <input type="range" min={1.4} max={2.0} step={0.05} value={prefs.lineHeight} onChange={(e) => p.onPrefsChange({ lineHeight: Number(e.target.value) })} />
        </label>
        <label className="grid gap-2"><span className="flex items-baseline justify-between"><span className="font-serif text-sm">Reading width</span><span className="font-mono text-xs text-muted">{prefs.width}px</span></span>
          <input type="range" min={620} max={980} step={20} value={prefs.width} onChange={(e) => p.onPrefsChange({ width: Number(e.target.value) })} />
        </label>
        <label className="flex items-center justify-between gap-3">
          <span className="font-serif text-base">Auto-hide bars when idle</span>
          <input type="checkbox" checked={prefs.autoHideChrome} onChange={(e) => p.onPrefsChange({ autoHideChrome: e.target.checked })} />
        </label>
        <p className="text-xs leading-5 text-muted">Appearance is saved on this device.</p>
      </div>
    </aside>
  );
}

type PairingDrawerProps = {
  pairUrl: string;
  appLink: string;
  pairPayload: string;
  urls: string[];
  syncStatus: { lastPhoneAt: number | null; lastPcAt: number | null; phoneCount: number; pcCount: number } | null;
  onClose: () => void;
  onDownloadBackup: () => void;
  onRestore: (file?: File | null) => void;
  backups: ProgressBackupEntry[];
  onRestoreBackup: (name: string) => void;
  historyBooks: { id: string; name: string }[];
  onHistoryRestored: () => void;
  drawerRef: RefObject<HTMLElement | null>;
  animClass?: string;
};

export function PairingDrawer(p: PairingDrawerProps) {
  const [confirmName, setConfirmName] = useState<string | null>(null);
  const [histBook, setHistBook] = useState<string>("");
  const [histEntries, setHistEntries] = useState<{ recordedAt: number; record: ProgressRec }[] | null>(null);
  const [confirmHist, setConfirmHist] = useState<number | null>(null);
  const [histBusy, setHistBusy] = useState(false);

  async function loadHistory(bookId: string) {
    setHistBook(bookId);
    setConfirmHist(null);
    if (!bookId) { setHistEntries(null); return; }
    try {
      const res = await api.progressHistory(bookId);
      setHistEntries(res.entries);
    } catch {
      setHistEntries([]);
    }
  }

  const [wrapped, setWrapped] = useState<WrappedStats | null>(null);
  useEffect(() => {
    let live = true;
    (async () => {
      try {
        const [booksRes, hl] = await Promise.all([api.books(), api.highlights()]);
        const hists: Record<string, { recordedAt: number }[]> = {};
        await Promise.all(
          booksRes.books.map(async (b) => {
            try {
              const h = await api.progressHistory(b.id);
              hists[b.id] = h.entries;
            } catch { /* book without history */ }
          })
        );
        if (!live) return;
        const hlCount = Object.values(hl.highlights).filter((r) => !r.deleted).length;
        setWrapped(computeWrapped(booksRes.books, booksRes.progress.books, hlCount, hists, Date.now()));
      } catch { /* stats are best-effort */ }
    })();
    return () => { live = false; };
  }, []);

  async function exportAllHighlights() {
    try {
      const hl = await api.highlights();
      const recs = Object.values(hl.highlights).filter((r) => !r.deleted);
      const nameById = new Map(p.historyBooks.map((b) => [b.id, b.name]));
      const byBook = new Map<string, HighlightRec[]>();
      for (const r of recs) {
        const name = r.name || nameById.get(r.bookId) || "Unknown book";
        const arr = byBook.get(r.bookId) || [];
        arr.push({ ...r, name });
        byBook.set(r.bookId, arr);
      }
      const parts = [...byBook.values()].map((list) => highlightsToMarkdown(list, list[0]?.name || "Highlights"));
      downloadTextFile("shadownovels-highlights.md", parts.join("\n"), "text/markdown");
    } catch { /* export is best-effort from the drawer */ }
  }

  async function restoreHistory(recordedAt: number) {
    if (!histBook) return;
    setHistBusy(true);
    try {
      await api.restoreHistoryProgress(histBook, recordedAt);
      p.onHistoryRestored();
      await loadHistory(histBook);
    } catch {
      // leave entries as-is; generic failure is visible via stale list
    } finally {
      setHistBusy(false);
      setConfirmHist(null);
    }
  }
  return (
    <aside id="pairing-drawer" ref={p.drawerRef} role="dialog" aria-label="Pair devices" className={`${p.animClass ?? "anim-drawer-in"} absolute inset-y-0 right-0 z-20 flex w-full max-w-[380px] flex-col border-l border-line bg-panel shadow-2xl`}>
      <div className="flex items-start justify-between gap-3 border-b border-line p-4">
        <div className="font-serif text-2xl font-semibold">Connect phone</div>
        <button aria-label="Close pairing" title="Close" className="flex items-center justify-center rounded-full border border-line p-2 font-serif text-sm transition-transform hover:bg-raised active:scale-95" onClick={() => p.onClose()}><XIcon size={14} /></button>
      </div>
      <div className="grid gap-4 overflow-auto p-4">
        <div className="rounded border border-line bg-well p-4">
          <div className="mx-auto w-fit rounded bg-white p-3"><QRCodeSVG value={p.pairPayload} size={180} includeMargin /></div>
          <p className="mt-3 text-center font-mono text-label text-muted">Scan with phone camera or ShadowNovels. QR opens the connect link.</p>
        </div>
        <label className="grid gap-2 font-mono text-xs text-soft">
          <span>PC URL</span>
          <input className="rounded-xl border border-line bg-well px-3.5 py-2.5 font-serif text-base text-ink" value={p.pairUrl} readOnly />
        </label>
        <div className="flex gap-2">
          <button className="flex items-center gap-1.5 rounded-full border border-line px-3.5 py-1.5 font-serif text-sm transition-transform hover:bg-raised active:scale-95" onClick={() => void navigator.clipboard?.writeText(p.pairUrl)}><CopyIcon size={14} />Copy URL</button>
          <button className="flex items-center gap-1.5 rounded-full border border-line px-3.5 py-1.5 font-serif text-sm transition-transform hover:bg-raised active:scale-95" onClick={() => void navigator.clipboard?.writeText(p.appLink)}><CopyIcon size={14} />Copy app link</button>
        </div>
        {p.syncStatus && (
          <div className="grid gap-2 rounded border border-line bg-well p-4 font-mono text-xs text-soft">
            <div className="text-label uppercase tracking-caption text-muted">Sync status</div>
            <div className="flex justify-between gap-3"><span>Last from phone</span><span>{fmtWhen(p.syncStatus.lastPhoneAt ?? undefined) || "never"}</span></div>
            <div className="flex justify-between gap-3"><span>Last from PC</span><span>{fmtWhen(p.syncStatus.lastPcAt ?? undefined) || "never"}</span></div>
            <div className="flex justify-between gap-3"><span>Books last written by</span><span>phone {p.syncStatus.phoneCount} · PC {p.syncStatus.pcCount}</span></div>
          </div>
        )}
        <div className="grid gap-2">
          <button className="flex items-center justify-center gap-1.5 rounded-full border border-line px-3.5 py-1.5 font-serif text-sm transition-transform hover:bg-raised active:scale-95" onClick={() => p.onDownloadBackup()}><DownloadSimpleIcon size={15} />Download progress backup</button>
          <label className="flex cursor-pointer items-center justify-center gap-1.5 rounded-full border border-line px-3.5 py-1.5 text-center font-serif text-sm transition-transform hover:bg-raised active:scale-95">
            <UploadSimpleIcon size={15} />Restore progress backup
            <input type="file" accept="application/json,.json" className="hidden" onChange={(e) => { const f = e.target.files?.[0]; p.onRestore(f); e.currentTarget.value = ""; }} />
          </label>
          {p.backups.length > 0 && (
            <div className="grid gap-2">
              <div className="text-label uppercase tracking-caption text-muted">Server snapshots</div>
              {p.backups.map((b) => (
                <div key={b.name} className="flex items-center justify-between gap-3 rounded border border-line bg-well px-3 py-2">
                  <span className="font-mono text-xs text-soft">{fmtWhen(b.savedAt) || b.name} · {b.bookCount} book{b.bookCount === 1 ? "" : "s"}</span>
                  {confirmName === b.name ? (
                    <span className="flex gap-2">
                      <button className="rounded border border-line px-3 py-1 font-serif text-xs transition-transform hover:bg-raised active:scale-95" onClick={() => { setConfirmName(null); p.onRestoreBackup(b.name); }}>Confirm restore</button>
                      <button className="rounded border border-line px-3 py-1 font-serif text-xs transition-transform hover:bg-raised active:scale-95" onClick={() => setConfirmName(null)}>Cancel</button>
                    </span>
                  ) : (
                    <button className="rounded border border-line px-3 py-1 font-serif text-xs transition-transform hover:bg-raised active:scale-95" onClick={() => setConfirmName(b.name)}>Restore</button>
                  )}
                </div>
              ))}
            </div>
          )}
          <div className="grid gap-2">
            <div className="text-label uppercase tracking-caption text-muted">Sync history</div>
            <select
              className="rounded-xl border border-line bg-well px-3 py-2 font-serif text-base text-ink"
              value={histBook}
              onChange={(e) => void loadHistory(e.target.value)}
            >
              <option value="">Choose a book…</option>
              {p.historyBooks.map((b) => (
                <option key={b.id} value={b.id}>{b.name}</option>
              ))}
            </select>
            {histEntries !== null && histEntries.length === 0 && (
              <p className="text-xs leading-5 text-muted">No displaced records yet — entries appear here when a push overwrites a record or loses to a newer one.</p>
            )}
            {histEntries?.map((e) => (
              <div key={e.recordedAt} className="flex items-center justify-between gap-2 rounded border border-line px-3 py-2 font-mono text-label text-soft">
                <span>
                  {fmtWhen(e.recordedAt) || e.recordedAt}
                  {" · "}
                  {e.record.device || "?"}
                  {" · "}
                  {e.record.chapterIndex != null ? `Ch. ${e.record.chapterIndex + 1}` : pctLabel(e.record)}
                </span>
                {confirmHist === e.recordedAt ? (
                  <span className="flex gap-2">
                    <button className="rounded border border-line px-3 py-1 font-serif text-xs transition-transform hover:bg-raised active:scale-95 disabled:opacity-50" disabled={histBusy} onClick={() => void restoreHistory(e.recordedAt)}>Confirm restore</button>
                    <button className="rounded border border-line px-3 py-1 font-serif text-xs transition-transform hover:bg-raised active:scale-95" onClick={() => setConfirmHist(null)}>Cancel</button>
                  </span>
                ) : (
                  <button className="rounded border border-line px-3 py-1 font-serif text-xs transition-transform hover:bg-raised active:scale-95" onClick={() => setConfirmHist(e.recordedAt)}>Restore</button>
                )}
              </div>
            ))}
          </div>
          {wrapped && (
            <div className="grid gap-2">
              <div className="text-label uppercase tracking-caption text-muted">Reading Wrapped</div>
              <div className="grid grid-cols-3 gap-2">
                {[
                  ["Books", wrapped.totalBooks],
                  ["In progress", wrapped.inProgress],
                  ["Finished", wrapped.finished],
                  ["Not started", wrapped.notStarted],
                  ["Highlights", wrapped.highlightCount],
                  ["Active days · 30d", wrapped.activeDays30],
                ].map(([label, value]) => (
                  <div key={label as string} className="rounded border border-line bg-well px-3 py-2 text-center">
                    <div className="font-serif text-xl font-semibold">{value}</div>
                    <div className="font-mono text-label uppercase tracking-wide text-muted">{label}</div>
                  </div>
                ))}
              </div>
              <div>
                <div className="mb-1 font-mono text-label uppercase tracking-wide text-muted">Sync activity · last 14 days</div>
                <div className="flex h-14 items-end gap-1">
                  {wrapped.activity14.map((n, i) => {
                    const max = Math.max(1, ...wrapped.activity14);
                    return (
                      <div key={i} title={`${n} entries`} className="flex-1 rounded-t bg-ink/70" style={{ height: `${Math.max(4, Math.round((n / max) * 100))}%` }} />
                    );
                  })}
                </div>
              </div>
              {wrapped.largestBook && (
                <p className="text-xs leading-5 text-muted">
                  Largest book: <span className="text-soft">{wrapped.largestBook}</span> ({wrapped.largestSizeMb} MB). Finished counts as ≥99.5% read.
                </p>
              )}
            </div>
          )}
          <div className="grid gap-2">
            <div className="text-label uppercase tracking-caption text-muted">Export highlights</div>
            <div className="flex gap-2">
              <button className="flex-1 rounded-full border border-line px-3 py-1.5 font-serif text-sm transition-transform hover:bg-raised active:scale-95" onClick={() => void exportAllHighlights()}>All books · .md</button>
            </div>
          </div>
          <p className="text-xs leading-5 text-muted">Progress snapshots save automatically on this PC before every change. Restore replaces current progress with the chosen file.</p>
        </div>
        <div className="grid gap-2">
          {p.urls.map((u) => (
            <div key={u} className="rounded border border-track bg-well px-3 py-2 font-mono text-label text-soft break-all">{u}</div>
          ))}
        </div>
        <p className="text-sm leading-6 text-muted">On phone: open ShadowNovels settings → PC sync → paste URL or scan QR (the QR includes the pairing token), then tap “Test PC connection”. The PC API rejects unpaired devices.</p>
      </div>
    </aside>
  );
}

export type FindHit = { href: string; label: string; snippet: string; cfi?: string };

type FindDrawerProps = {
  query: string;
  onQueryChange: (q: string) => void;
  onSearch: () => void;
  results: FindHit[];
  progress: string;
  searching: boolean;
  onSelect: (hit: FindHit) => void;
  onClose: () => void;
  drawerRef: RefObject<HTMLElement | null>;
  animClass?: string;
};

export function FindDrawer(p: FindDrawerProps) {
  return (
    <aside id="find-drawer" ref={p.drawerRef} role="dialog" aria-label="Find in book" className={`${p.animClass ?? "anim-drawer-in"} absolute inset-y-0 right-0 z-20 flex w-full max-w-[380px] flex-col border-l border-line bg-panel shadow-2xl`}>
      <div className="flex items-start justify-between gap-3 border-b border-line p-4">
        <div className="font-serif text-2xl font-semibold">Find in book</div>
        <button aria-label="Close find" title="Close" className="flex items-center justify-center rounded-full border border-line p-2 font-serif text-sm transition-transform hover:bg-raised active:scale-95" onClick={() => p.onClose()}><XIcon size={14} /></button>
      </div>
      <form className="border-b border-line p-4" onSubmit={(e) => { e.preventDefault(); p.onSearch(); }}>
        <label className="grid gap-1.5">
          <span className="font-mono text-label uppercase tracking-caption text-muted">Text to find</span>
          <div className="flex gap-2">
            <input autoFocus className="min-w-0 flex-1 rounded-xl border border-line bg-well px-3.5 py-2.5 font-serif text-base italic outline-none placeholder:italic focus:border-soft" value={p.query} onChange={(e) => p.onQueryChange(e.target.value)} placeholder="Word or phrase" />
            <button type="submit" className="flex items-center gap-1.5 rounded-full border border-ink bg-ink px-4 py-2 font-serif text-sm font-semibold text-canvas transition-transform hover:bg-soft active:scale-95"><MagnifyingGlassIcon size={15} />Find</button>
          </div>
        </label>
        {(p.searching || p.progress) && <div className="mt-2 font-mono text-label text-muted">{p.progress}</div>}
      </form>
      <div className="relative overflow-auto p-2">
        {!p.searching && p.results.length === 0 && p.query.trim().length >= 2 && <div className="p-3 text-sm text-muted">No matches.</div>}
        {p.results.map((r, i) => (
          <button key={`${r.href}-${r.snippet}-${i}`} onClick={() => p.onSelect(r)} className="mb-1 block w-full rounded border border-transparent px-3 py-2 text-left hover:border-line hover:bg-row-hover">
            <span className="block truncate text-sm">{r.label}</span>
            <span className="mt-0.5 block text-xs leading-snug text-muted">…{r.snippet}…</span>
          </button>
        ))}
      </div>
    </aside>
  );
}

export type HighlightListItem = { rec: HighlightRec; label: string };

type HighlightsDrawerProps = {
  items: HighlightListItem[];
  onSelect: (rec: HighlightRec) => void;
  onDelete: (rec: HighlightRec) => void;
  onClose: () => void;
  drawerRef: RefObject<HTMLElement | null>;
  animClass?: string;
};

export function HighlightsDrawer(p: HighlightsDrawerProps) {
  const recs = p.items.map((it) => it.rec);
  const bookName = recs.find((r) => r.name)?.name || "Highlights";
  const slug = bookName.toLowerCase().replace(/[^a-z0-9]+/g, "-").replace(/^-+|-+$/g, "") || "highlights";
  return (
    <aside id="highlights-drawer" ref={p.drawerRef} role="dialog" aria-label="Highlights" className={`${p.animClass ?? "anim-drawer-in"} absolute inset-y-0 right-0 z-20 flex w-full max-w-[380px] flex-col border-l border-line bg-panel shadow-2xl`}>
      <div className="flex items-start justify-between gap-3 border-b border-line p-4">
        <div className="font-serif text-2xl font-semibold">Highlights</div>
        <button aria-label="Close highlights" title="Close" className="flex items-center justify-center rounded-full border border-line p-2 font-serif text-sm transition-transform hover:bg-raised active:scale-95" onClick={() => p.onClose()}><XIcon size={14} /></button>
      </div>
      <div className="relative overflow-auto p-2">
        {p.items.length === 0 && <div className="p-3 text-sm text-muted">No highlights yet. Select text in the book to highlight it.</div>}
        {p.items.map((it) => (
          <div key={it.rec.id} className="mb-1 flex items-start gap-1 rounded border border-transparent hover:border-line hover:bg-row-hover">
            <button onClick={() => p.onSelect(it.rec)} className="min-w-0 flex-1 px-3 py-2 text-left">
              <span className="block text-sm leading-snug">{it.rec.text}</span>
              {it.rec.note && <span className="mt-0.5 block text-xs italic text-soft">{it.rec.note}</span>}
              <span className="mt-1 block font-mono text-label text-muted">{it.label}{it.rec.createdAt ? ` · ${fmtWhen(it.rec.createdAt)}` : ""}</span>
            </button>
            <button aria-label="Delete highlight" title="Delete highlight" onClick={() => p.onDelete(it.rec)} className="flex items-center px-2 py-2 text-muted transition-transform hover:text-soft active:scale-90"><TrashIcon size={16} /></button>
          </div>
        ))}
      </div>
      {recs.length > 0 && (
        <div className="flex gap-2 border-t border-line p-3">
          <button className="flex-1 rounded-full border border-line px-3 py-1.5 font-serif text-sm transition-transform hover:bg-raised active:scale-95" onClick={() => downloadTextFile(`${slug}-highlights.md`, highlightsToMarkdown(recs, bookName), "text/markdown")}>Export .md</button>
        </div>
      )}
    </aside>
  );
}

type HistoryDrawerProps = {
  books: Book[];
  progress: Record<string, ProgressRec>;
  onOpenBook: (book: Book) => void;
  onClose: () => void;
  drawerRef: RefObject<HTMLElement | null>;
  animClass?: string;
};

/** Recently-read list (phone Reading History parity, spec #110). */
export function HistoryDrawer(p: HistoryDrawerProps) {
  const rows = p.books
    .map((book) => ({ book, rec: p.progress[book.id] }))
    .filter((r) => (r.rec?.updatedAt || 0) > 0)
    .sort((a, b) => (b.rec?.updatedAt || 0) - (a.rec?.updatedAt || 0));
  const token = pageToken();
  return (
    <aside id="history-drawer" ref={p.drawerRef} role="dialog" aria-label="Reading history" className={`${p.animClass ?? "anim-drawer-in"} absolute inset-y-0 right-0 z-20 flex w-full max-w-[380px] flex-col border-l border-line bg-panel shadow-2xl`}>
      <div className="flex items-start justify-between gap-3 border-b border-line p-4">
        <div className="font-serif text-2xl font-semibold">Reading history</div>
        <button aria-label="Close history" title="Close" className="flex items-center justify-center rounded-full border border-line p-2 font-serif text-sm transition-transform hover:bg-raised active:scale-95" onClick={() => p.onClose()}><XIcon size={14} /></button>
      </div>
      <div className="relative overflow-auto p-2">
        {rows.length === 0 && <div className="p-3 text-sm text-muted">No reading history yet — open a book and it will show up here.</div>}
        {rows.map(({ book, rec }) => (
          <button key={book.id} onClick={() => p.onOpenBook(book)} className="mb-1 flex w-full items-center gap-3 rounded-xl border border-transparent px-3 py-2 text-left hover:border-line hover:bg-row-hover">
            {book.hasCover ? (
              <img src={`/api/cover?name=${encodeURIComponent(book.name)}${token ? `&token=${encodeURIComponent(token)}` : ""}`} alt="" className="h-14 w-10 shrink-0 rounded-md bg-well object-cover" />
            ) : (
              <span className="flex h-14 w-10 shrink-0 items-center justify-center rounded-md bg-well font-serif text-lg text-muted">{bookLabel(book.name).charAt(0)}</span>
            )}
            <span className="min-w-0 flex-1">
              <span className="block truncate font-serif text-base">{book.title || bookLabel(book.name)}</span>
              <span className="mt-0.5 block font-mono text-label text-muted">
                {fmtWhen(rec?.updatedAt || 0)}{rec?.chapterIndex != null ? ` · Ch. ${rec.chapterIndex + 1}` : ` · ${pctLabel(rec)}`}
              </span>
            </span>
          </button>
        ))}
      </div>
    </aside>
  );
}

type StatsDrawerProps = {
  books: Book[];
  progress: Record<string, ProgressRec>;
  onClose: () => void;
  drawerRef: RefObject<HTMLElement | null>;
  animClass?: string;
};

/** Reading Status (phone parity, spec #110): phone-synced snapshot rendered
 *  with the same formulas as the phone screen, plus PC-derived counts. */
export function StatsDrawer(p: StatsDrawerProps) {
  const [snap, setSnap] = useState<StatsSnapshot | null>(null);
  const [hlCount, setHlCount] = useState(0);
  useEffect(() => {
    let live = true;
    (async () => {
      try {
        const [st, hl] = await Promise.all([api.stats(), api.highlights()]);
        if (!live) return;
        setSnap(st.stats || {});
        setHlCount(Object.values(hl.highlights || {}).filter((r) => !r.deleted).length);
      } catch { /* stats are best-effort */ }
    })();
    return () => { live = false; };
  }, []);
  const finished = p.books.filter((b) => pctValue(p.progress[b.id]) >= 100).length;
  const hasSnap = !!snap && Object.keys(snap).length > 0;
  const v = hasSnap ? computeStatsView(snap as StatsSnapshot) : null;
  const dayLabels = Array.from({ length: 7 }, (_, i) => {
    const d = new Date();
    d.setDate(d.getDate() - (6 - i));
    return "SMTWTFS"[d.getDay()];
  });
  const maxBar = v ? Math.max(1, ...v.weekBarsMin) : 1;
  return (
    <aside id="stats-drawer" ref={p.drawerRef} role="dialog" aria-label="Reading Status" className={`${p.animClass ?? "anim-drawer-in"} absolute inset-y-0 right-0 z-20 flex w-full max-w-[380px] flex-col border-l border-line bg-panel shadow-2xl`}>
      <div className="flex items-start justify-between gap-3 border-b border-line p-4">
        <div className="font-serif text-2xl font-semibold">Reading Status</div>
        <button aria-label="Close stats" title="Close" className="flex items-center justify-center rounded-full border border-line p-2 font-serif text-sm transition-transform hover:bg-raised active:scale-95" onClick={() => p.onClose()}><XIcon size={14} /></button>
      </div>
      <div className="relative overflow-auto p-4">
        {!hasSnap && (
          <div className="mb-4 rounded-2xl border border-line bg-well p-3 text-sm leading-snug text-muted">
            No phone stats synced yet — open ShadowNovels on your phone and sync once, and your streaks, pace and goals will show up here.
          </div>
        )}
        {v && (
          <>
            <div className="mb-3 rounded-2xl border border-line bg-well p-4 text-center">
              <div className="font-serif text-2xl font-semibold">{v.levelTitle}</div>
              <div className="text-sm text-muted">Level {v.level} Reader</div>
              <div className="mt-3 h-2 overflow-hidden rounded-full bg-track">
                <div className="h-full bg-ink" style={{ width: `${Math.round(v.levelProgress * 100)}%` }} />
              </div>
              <div className="mt-1.5 font-mono text-label text-muted">{v.progressHours}h read / 5h to next level</div>
            </div>
            <div className="mb-3 grid grid-cols-4 gap-2">
              {[
                { value: `${v.streak}d`, label: "Streak" },
                { value: `${v.chapters}`, label: "Chapters" },
                { value: `${v.totalHours}h`, label: "Reading" },
                { value: `${v.paceMinutes}m/ch`, label: "Avg Pace" },
              ].map((c) => (
                <div key={c.label} className="rounded-2xl border border-line bg-well px-1 py-3 text-center">
                  <div className="truncate font-serif text-lg font-semibold">{c.value}</div>
                  <div className="mt-0.5 font-mono text-label uppercase tracking-caption text-muted">{c.label}</div>
                </div>
              ))}
            </div>
            {[
              { title: "Daily Reading Goal", now: v.todayMinutes, goal: v.dailyGoalMin },
              { title: "Weekly Reading Goal", now: v.weekMinutes, goal: v.weeklyGoalMin },
            ].map((g) => (
              <div key={g.title} className="mb-3 rounded-2xl border border-line bg-well p-3">
                <div className="text-sm font-semibold">{g.title}</div>
                <div className="mt-2 h-2 overflow-hidden rounded-full bg-track">
                  <div className="h-full bg-ink" style={{ width: `${Math.round(Math.min(1, g.goal > 0 ? g.now / g.goal : 0) * 100)}%` }} />
                </div>
                <div className="mt-1 font-mono text-label text-muted">{g.now} / {g.goal} min</div>
              </div>
            ))}
            {v.weekBarsMin.length > 0 && (
              <div className="mb-3 rounded-2xl border border-line bg-well p-3">
                <div className="mb-2 text-sm font-semibold">Weekly Activity</div>
                <div className="flex h-24 items-end gap-1.5">
                  {v.weekBarsMin.map((mins, i) => (
                    <div key={i} className="flex-1 rounded-t bg-ink" style={{ height: `${mins > 0 ? Math.max(4, Math.round((mins / maxBar) * 100)) : 4}%` }} />
                  ))}
                </div>
                <div className="mt-1 flex gap-1.5">
                  {dayLabels.map((d, i) => (
                    <div key={i} className="flex-1 text-center font-mono text-label text-muted">{d}</div>
                  ))}
                </div>
              </div>
            )}
            <div className="text-sm text-muted">
              Best streak: {v.bestStreak} days · {fmtWhen(snap?.updatedAt || 0)}
            </div>
          </>
        )}
        <div className="mt-3 text-sm text-soft">
          Finished {finished} of {p.books.length} · {hlCount} highlights
        </div>
      </div>
    </aside>
  );
}

type LibrarySearchDrawerProps = {
  query: string;
  onQueryChange: (q: string) => void;
  results: ChapterHit[];
  fetching: boolean;
  onSelect: (hit: ChapterHit) => void;
  onClose: () => void;
  drawerRef: RefObject<HTMLElement | null>;
  animClass?: string;
};

export function LibrarySearchDrawer(p: LibrarySearchDrawerProps) {
  return (
    <aside id="library-search-drawer" ref={p.drawerRef} role="dialog" aria-label="Search chapters in library" className={`${p.animClass ?? "anim-drawer-in"} absolute inset-y-0 right-0 z-20 flex w-full max-w-[380px] flex-col border-l border-line bg-panel shadow-2xl`}>
      <div className="flex items-start justify-between gap-3 border-b border-line p-4">
        <div className="font-serif text-2xl font-semibold">Search chapters</div>
        <button aria-label="Close library search" title="Close" className="flex items-center justify-center rounded-full border border-line p-2 font-serif text-sm transition-transform hover:bg-raised active:scale-95" onClick={() => p.onClose()}><XIcon size={14} /></button>
      </div>
      <div className="border-b border-line p-4">
        <label className="grid gap-1.5">
          <span className="font-mono text-label uppercase tracking-caption text-muted">Chapter title across your library</span>
          <input autoFocus className="rounded-xl border border-line bg-well px-3.5 py-2.5 font-serif text-base italic outline-none placeholder:italic focus:border-soft" value={p.query} onChange={(e) => p.onQueryChange(e.target.value)} placeholder="Chapter title, e.g. 2703" />
        </label>
        <p className="mt-2 text-xs leading-5 text-muted">Matches chapter titles in every EPUB in the library. Selecting a result opens that book at the chapter.</p>
      </div>
      <div className="relative overflow-auto p-2">
        {p.query.trim().length < 2 && <div className="p-3 text-sm text-muted">Type at least 2 characters to search.</div>}
        {p.fetching && <div className="p-3 font-mono text-label text-muted">Searching…</div>}
        {!p.fetching && p.query.trim().length >= 2 && p.results.length === 0 && <div className="p-3 text-sm text-muted">No chapters match.</div>}
        {p.results.map((r, i) => (
          <button key={`${r.id}-${r.href}-${i}`} onClick={() => p.onSelect(r)} className="mb-1 block w-full rounded border border-transparent px-3 py-2 text-left transition-colors hover:border-line hover:bg-row-hover active:scale-[0.99]">
            <span className="block truncate font-serif text-base text-soft">{r.chapter}</span>
            <span className="mt-0.5 block truncate font-mono text-label text-muted">{r.bookTitle}</span>
          </button>
        ))}
      </div>
    </aside>
  );
}

type HelpDialogProps = {
  onClose: () => void;
  innerRef: RefObject<HTMLDivElement | null>;
};

export function HelpDialog(p: HelpDialogProps) {
  return (
    <div className="fixed inset-0 z-50 flex items-center justify-center bg-black/60 p-4" onClick={() => p.onClose()}>
      <div ref={p.innerRef} role="dialog" aria-label="Keyboard shortcuts" className="w-full max-w-sm rounded-2xl border border-line bg-panel p-5 shadow-2xl" onClick={(e) => e.stopPropagation()}>
        <div className="flex items-start justify-between gap-3">
          <div className="font-serif text-xl font-semibold">Keyboard shortcuts</div>
          <button aria-label="Close keyboard shortcuts" title="Close" className="flex items-center justify-center rounded-full border border-line p-2 font-serif text-sm transition-transform hover:bg-raised active:scale-95" onClick={() => p.onClose()}><XIcon size={14} /></button>
        </div>
        <dl className="mt-4 grid gap-2 font-mono text-xs text-soft">
          <div className="flex justify-between gap-4"><dt>← → · PgUp PgDn · Space</dt><dd>Turn page</dd></div>
          <div className="flex justify-between gap-4"><dt>[ ]</dt><dd>Previous / next chapter</dd></div>
          <div className="flex justify-between gap-4"><dt>T</dt><dd>Contents</dd></div>
          <div className="flex justify-between gap-4"><dt>Ctrl+F</dt><dd>Find in book</dd></div>
          <div className="flex justify-between gap-4"><dt>Ctrl+B</dt><dd>Library panel size</dd></div>
          <div className="flex justify-between gap-4"><dt>F</dt><dd>Fullscreen</dd></div>
          <div className="flex justify-between gap-4"><dt>/</dt><dd>Search books</dd></div>
          <div className="flex justify-between gap-4"><dt>Esc</dt><dd>Close panel</dd></div>
          <div className="flex justify-between gap-4"><dt>?</dt><dd>This help</dd></div>
        </dl>
      </div>
    </div>
  );
}
