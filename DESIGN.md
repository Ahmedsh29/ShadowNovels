---
name: ShadowNovels
description: "PRESS — a letterpress reader for phone and PC: warm ink, bone paper, one oxide accent, hairline rules, printed matter on an ink ground."
colors:
  oxide: "#E2552B"
  oxide-deep: "#B33A15"
  oxide-hover: "#EB6640"
  oxide-gradient-deep: "#B84520"
  on-oxide: "#1A100B"
  ink-ground: "#12100D"
  panel: "#141210"
  well: "#100F0D"
  bone: "#EFE6D5"
  muted: "#A89E8E"
  soft: "#D7CABB"
  line: "#332D27"
  brass: "#C9A45B"
  danger: "#6A332A"
  paper-ground: "#F2ECDF"
  paper-ink: "#191510"
  paper-oxide: "#B23F1A"
  paper-muted: "#6E6353"
  patina: "#57C7A3"
typography:
  display:
    fontFamily: "Iowan Old Style, Palatino Linotype, Book Antiqua, Palatino, Georgia, serif"
    fontSize: "3rem"
    fontWeight: 700
    lineHeight: 1.1
  headline:
    fontFamily: "Iowan Old Style, Palatino Linotype, Book Antiqua, Palatino, Georgia, serif"
    fontSize: "1.875rem"
    fontWeight: 700
    lineHeight: 1.2
  title:
    fontFamily: "Iowan Old Style, Palatino Linotype, Book Antiqua, Palatino, Georgia, serif"
    fontSize: "1.25rem"
    lineHeight: 1.3
  body:
    fontFamily: "Iowan Old Style, Palatino Linotype, Book Antiqua, Palatino, Georgia, serif"
    fontSize: "1rem"
    lineHeight: 1.6
  label:
    fontFamily: "ui-monospace, SFMono-Regular, Menlo, monospace"
    fontSize: "11px"
    letterSpacing: "0.08em"
rounded:
  sm: "4px"
  md: "8px"
  lg: "10px"
  xl: "14px"
spacing:
  sm: "8px"
  md: "16px"
  lg: "24px"
components:
  button-primary:
    backgroundColor: "{colors.oxide}"
    textColor: "{colors.on-oxide}"
    rounded: "{rounded.sm}"
    padding: "8px 12px"
  button-primary-hover:
    backgroundColor: "{colors.oxide-hover}"
    textColor: "{colors.on-oxide}"
    rounded: "{rounded.sm}"
    padding: "8px 12px"
  button-secondary:
    backgroundColor: "transparent"
    textColor: "{colors.bone}"
    rounded: "{rounded.sm}"
    padding: "8px 12px"
  button-secondary-hover:
    backgroundColor: "#211D19"
    textColor: "{colors.bone}"
    rounded: "{rounded.sm}"
    padding: "8px 12px"
  input-field:
    backgroundColor: "{colors.well}"
    textColor: "{colors.bone}"
    rounded: "{rounded.sm}"
    padding: "8px 12px"
  card-plate:
    backgroundColor: "{colors.panel}"
    textColor: "{colors.bone}"
    rounded: "{rounded.lg}"
    padding: "16px"
---

# Design System: ShadowNovels

## Overview

**Creative North Star: "The Letterpress Reader"**

ShadowNovels is printed matter on an ink ground. Both platforms — the Android
app and the PC web reader — share one system called PRESS: a warm near-black
ink, bone paper, and a single oxide vermilion that does the working. Surfaces
are solid tonal plates separated by 1px hairlines; there is no glass, no blur,
and no translucency anywhere (the Android `glassCard` modifier kept its legacy
name but renders a solid plate). Type carries the identity: serif reading
voices and masthead display faces at large sizes, monospace strictly for
labels and metadata on PC, wide-tracked small caps as the only eyebrow voice.

The mood is a print shop at night: dense but calm, exact rather than expressive.
Accent color is rationed — it marks selection, progress, and the one primary
action, and nothing else. A second, optional dark palette (Verdigris, aged
copper green) exists on Android only and follows the same rules with patina
and copper standing in for oxide and brass.

**Key Characteristics:**
- One accent, rationed: oxide vermilion on warm ink, bone for text.
- Solid tonal plates + 1px hairline rules; depth is tonal, never shadowy.
- Squares and plates, not pills: corner radii capped at 14px/dp.
- Serif reading voice; monospace or wide-tracked caps only for labels/metadata.
- Dark-first (night reading); light Paper scheme is a real second polarity.

