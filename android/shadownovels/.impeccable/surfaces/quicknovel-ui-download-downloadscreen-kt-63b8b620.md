---
version: 1
slug: "quicknovel-ui-download-downloadscreen-kt-63b8b620"
primary_target: "app/src/main/java/com/lagradost/quicknovel/ui/download/DownloadScreen.kt"
related_targets: ["app/src/main/java/com/lagradost/quicknovel/ui/settings/SettingsScreen.kt","app/src/main/res/layout/activity_main.xml"]
---

# Surface: ShadowNovels app shell + library (redesign)

Mode: Operate. Whole-surface visual replacement; product truth unchanged.

## Audience and job

One reader, phone, night, long sessions. They open the app to resume a book, find
another in the library, or import a file. Success is: the book they want is one
glance and one tap away, and the app never feels like a store.

## Chosen direction

A letterpress workshop at night. Ink, paper stock, hairline rules, registration
marks, tabular figures, one oxide vermilion ink. The old world (pure black,
translucent glass, indigo, springy 3D press, rounded-everything) is the
anti-reference and is replaced wholesale, not polished.

## Direction contract

THESIS: The library is a press-room masthead and a shelf of printed plates, not a
dark glass dashboard. It refuses the frosted-card-over-black-app-store look that
every reading app ships.

OWN-WORLD: Warm ink ground (#12100D) with bone type (#EFE6D5) and one oxide
vermilion (#E2552B) doing real work; brass (#C9A45B) only for status. Surfaces are
solid tonal steps separated by 1dp hairlines (#3B3229); no blur, no translucency.
Cards are 10dp squares with a hairline and a cover plate. Labels are uppercase
11sp, 0.14em tracking; figures are tabular. Bricolage Grotesque carries display and
headings; Roboto carries body and controls.

STORY: The reader understands they are in their own library: how many books, what
they are reading, how far in. They resume, import, or switch status in one tap.

FIRST VIEWPORT: A masthead at the top — small-caps label over a full-width hairline,
then the word "Library" set large in Bricolage with a tabular count beside it, then a
ruled search field (no pill, no fill), then status tabs as underlined text. Below,
the shelf: a two-column grid of covers with hairline plates, a progress rule under
each, and the title set beneath in two lines max.

FORM: chosen by the owner's instruction to take full creative direction.
seed: none (pinned) "be as creative as you want"

FINISH: unreviewed and undocumented is unfinished; this build ends with the finish
review, the verdict, DESIGN.md, and every shipping raster carrying its provenance.
