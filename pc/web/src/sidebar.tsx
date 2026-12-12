/**
 * Library sidebar: search, sort, shelf filters, and the book list (covers,
 * metadata, star/delete actions). Purely
 * presentational — App owns the state, queries, and epub.js rendition and
 * passes everything in through SidebarProps. Keeping the sidebar markup out
 * of App.tsx leaves App as orchestration: data, reader lifecycle, keyboard
 * handling, and drawer wiring.
 */
import { useEffect, useRef, useState, type PointerEvent as ReactPointerEvent, type KeyboardEvent as ReactKeyboardEvent, type RefObject } from "react";
import {
  ArrowClockwiseIcon, BookmarkIcon, CaretDownIcon, CaretRightIcon, MagnifyingGlassIcon,
  SidebarSimpleIcon, TrashIcon, XIcon,
} from "@phosphor-icons/react";
import {
  bookLabel, clamp, pageToken, pctValue, recMeta, SIDEBAR_WIDTH_DEFAULT, SIDEBAR_WIDTH_MAX, SIDEBAR_WIDTH_MIN,
  type Book, type BookmarkRec, type ProgressRec, type ShelfFilter, type SidebarMode, type SortMode,
} from "./main";

function coverUrl(name: string): string {
  const t = pageToken();
  return `/api/cover?name=${encodeURIComponent(name)}${t ? `&token=${encodeURIComponent(t)}` : ""}`;
}

const SHELF_FILTERS: Array<{ id: ShelfFilter; label: string }> = [
  { id: "all", label: "All" },
  { id: "reading", label: "Reading" },
  { id: "finished", label: "Finished" },
  { id: "notstarted", label: "Not started" },
  { id: "bookmarked", label: "Bookmarked" },
  { id: "recentfinished", label: "Recently finished" },
  { id: "onhold", label: "On hold" },
  { id: "plan", label: "Plan to read" },
];

export type SidebarItem = Book & { rec?: ProgressRec };

type SidebarProps = {
  open: boolean;
  onCloseSidebar: () => void;
  search: string;
  onSearchChange: (value: string) => void;
  searchInputRef: RefObject<HTMLInputElement | null>;
  sort: SortMode;
  onSortChange: (mode: SortMode) => void;
  onRefresh: () => void;
  shelfFilter: ShelfFilter;
  onShelfFilterChange: (filter: ShelfFilter) => void;
  shelfView: "list" | "gallery";
  onShelfViewChange: (view: "list" | "gallery") => void;
  bookCount: number;
  connectionText: string;
  items: SidebarItem[];
  currentId?: string;
  bookmarks: Record<string, BookmarkRec>;
  coverFailed: Record<string, boolean>;
  onCoverError: (id: string) => void;
  onOpenBook: (book: Book) => void;
  onToggleBookmark: (book: Book) => void;
  confirmDeleteId: string | null;
  onDeleteRequest: (id: string) => void;
  onConfirmDelete: (name: string) => void;
  onCancelDelete: () => void;
  mode: SidebarMode;
  onCycleMode: () => void;
  sidebarWidth: number;
  onSidebarWidthChange: (width: number) => void;
  onSidebarResizeActiveChange: (active: boolean) => void;
};

