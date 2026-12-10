package com.lagradost.quicknovel

import com.lagradost.quicknovel.shadowsync.HighlightSync
import com.lagradost.quicknovel.shadowsync.HighlightSync.HighlightRec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Highlights store logic: per-id last-write-wins merge with tombstones,
 * chapter matching across PC/phone href shapes, and text anchoring.
 * Run with: ./gradlew :app:testDebugUnitTest
 */
class HighlightSyncTest {
    private fun rec(id: String, updatedAt: Long, text: String = "some text", deleted: Boolean = false) =
        HighlightRec(
            id = id,
            bookId = "shadow-slave",
            chapterHref = "Text/0009_Chapter_9_Wishful_Thinking.xhtml",
            cfi = "epubcfi(/6/20!/4/2/1:0)",
            text = text,
            createdAt = 100L,
            updatedAt = updatedAt,
            device = "pc",
            deleted = deleted,
        )

    @Test
    fun `merge keeps newer remote and newer local per id`() {
        val local = mapOf(
            "a" to rec("a", updatedAt = 10L, text = "local a"),
            "b" to rec("b", updatedAt = 200L, text = "local b"),
        )
        val remote = mapOf(
            "a" to rec("a", updatedAt = 20L, text = "remote a"),
            "b" to rec("b", updatedAt = 100L, text = "remote b"),
            "c" to rec("c", updatedAt = 5L, text = "remote c"),
        )
        val merged = HighlightSync.merge(local, remote)
        assertEquals("remote a", merged["a"]?.text)
        assertEquals("local b", merged["b"]?.text)
        assertEquals("remote c", merged["c"]?.text)
    }

    @Test
    fun `merge keeps tombstone when it is newer`() {
        val local = mapOf("a" to rec("a", updatedAt = 50L, deleted = true))
        val remote = mapOf("a" to rec("a", updatedAt = 10L))
        val merged = HighlightSync.merge(local, remote)
        assertTrue(merged["a"]!!.deleted)
    }

    @Test
    fun `matchesChapter by index, by href suffix, and by basename`() {
        val href = "Text/0009_Chapter_9_Wishful_Thinking.xhtml"
        // Phone-created record: index wins even if href shapes differ.
        assertTrue(HighlightSync.matchesChapter(9, "EPUB/Text/other.xhtml", 9, href))
        // PC-created record: suffix match across EPUB/ prefix.
        assertTrue(HighlightSync.matchesChapter(null, "EPUB/$href", 42, href))
        assertTrue(HighlightSync.matchesChapter(null, href, 42, "EPUB/$href"))
        // Basename fallback.
        assertTrue(HighlightSync.matchesChapter(null, "a/b/$href", 42, "x/y/$href"))
        // Different chapter does not match.
        assertFalse(HighlightSync.matchesChapter(null, href, 42, "Text/0010_Chapter_10.xhtml"))
        assertFalse(HighlightSync.matchesChapter(9, href, 10, "Text/0010_Chapter_10.xhtml"))
        // Missing href on either side: index-free record cannot match.
        assertFalse(HighlightSync.matchesChapter(null, null, 9, href))
        assertFalse(HighlightSync.matchesChapter(null, href, 9, null))
    }

    @Test
    fun `findRanges exact occurrences`() {
        val text = "the quick brown fox jumps over the lazy dog"
        val ranges = HighlightSync.findRanges(text, "the")
        assertEquals(2, ranges.size)
        assertEquals(0..2, ranges[0])
        assertEquals(31..33, ranges[1])
    }

    @Test
    fun `findRanges whitespace-normalized fallback maps back to original offsets`() {
        val text = "He said\n  hello   there\nworld."
        val ranges = HighlightSync.findRanges(text, "hello there world")
        assertEquals(1, ranges.size)
        assertEquals(text.indexOf("hello"), ranges[0].first)
        assertEquals(text.indexOf("world.") + "world".length - 1, ranges[0].last)
    }

    @Test
    fun `findRanges blank or missing needle`() {
        assertTrue(HighlightSync.findRanges("abc", "   ").isEmpty())
        assertTrue(HighlightSync.findRanges("abc", "xyz").isEmpty())
        assertTrue(HighlightSync.findRanges("", "x").isEmpty())
    }

    @Test
    fun `colorInt maps PC color names`() {
        assertEquals(0xFFFFD54D.toInt(), HighlightSync.colorInt("yellow"))
        assertEquals(0xFFFFD54D.toInt(), HighlightSync.colorInt(null))
        assertEquals(0xFF81C784.toInt(), HighlightSync.colorInt("green"))
        assertEquals(0xFF64B5F6.toInt(), HighlightSync.colorInt("blue"))
        assertEquals(0xFFF48FB1.toInt(), HighlightSync.colorInt("pink"))
    }
}
