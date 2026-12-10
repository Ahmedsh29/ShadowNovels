package com.lagradost.quicknovel

import kotlinx.coroutines.runBlocking
import me.ag2s.epublib.domain.EpubBook
import me.ag2s.epublib.domain.Resource
import me.ag2s.epublib.domain.Spine
import me.ag2s.epublib.domain.TOCReference
import me.ag2s.epublib.domain.TableOfContents
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Chapter model for epubs whose TOC contains heading references inside a
 * single spine resource (e.g. guides generated with per-heading nav entries):
 * consecutive references sharing one resource must coalesce into one chapter,
 * and chapter content must never slice empty.
 * Run with: ./gradlew :app:testDebugUnitTest
 */
class RegularBookChapterSlicingTest {

    private fun resource(href: String, text: String) =
        Resource(text.toByteArray(Charsets.UTF_8), href)

    private val chap1 = resource("chap1.xhtml", "<p>one</p>")
    private val chap2 = resource("chap2.xhtml", "<p>two</p>")
    private val chap3 = resource("chap3.xhtml", "<p>three</p>")

    private fun bookOf(toc: List<TOCReference>, spineRes: List<Resource>): RegularBook {
        val epub = EpubBook().apply {
            tableOfContents = TableOfContents(toc)
            spine = Spine().apply { spineRes.forEach { addResource(it) } }
        }
        return RegularBook(epub)
    }

    private fun book(): RegularBook {
        return bookOf(
            listOf(
                TOCReference("Chapter 1", chap1),
                TOCReference(
                    "Chapter 2", chap2, null,
                    listOf(
                        TOCReference("Section 2.1", chap2, "s21"),
                        TOCReference("Section 2.2", chap2, "s22"),
                    ),
                ),
                TOCReference("Chapter 3", chap3),
            ),
            listOf(chap1, chap2, chap3),
        )
    }

    @Test
    fun `heading refs inside one resource coalesce into one chapter`() {
        assertEquals(3, book().size())
    }

    @Test
    fun `chapter two content is not blank`() = runBlocking {
        assertTrue(book().getChapterData(1, false).contains("two"))
    }

    @Test
    fun `last chapter content is not blank`() = runBlocking {
        assertTrue(book().getChapterData(2, false).contains("three"))
    }

    @Test
    fun `href resolves to the coalesced chapter index`() {
        assertEquals(1, book().indexOfChapterHref("chap2.xhtml"))
    }

    @Test
    fun `every coalesced chapter renders its content`() = runBlocking {
        val b = book()
        val expected = listOf("one", "two", "three")
        for (i in 0 until b.size()) {
            assertTrue(b.getChapterData(i, false).contains(expected[i]))
        }
    }

    @Test
    fun `chapter-per-file book is unchanged`() = runBlocking {
        val book = bookOf(
            listOf(
                TOCReference("Chapter 1", chap1),
                TOCReference("Chapter 2", chap2),
                TOCReference("Chapter 3", chap3),
            ),
            listOf(chap1, chap2, chap3),
        )
        assertEquals(3, book.size())
        assertEquals(1, book.indexOfChapterHref("chap2.xhtml"))
        assertTrue(book.getChapterData(1, false).contains("two"))
    }

    @Test
    fun `out of range chapter index yields empty not crash`() = runBlocking {
        assertEquals("", book().getChapterData(99, false))
    }

    @Test
    fun `resource missing from spine yields empty chapter`() = runBlocking {
        // Blank is correct here: the entry points outside the spine. Dropping
        // it at init would shift indices that remote records resolve by.
        val a = resource("chap1.xhtml", "<p>one</p>")
        val ghost = resource("ghost.xhtml", "<p>boo</p>")
        val b = bookOf(
            listOf(TOCReference("Chapter 1", a), TOCReference("Ghost", ghost)),
            listOf(a),
        )
        assertEquals("", b.getChapterData(1, false))
    }

    @Test
    fun `chapter before a missing-from-spine entry does not swallow the rest`() = runBlocking {
        val a = resource("chap1.xhtml", "<p>one</p>")
        val ghost = resource("ghost.xhtml", "<p>boo</p>")
        val c = resource("chap3.xhtml", "<p>three</p>")
        val b = bookOf(
            listOf(
                TOCReference("Chapter 1", a),
                TOCReference("Ghost", ghost),
                TOCReference("Chapter 3", c),
            ),
            listOf(a, c),
        )
        val chapter1 = b.getChapterData(0, false)
        assertTrue(chapter1.contains("one"))
        assertFalse(chapter1.contains("three"))
    }

    @Test
    fun `toc order differing from spine order still renders chapter`() = runBlocking {
        val a = resource("chap1.xhtml", "<p>one</p>")
        val b = resource("chap2.xhtml", "<p>two</p>")
        val book = bookOf(
            listOf(TOCReference("Chapter 2", b), TOCReference("Chapter 1", a)),
            listOf(a, b),
        )
        assertTrue(book.getChapterData(0, false).contains("two"))
    }
}