## Colors

Warm ink and bone paper with one working accent. Brass is reserved for status;
danger is a desaturated oxide family, never a new hue direction.

### Primary

- **Oxide Vermilion**: the accent that does work — primary buttons, progress
  fills, selection borders, focus-ring neighbors. Rationed (see rule below).
- **Oxide Hover**: primary buttons at hover.
- **Oxide Deep**: primary container step (Android dark scheme).
- **Oxide Gradient Deep**: deep end of the reading-progress gradient only.

### Secondary

- **Brass**: status only (ongoing/reading state), never decoration.

### Neutral

- **Ink Ground**: the app ground on both platforms (identical hex).
- **Panel**: PC raised chrome (sidebar, header, footer, drawers).
- **Well**: inset fields (inputs, progress track wells, pairing card).
- **Bone**: primary text on ink.
- **Soft**: secondary-but-loud text (connection state, appearance values).
- **Muted**: metadata and captions.
- **Line**: the 1px hairline that separates everything.
- Remaining PC tonal steps, same warm family: reader canvas `#0E0D0B`,
  button raised `#211D19`, row hover `#1E1A16`, selected surface `#211A16`
  with selected-line `#5A3428`, progress track `#2A2520`, deep track
  `#1D1916`, deep hairline `#1A1714`, focus border `#8A5A47`.
- Danger family (error banner only): surface `#2A1714`, line in frontmatter,
  ink `#FFD8D2`.
- Android role equivalents now carry the PC values exactly (aligned at the
  owner's direction): ground `#12100D`, surface/panel `#1C1A17`, raised
  `#241D18`, hairline `#2E2822`, bone `#EFE6D5`, muted `#A89E8E`, oxide
  `#E2552B`, oxide-deep `#B84520`, on-oxide `#1A100B`.

### Light (Paper) — Android

- **Paper Ground / Paper Surface / Paper Raised** (`#F2ECDF` / `#FBF6EA` /
  `#E8DFCC`): the light polarity's ink-ground equivalents.
- **Paper Ink / Paper Muted**: text roles on paper.
- **Paper Oxide**: light-scheme accent, darkened same-hue to pass AA on
  paper ground (4.93:1).

### Verdigris — Android optional dark palette

- **Patina**: accent role in the Verdigris scheme; **Copper** takes the brass
  status role. Ground `#0B1714`, text `#E4EDE3`. Dark only, by design.

### Named Rules

**The One Accent Rule.** Oxide appears on at most ~10% of any screen: the
primary action, progress, selection, and links that act. If everything is
oxide, nothing is.
**The Hairline Rule.** Separation is a 1px bone-or-line rule, never a shadow
or a spacing gap alone. Shelves, drawers, and cards are divided by hairlines.

## Typography

**Display Font:** Bricolage Grotesque on Android (pinned to display/headline/
title tiers); Iowan Old Style serif stack on PC web.
**Body Font:** the reader's chosen family on Android (system default or one of
the bundled faces); the same serif stack on PC.
**Label/Mono Font:** ui-monospace stack on PC; Android labels follow the
reader family at wide tracking.

**Character:** mastheads are loud, body text stays a book. Structural type is
heavy and tight-tracked; reading type is calm and generous.

### Hierarchy

- **Display** (Android Bricolage Bold, 36–57sp, tight negative tracking): screen
  mastheads. PC equivalent: serif 700 at 3rem in the empty state.
- **Headline** (Bricolage Bold, 24–38sp): screen titles, brand.
- **Title** (Bricolage SemiBold, 14–22sp): section heads, drawer titles.
- **Body** (reader family, 16sp/26sp Android; serif 14–16px PC): all reading
  and list text. The reader page itself is governed by the book's own reader
  themes (PC paper/sepia/dark; Android reader font settings), never app type.
- **Label** (PC mono 11px, 0.08em tracking, often uppercase; Android label
  tiers 10–13sp with 0.8–1.8sp tracking): metadata, field labels, status.
- Android applies one global font-scale setting (80–130%) to every tier;
  PC reader size/width/line-height are per-device reader prefs.

### Named Rules

**The Masthead Rule.** Display/headline/title tiers never use the body face.
If a screen has no masthead voice, it has no hierarchy.
**The Label Rule.** Small wide-tracked caps are for labels and metadata only —
never for headings paired with a subtitle under them.

## Layout

