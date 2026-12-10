package com.lagradost.quicknovel.ui.theme

import androidx.compose.ui.graphics.Color

// ─────────────────────────────────────────────────────────────────────────────
// PRESS — a letterpress world. Warm ink, bone paper, one oxide vermilion.
// No pure black, no translucency, no indigo. Hairlines do the separating.
// ─────────────────────────────────────────────────────────────────────────────

// Ink (dark scheme)
val PressInkGround = Color(0xFF12100D)      // warm near-black, brown-tinted
val PressInkSurface = Color(0xFF1C1A17)     // card / plate
val PressInkRaised = Color(0xFF241D18)      // raised control
val PressInkHairline = Color(0xFF2E2822)    // 1dp rule
val PressBone = Color(0xFFEFE6D5)           // primary text
val PressBoneMuted = Color(0xFFA89E8E)      // secondary text
val PressOxide = Color(0xFFE2552B)          // the ink that does work
val PressOxideHover = Color(0xFFEB6640)
val PressOxideDeep = Color(0xFFB84520)
val PressOnOxide = Color(0xFF1A100B)
val PressBoneSoft = Color(0xFFD7CABB)       // secondary-but-loud text (matches PC --color-soft)
val PressWell = Color(0xFF171410)           // inset fields (matches PC --color-well)
val PressRowHover = Color(0xFF221C17)
val PressSelected = Color(0xFF29211D)
val PressTrack = Color(0xFF2A2520)
val PressBrass = Color(0xFFC9A45B)          // status only

// ─────────────────────────────────────────────────────────────────────────────
// VERDIGRIS — the optional second palette. Aged copper left in the rain: a
// cold, green-black ground with a patina accent and a copper secondary. It is
// deliberately not the usual blue-grey night theme, and it is dark only.
// ─────────────────────────────────────────────────────────────────────────────

val VerdGround = Color(0xFF0B1714)          // cold near-black, green-cast
val VerdSurface = Color(0xFF13221E)         // plate
val VerdRaised = Color(0xFF1A2C26)          // raised control
val VerdHairline = Color(0xFF2E443B)        // 1dp rule
val VerdText = Color(0xFFE4EDE3)            // pale lichen
val VerdMuted = Color(0xFF8AA396)           // secondary text
val VerdPatina = Color(0xFF57C7A3)          // the accent
val VerdPatinaDeep = Color(0xFF2E8C6E)
val VerdCopper = Color(0xFFC0855C)          // status only
val VerdOnPatina = Color(0xFF06201A)

// Paper (light scheme)
val PressPaperGround = Color(0xFFF2ECDF)
val PressPaperSurface = Color(0xFFFBF6EA)
val PressPaperRaised = Color(0xFFE8DFCC)
val PressPaperHairline = Color(0xFFD5C9B2)
val PressPaperInk = Color(0xFF191510)
val PressPaperMuted = Color(0xFF6E6353)
val PressPaperOxide = Color(0xFFB23F1A)

// Light Theme Colors (semantic names kept for existing call sites)
val LightPrimaryGrayBackground = PressPaperGround
val LightBitDarkerGrayBackground = PressPaperSurface
val LightGrayBackground = PressPaperRaised
val LightItemBackground = PressPaperSurface
val LightTextColor = PressPaperInk
val LightGrayTextColor = PressPaperMuted
val LightIconColor = PressPaperMuted
val LightPrimary = PressPaperOxide

// Dark Theme Colors
val DarkPrimaryGrayBackground = PressInkGround
val DarkPrimaryBlackBackground = PressInkGround
val DarkIconGrayBackground = PressInkSurface
val DarkBoxItemBackground = PressInkGround
val DarkTextColor = PressBone
val DarkGrayTextColor = PressBoneMuted
val DarkIconColor = PressBoneMuted
val DarkPrimary = PressOxide
val DarkPrimaryVariant = PressOxideDeep

// Shared / Accent Colors
val ColorAccent = PressOxide
val ColorOngoing = PressBrass

// Surfaces previously glassmorphic — now solid tonal steps with hairline edges.
val VibeGlassBg = PressInkSurface
val VibeGlassStroke = PressInkHairline
val SemiWhite = Color(0x14EFE6D5)
val ProgressBackgroundColor = Color(0x2E3B3229)
