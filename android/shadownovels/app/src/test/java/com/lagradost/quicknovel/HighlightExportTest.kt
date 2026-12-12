package com.lagradost.quicknovel

import com.lagradost.quicknovel.shadowsync.HighlightExport
import com.lagradost.quicknovel.shadowsync.HighlightSync.HighlightRec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phone highlights -> markdown (spec #53), mirroring the PC generator in
 * pc/web/src/main.tsx: live records only (no tombstones/blanks), oldest
 * first, `> — Ch. N · YYYY-MM-DD` attribution lines.
 */
class HighlightExportTest {

    private fun rec(
        id: String,
        bookId: String = "b_aaaaaaaaaaaaaaaa",
        name: String = "Shadow Slave",
        text: String = "some text",
        note: String = "",
        chapterIndex: Int? = 431,
        chapterHref: String? = null,
        createdAt: Long = 1768435200000L, // 2026-01-15T00:00:00Z
        deleted: Boolean = false,
    ) = HighlightRec(
        id = id,
        bookId = bookId,
        name = name,
        chapterHref = chapterHref,
        chapterIndex = chapterIndex,
        text = text,
        note = note,
        createdAt = createdAt,
        deleted = deleted,
    )

    @Test
    fun `per-book markdown shape, ordering, and exclusions`() {
        val later = rec("2", text = "second\nline", note = "my note", createdAt = 1768435200000L)
        val earlier = rec("1", text = "first", createdAt = 1768348800000L)
        val tombstone = rec("3", text = "deleted highlight", deleted = true)
        val blank = rec("4", text = "  ")
        val md = HighlightExport.highlightsToMarkdown(
            listOf(later, tombstone, earlier, blank),
            "Shadow Slave",
        )
        val expected = """
            # Shadow Slave

            > first
            > — Ch. 432 · 2026-01-14

            > second
            > line
            > — note: my note
            > — Ch. 432 · 2026-01-15

        """.trimIndent()
        assertEquals(expected, md)
    }

    @Test
    fun `chapter label falls back to href basename then Unknown chapter`() {
        val byHref = rec("1", chapterIndex = null, chapterHref = "EPUB/Text/0031_Chapter_432_First_Day.xhtml")
        assertEquals("0031_Chapter_432_First_Day", HighlightExport.chapterLabel(byHref))
        val bare = rec("2", chapterIndex = null, chapterHref = null)
        assertEquals("Unknown chapter", HighlightExport.chapterLabel(bare))
    }

    @Test
    fun `all-books export groups by book sorted by name`() {
        val ss = rec("1", bookId = "b_ss", name = "Shadow Slave", text = "ss one")
        val bems = rec("2", bookId = "b_bems", name = "Building Energy Guide", text = "bems one")
        val nameless = rec("3", bookId = "b_other", name = "", text = "other one")
        val md = HighlightExport.allHighlightsToMarkdown(listOf(ss, nameless, bems))
        val bemsIdx = md.indexOf("# Building Energy Guide")
        val unknownIdx = md.indexOf("# Unknown book")
        val ssIdx = md.indexOf("# Shadow Slave")
        assertTrue(bemsIdx in 0 until ssIdx && ssIdx < unknownIdx)
        assertTrue(md.contains("> bems one"))
    }

    @Test
    fun `all-books export is empty when nothing is live`() {
        val md = HighlightExport.allHighlightsToMarkdown(
            listOf(rec("1", deleted = true), rec("2", text = ""))
        )
        assertEquals("", md)
    }

    @Test
    fun `hasLiveHighlights respects tombstones and blanks`() {
        assertTrue(!HighlightExport.hasLiveHighlights(listOf(rec("1", deleted = true), rec("2", text = " "))))
        assertTrue(HighlightExport.hasLiveHighlights(listOf(rec("1"))))
    }
}