PC web: a two-column shell — fixed 320px library sidebar grid column beside a
fluid reader main — collapsing below the `lg` breakpoint (1024px) to a
full-screen reader with the sidebar as a fixed overlay
(`min(340px, 100vw - 24px)`). Contents/Appearance/Pairing are right-edge
drawer overlays (360px, pairing 380px) over the reader; only one opens at a
time. Android: single-activity phone layout — library home surface, reader
screen with bottom-sheet controls (chapter list sheet at 75% height), and
settings as grouped preference lists. Spacing rhythm on both: 8/16/24 steps,
16px sheet padding, 8dp card gaps in dense lists.

## Elevation & Depth

Flat by default. Depth is tonal stepping (ground → panel → raised plate →
well) plus 1px hairlines — no drop shadows at rest on either platform. The
only shadows are structural: overlay drawers and the mobile sidebar on PC
(`shadow-2xl`), and Android's standard Material tonal elevation for sheets
and dialogs. There is no blur, glass, gradient border, or translucency;
Android `glassCard` is a legacy name for the solid plate primitive. The one
gradient in the system is the PC reading-progress bar (oxide-deep → oxide).

## Shapes

Squares and plates, not pills. Corner radius scale is capped: 2/4/8/10/14
(Android `PressShapes`; PC controls at 4px, plates at 10px). Nothing is fully
rounded except status dots and the reader's own page surface on Android.
Borders are 1px solid hairlines; clipping follows the plate radius. The
drag handle is a 40×4dp plate at 2px radius.

## Components

### Buttons

- **Shape:** gently curved plate (4px radius PC / small M3 shape Android).
- **Primary:** oxide background, on-oxide text, mono 12px on PC
  (padding 8px×12px), oxide-hover on hover/focus.
- **Secondary:** transparent with 1px line border; hover fills raised step.
- **Behavior:** buttons are text-labeled everywhere (no icon-only controls
  without names); toggles that open drawers expose `aria-expanded` on PC.

### Inputs / Fields

- **Style:** well background, 1px line border, 4px radius, bone text,
  muted placeholder.
- **Focus:** border shifts to accent-dim (never a glow); PC keeps a visible
  `:focus-visible` outline in accent at 35%.
- **Labels:** visible label above the field, always; placeholders never
  replace labels.

### Cards / Containers

- **Corner Style:** plate radius (10px default, up to 14px max).
- **Background:** panel/surface tonal step; selected state = selected surface
  + selected-line border (no accent stripe).
- **Border:** 1px hairline on all sides.
- **Internal Padding:** 16px.

### Navigation

- **PC:** sidebar library list (search, sort, book rows with percent·device
  meta and 2px progress tracks) + reader header actions; mobile sidebar is an
  overlay with the same content.
- **Android:** Material bottom navigation between library surfaces; reader
  chrome is sheets over the page, never permanent toolbars over text.

### Chapter List (signature)

- **PC:** drawer list with search filter, current chapter highlighted with
  accent border + selected surface and auto-scrolled into view on open.
- **Android:** bottom sheet, search field, 14px-radius chapter plates,
  selected = primary hatch (accent text + border), numeric jump and
  jump-to-current for 3,500+ chapter compilations.

## Do's and Don'ts

### Do:
- **Do** use theme tokens (PC `@theme` utilities enforced by
  `@shadcn/lint` — no arbitrary values, no raw palette colors; Android
  `MaterialTheme.colorScheme` roles, never hardcoded grays).
- **Do** keep text contrast at WCAG AA in both polarities (muted steps are
  chosen to pass: PC muted 7.07:1 on panel; Android onSurfaceVariant
  6.35:1 dark / 5.45:1 light).
- **Do** ration oxide to primary action, progress, and selection.
- **Do** separate with hairlines and tonal steps; keep radii ≤14px/dp.
- **Do** keep labels visible and status changes announced (PC drawers are
  labelled dialogs with managed focus; status is a live region).

### Don't:
- **Don't** use glass, blur, translucency, gradient borders, or decorative
  shadows — plates are solid.
- **Don't** use accent edge stripes to mark selection; background + border
  carry state (unslop U24).
- **Don't** exceed the shape scale or use pill shapes outside status dots.
- **Don't** stack eyebrow + heading + subtitle on app surfaces; one cue per
  section (unslop U1/U3).
- **Don't** hardcode colors outside the token systems on either platform —
  raw hex breaks the light scheme first (it failed AA as `Color.Gray`).
- **Don't** rename the Android plate primitive's call sites wholesale to
  chase the legacy `glassCard` name; behavior, not naming, is the contract.
