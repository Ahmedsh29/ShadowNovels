package com.lagradost.quicknovel

import com.lagradost.quicknovel.shadowsync.FontSync
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Font sync name filtering/diffing (spec #57): allowlisted extensions only,
 * no path separators, filename identity (same name = same font in v1).
 */
class FontSyncTest {

    @Test
    fun `font filename allowlist`() {
        assertTrue(FontSync.isFontFileName("Serif.ttf"))
        assertTrue(FontSync.isFontFileName("Display.OTF"))
        assertTrue(FontSync.isFontFileName("Web.woff2"))
        assertFalse(FontSync.isFontFileName("notes.txt"))
        assertFalse(FontSync.isFontFileName("evil.exe"))
        assertFalse(FontSync.isFontFileName("sub/Font.ttf"))
        assertFalse(FontSync.isFontFileName("sub\\Font.ttf"))
        assertFalse(FontSync.isFontFileName("noext"))
    }

    @Test
    fun `missingFonts returns remote names the phone lacks`() {
        val remote = listOf("Have.ttf", "Missing.otf", "notes.txt", "sub/Hidden.ttf")
        assertEquals(listOf("Missing.otf"), FontSync.missingFonts(remote, setOf("Have.ttf")))
    }

    @Test
    fun `fontsToPush returns local names the PC lacks`() {
        val local = listOf("Have.ttf", "New.woff", "readme.md")
        assertEquals(listOf("New.woff"), FontSync.fontsToPush(local, setOf("Have.ttf")))
    }

    @Test
    fun `empty sides diff to empty`() {
        assertTrue(FontSync.missingFonts(emptyList(), setOf("a.ttf")).isEmpty())
        assertTrue(FontSync.fontsToPush(emptyList(), setOf("a.ttf")).isEmpty())
        assertTrue(FontSync.missingFonts(listOf("a.ttf"), setOf("a.ttf")).isEmpty())
    }
}