export function Sidebar(p: SidebarProps) {
  const renderItem = (b: SidebarItem) => {
const starred = Boolean(p.bookmarks[b.id]?.bookmarkType);
          const label = b.title || bookLabel(b.name);
          return (
            <li key={b.id} className={`group mb-1 rounded-2xl transition ${p.currentId === b.id ? "bg-selected" : "hover:bg-row-hover"}`}>
              <div className="flex items-start gap-1 px-2 py-2">
                <button onClick={() => p.onOpenBook(b)} aria-current={p.currentId === b.id ? "true" : undefined} title={b.name} className="flex min-w-0 flex-1 items-start gap-3 text-left">
                  {b.hasCover && !p.coverFailed[b.id] ? (
                    <img src={coverUrl(b.name)} alt="" loading="lazy" onError={() => p.onCoverError(b.id)} className="h-11 w-11 shrink-0 rounded-xl border border-line object-cover" />
                  ) : (
                    <span aria-hidden="true" className="flex h-11 w-11 shrink-0 items-center justify-center rounded-xl border border-line bg-well font-serif text-sm font-semibold text-soft">{label.split(/\s+/).slice(0, 2).map((w) => w[0] || "").join("").toUpperCase() || "•"}</span>
                  )}
                  <span className="sb-full min-w-0 flex-1">
                    <span className="block truncate font-serif text-base font-semibold leading-snug">{label}</span>
                    {b.author && <span className="mt-0.5 block truncate font-serif text-sm italic text-muted">{b.author}</span>}
                    <span className="mt-1 block font-mono text-label uppercase tracking-caption text-muted">{recMeta(b.rec)}{b.rec ? "" : ""}</span>
                    <span className="mt-2 block h-[2px] overflow-hidden rounded bg-track"><span className="block h-full bg-ink" style={{ width: `${pctValue(b.rec)}%` }} /></span>
                  </span>
                </button>
                <button aria-pressed={starred} data-rail-hide="1" aria-label={starred ? `Remove bookmark from ${label}` : `Bookmark ${label}`} title={starred ? "Bookmarked" : "Bookmark"} onClick={() => p.onToggleBookmark(b)} className={`sb-full flex items-center px-1 transition-all focus-visible:opacity-100 group-hover:opacity-100 active:scale-90 ${starred ? "text-soft" : "text-muted opacity-0 hover:text-soft"}`}><BookmarkIcon size={17} weight={starred ? "fill" : "regular"} /></button>
                <button data-rail-hide="1" aria-label={`Delete ${label}`} title="Delete book" onClick={() => p.onDeleteRequest(b.id)} className="sb-full flex items-center px-1 text-muted opacity-0 transition-all hover:text-soft focus-visible:opacity-100 group-hover:opacity-100 active:scale-90"><TrashIcon size={16} /></button>
              </div>
              {p.confirmDeleteId === b.id && (
                <div className="sb-full flex items-center gap-2 px-3 pb-3 font-mono text-xs">
                  <span className="text-danger-ink">Delete permanently?</span>
                  <button className="rounded border border-danger-line px-2 py-1 text-danger-ink" onClick={() => p.onConfirmDelete(b.name)}>Delete</button>
                  <button className="rounded border border-line px-2 py-1" onClick={() => p.onCancelDelete()}>Cancel</button>
                </div>
              )}
            </li>
          );
  };

  const renderGalleryItem = (b: SidebarItem) => {
    const starred = Boolean(p.bookmarks[b.id]?.bookmarkType);
    const label = b.title || bookLabel(b.name);
    const pct = pctValue(b.rec);
    return (
      <div key={b.id} className={`group relative rounded-2xl p-1.5 transition ${p.currentId === b.id ? "bg-selected" : "hover:bg-row-hover"}`}>
        <button onClick={() => p.onOpenBook(b)} aria-current={p.currentId === b.id ? "true" : undefined} title={b.name} className="block w-full text-left">
          <span className="relative block aspect-[2/3] w-full overflow-hidden rounded-xl border border-line bg-well">
            {b.hasCover && !p.coverFailed[b.id] ? (
              <img src={coverUrl(b.name)} alt="" loading="lazy" onError={() => p.onCoverError(b.id)} className="h-full w-full object-cover" />
            ) : (
              <span aria-hidden="true" className="flex h-full w-full flex-col items-center justify-center gap-2 p-3 text-center">
                <span className="font-serif text-3xl font-semibold text-soft">{label.split(/\s+/).slice(0, 2).map((w) => w[0] || "").join("").toUpperCase() || "•"}</span>
                <span className="line-clamp-4 font-serif text-sm italic leading-snug text-muted">{label}</span>
              </span>
            )}
            {pct >= 99 && <span className="absolute right-1.5 top-1.5 rounded-full bg-accent px-2 py-0.5 font-mono text-label uppercase tracking-wide text-surface">Finished</span>}
            <span className="absolute inset-x-0 bottom-0 block h-1 bg-track"><span className="block h-full bg-ink" style={{ width: `${pct}%` }} /></span>
          </span>
          <span className="mt-1.5 block line-clamp-2 font-serif text-sm font-semibold leading-tight">{label}</span>
          {b.author && <span className="block truncate font-serif text-xs italic text-muted">{b.author}</span>}
          <span className="block font-mono text-label uppercase tracking-caption text-muted">{recMeta(b.rec)}</span>
        </button>
        <button aria-pressed={starred} aria-label={starred ? `Remove bookmark from ${label}` : `Bookmark ${label}`} title={starred ? "Bookmarked" : "Bookmark"} onClick={() => p.onToggleBookmark(b)} className={`absolute right-2.5 top-2.5 rounded-full bg-panel/80 p-1 transition-all hover:opacity-100 active:scale-90 ${starred ? "text-soft" : "text-muted opacity-0 group-hover:opacity-100"}`}><BookmarkIcon size={16} weight={starred ? "fill" : "regular"} /></button>
        <button aria-label={`Delete ${label}`} title="Delete book" onClick={() => p.onDeleteRequest(b.id)} className="absolute left-2.5 top-2.5 rounded-full bg-panel/80 p-1 text-muted opacity-0 transition-all hover:text-soft focus-visible:opacity-100 group-hover:opacity-100 active:scale-90"><TrashIcon size={15} /></button>
        {p.confirmDeleteId === b.id && (
          <div className="sb-full flex items-center gap-2 px-1 pb-1 pt-2 font-mono text-xs">
            <span className="text-danger-ink">Delete permanently?</span>
            <button className="rounded border border-danger-line px-2 py-1 text-danger-ink" onClick={() => p.onConfirmDelete(b.name)}>Delete</button>
            <button className="rounded border border-line px-2 py-1" onClick={() => p.onCancelDelete()}>Cancel</button>
          </div>
        )}
      </div>
    );
  };

  const groups: { key: string; label: string; items: SidebarItem[] }[] = [];
  for (const b of p.items) {
    const folder = b.name.includes("/") ? b.name.split("/")[0] : "";
    let g = groups.find((x) => x.key === folder);
    if (!g) { g = { key: folder, label: folder || "Books", items: [] }; groups.push(g); }
    g.items.push(b);
  }
  const showGroups = groups.some((g) => g.key !== "");
  // Stable section order: Books (root) always first, then folders A-Z.
  // Group order must not follow item recency, or opening a volume would
  // promote its series above Books.
  const orderedGroups = [...groups].sort((a, b) => {
    if (a.key === "") return -1;
    if (b.key === "") return 1;
    return a.label.localeCompare(b.label);
  });
  // Folder (series) groups start collapsed (only explicitly expanded ones open);
  // Books starts expanded but collapses too. Searching forces all open.
  const [expandedKeys, setExpandedKeys] = useState<ReadonlySet<string>>(new Set());
  const [booksCollapsed, setBooksCollapsed] = useState(false);
  const searchingSide = p.search.trim() !== "";
  const isCollapsed = (key: string) => {
    if (searchingSide) return false;
    if (key === "") return booksCollapsed;
    return !expandedKeys.has(key);
  };
  const toggleGroup = (key: string) => {
    if (key === "") { setBooksCollapsed((v) => !v); return; }
    setExpandedKeys((prev) => {
      const next = new Set(prev);
      if (next.has(key)) next.delete(key); else next.add(key);
      return next;
    });
  };
  // The resize floor is the widest the header can shrink before the
  // "ShadowNovels" title loses even one letter: title's full (scroll) width
  // + Hide pill + header padding/gaps, measured live so font or zoom changes
  // move the floor with them. Starts at the static minimum until measured.
  const headRef = useRef<HTMLDivElement | null>(null);
  const titleRef = useRef<HTMLHeadingElement | null>(null);
  const buttonsRef = useRef<HTMLDivElement | null>(null);
  const [minResizeWidth, setMinResizeWidth] = useState(SIDEBAR_WIDTH_MIN);
  useEffect(() => {
    if (p.mode !== "open") return;
    const measureMin = () => {
      const head = headRef.current; const title = titleRef.current; const btns = buttonsRef.current;
      if (!head || !title || !btns) return;
      const cs = getComputedStyle(head);
      const asideCs = head.parentElement ? getComputedStyle(head.parentElement) : null;
      const asideBorders = asideCs ? parseFloat(asideCs.borderLeftWidth) + parseFloat(asideCs.borderRightWidth) : 0;
      const required = Math.ceil(parseFloat(cs.paddingLeft) + parseFloat(cs.paddingRight) + (parseFloat(cs.columnGap) || 0) + title.scrollWidth + btns.offsetWidth + asideBorders);
      if (required > 0) setMinResizeWidth(required);
    };
    measureMin();
    document.fonts?.ready.then(measureMin).catch(() => undefined);
    window.addEventListener("resize", measureMin);
    return () => window.removeEventListener("resize", measureMin);
  }, [p.mode]);
  useEffect(() => {
    if (p.mode === "open" && p.sidebarWidth < minResizeWidth) p.onSidebarWidthChange(minResizeWidth);
  }, [minResizeWidth, p.mode, p.sidebarWidth, p.onSidebarWidthChange]);
  // Draggable right-edge resize handle (desktop, expanded mode only). App owns
  // the width (persisted pref) and suspends the grid width transition while
  // dragging so the sidebar tracks the pointer 1:1; epubjs reflows on release.
  const dragRef = useRef<{ startX: number; startW: number } | null>(null);
  const [dragging, setDragging] = useState(false);
  const setWidth = (w: number) => p.onSidebarWidthChange(clamp(Math.round(w), minResizeWidth, SIDEBAR_WIDTH_MAX));
  const endDrag = () => {
    if (!dragRef.current) return;
    dragRef.current = null;
    setDragging(false);
    document.body.style.cursor = "";
    document.body.style.userSelect = "";
    p.onSidebarResizeActiveChange(false);
  };
  const onResizePointerDown = (e: ReactPointerEvent<HTMLDivElement>) => {
    if (e.button !== 0) return;
    e.preventDefault();
    e.currentTarget.setPointerCapture(e.pointerId);
    dragRef.current = { startX: e.clientX, startW: p.sidebarWidth };
    setDragging(true);
    document.body.style.cursor = "col-resize";
    document.body.style.userSelect = "none";
    p.onSidebarResizeActiveChange(true);
  };
  const onResizePointerMove = (e: ReactPointerEvent<HTMLDivElement>) => {
    const drag = dragRef.current;
    if (!drag) return;
    setWidth(drag.startW + (e.clientX - drag.startX));
  };
  const onResizeKeyDown = (e: ReactKeyboardEvent<HTMLDivElement>) => {
    const step = e.shiftKey ? 48 : 16;
    if (e.key === "ArrowRight") { e.preventDefault(); setWidth(p.sidebarWidth + step); }
    else if (e.key === "ArrowLeft") { e.preventDefault(); setWidth(p.sidebarWidth - step); }
    else if (e.key === "Home") { e.preventDefault(); p.onSidebarWidthChange(SIDEBAR_WIDTH_DEFAULT); }
  };
  return (
    <aside id="library-sidebar" className={`relative border-r border-line bg-panel ${p.open ? "fixed inset-y-0 left-0 z-40 w-[min(340px,calc(100vw-24px))] shadow-2xl" : "hidden lg:flex"} lg:sticky lg:top-0 lg:h-screen lg:overflow-hidden flex-col ${p.mode === "rail" ? "sb-rail" : ""}`}>
      <div ref={headRef} className="sb-head flex items-center justify-between gap-2 border-b border-line px-4 py-3">
        <h1 ref={titleRef} className="sb-full min-w-0 truncate font-serif text-2xl font-bold tracking-tight">ShadowNovels</h1>
        <div ref={buttonsRef} className="flex shrink-0 items-center gap-2">
          <button onClick={() => p.onCycleMode()} title="Library panel (Ctrl+B)" aria-label={p.mode === "rail" ? "Expand library" : "Collapse library"} className="hidden items-center rounded-full border border-line px-3 py-1.5 font-serif text-sm text-soft transition-transform hover:bg-raised active:scale-95 lg:flex"><SidebarSimpleIcon size={16} /></button>
          <button className="flex items-center gap-1.5 rounded border border-line px-3 py-2 font-mono text-xs lg:hidden" onClick={() => p.onCloseSidebar()}><XIcon size={13} />Close</button>
        </div>
      </div>
      <div className="sb-full grid gap-3 border-b border-line p-4">
        <label className="grid gap-1.5">
          <span className="flex items-center gap-1.5 font-mono text-label uppercase tracking-caption text-muted"><MagnifyingGlassIcon size={13} />Search</span>
          <input ref={p.searchInputRef} className="rounded-xl border border-line bg-well px-3.5 py-2.5 font-serif text-base italic outline-none placeholder:italic focus:border-soft" value={p.search} onChange={(e) => p.onSearchChange(e.target.value)} placeholder="Title or author" />
        </label>
        <div className="grid grid-cols-[1fr_auto] items-end gap-2">
          <label className="grid gap-1.5">
            <span className="font-mono text-label uppercase tracking-caption text-muted">Sort</span>
            <span className="relative block">
              <select className="h-11 w-full appearance-none rounded-full border border-line bg-well pl-3.5 pr-9 font-serif text-sm text-ink outline-none transition-colors hover:border-soft focus:border-soft" value={p.sort} onChange={(e) => p.onSortChange(e.target.value as SortMode)}>
                <option value="recent">Recently read</option><option value="title">Title</option><option value="progress">Progress</option><option value="longest">Longest</option><option value="highlighted">Most highlighted</option>
              </select>
              <CaretDownIcon aria-hidden="true" size={14} className="pointer-events-none absolute right-3.5 top-1/2 -translate-y-1/2 text-muted" />
            </span>
          </label>
          <button className="flex h-11 items-center gap-1.5 rounded-full border border-line px-4 font-serif text-sm transition-transform hover:bg-raised active:scale-95" onClick={() => p.onRefresh()}><ArrowClockwiseIcon size={15} />Refresh</button>
        </div>
        <div className="flex flex-wrap gap-x-4 gap-y-1.5" role="group" aria-label="Shelf filter">
          {SHELF_FILTERS.map((f) => (
            <button key={f.id} aria-pressed={p.shelfFilter === f.id} onClick={() => p.onShelfFilterChange(f.id)} className={`font-serif text-base underline-offset-4 ${p.shelfFilter === f.id ? "text-ink underline" : "text-muted hover:text-soft"}`}>{f.label}</button>
          ))}
        </div>
        <div className="flex gap-2" role="group" aria-label="Shelf view">
          {(["list", "gallery"] as const).map((v) => (
            <button key={v} aria-pressed={p.shelfView === v} onClick={() => p.onShelfViewChange(v)} className={`rounded-full border px-3 py-1 font-serif text-sm transition-transform hover:bg-raised active:scale-95 ${p.shelfView === v ? "border-line bg-well text-ink" : "border-transparent text-muted"}`}>{v === "list" ? "List" : "Gallery"}</button>
          ))}
        </div>
      </div>
      
      <ul className="min-h-0 flex-1 overflow-auto p-2">
        {p.items.length === 0 && <li className="p-4 text-sm text-muted">{p.bookCount ? "No books match this search." : "No EPUB files found in the library folder."}</li>}
        {p.shelfView === "gallery" ? (
          <div className="grid grid-cols-[repeat(auto-fill,minmax(118px,1fr))] gap-1">
            {p.items.map(renderGalleryItem)}
          </div>
        ) : showGroups ? orderedGroups.map((g) => (
          <li key={g.key || "__root__"}>
            <button aria-expanded={!isCollapsed(g.key)} onClick={() => toggleGroup(g.key)} className="sb-full flex w-full items-center gap-2 px-3 pt-3 pb-1 text-left font-mono text-label uppercase tracking-caption text-muted hover:text-ink">
              <CaretRightIcon aria-hidden="true" size={13} className={`transition-transform duration-200 ease-out ${isCollapsed(g.key) ? "" : "rotate-90"}`} />
              <span className="truncate">{g.label}</span>
              <span className="text-soft">{g.items.length}</span>
            </button>
            <div className="grid transition-all duration-200 ease-out" style={{ gridTemplateRows: isCollapsed(g.key) ? "0fr" : "1fr" }}>
              <ul className="min-h-0 overflow-hidden">{g.items.map(renderItem)}</ul>
            </div>
          </li>
        )) : p.items.map(renderItem)}
      </ul>
      <div className="sb-full flex items-center justify-end gap-3 border-t border-line px-4 py-2 font-mono text-label text-muted">
        <span className="text-soft">{p.connectionText}</span>
      </div>
      {p.mode === "open" && (
        <div
          role="separator"
          aria-orientation="vertical"
          aria-label="Resize library panel"
          aria-valuemin={minResizeWidth}
          aria-valuemax={SIDEBAR_WIDTH_MAX}
          aria-valuenow={Math.round(p.sidebarWidth)}
          tabIndex={0}
          title="Drag to resize library panel · double-click to reset"
          className="group absolute inset-y-0 right-0 z-30 hidden w-2.5 cursor-col-resize touch-none outline-none lg:block"
          onPointerDown={onResizePointerDown}
          onPointerMove={onResizePointerMove}
          onPointerUp={endDrag}
          onPointerCancel={endDrag}
          onDoubleClick={() => p.onSidebarWidthChange(SIDEBAR_WIDTH_DEFAULT)}
          onKeyDown={onResizeKeyDown}
        >
          <span aria-hidden="true" className={`absolute inset-y-0 right-[3px] w-[3px] rounded-full transition-colors ${dragging ? "bg-ink" : "bg-transparent group-hover:bg-soft group-focus-visible:bg-ink"}`} />
        </div>
      )}
    </aside>
  );
}
