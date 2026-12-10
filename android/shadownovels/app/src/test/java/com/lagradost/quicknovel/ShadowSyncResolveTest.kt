package com.lagradost.quicknovel

import com.lagradost.quicknovel.shadowsync.ShadowSync
import com.lagradost.quicknovel.ui.UiText
import com.lagradost.quicknovel.ui.toUiText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Regression tests for the chapter-12->13 sync drift.
 *
 * PC records carry epubjs hrefs/percent; phone chapters are TOC-based.
 * Percent->index conversion assumed uniform chapter sizes and landed a
 * chapter ahead. Resolution must prefer the exact chapter href, honor
 * last-write-wins against the local read timestamp, and stay put when the
 * resolved chapter is already current.
 *
 * Run with: ./gradlew :app:testDebugUnitTest
 */
class ShadowSyncResolveTest {

    private class FakeBook(private val hrefs: Map<Int, String>) : AbstractBook() {
        override val canReload = false
        override fun size(): Int = 3605
        override fun title(): String = "Example Book"
        override fun getChapterTitle(index: Int): UiText = "Chapter ${index - 1}".toUiText()
        override fun getLoadingStatus(index: Int): String? = null
        override fun getChapterHref(index: Int): String? = hrefs[index]
        override suspend fun getChapterData(index: Int, reload: Boolean): String = ""
        override fun expand(last: String): Boolean = false
        override fun author(): String? = null
        protected override suspend fun posterBytes(): ByteArray? = null
    }

    private val book = FakeBook(
        mapOf(
            12 to "EPUB/Text/0011_Chapter_11.xhtml",
            13 to "EPUB/Text/0012_Chapter_12.xhtml",
            14 to "EPUB/Text/0013_Chapter_13.xhtml",
            21 to "EPUB/Text/0020_Chapter_20.xhtml",
        )
    )

    // ── indexOfChapterHref: phone hrefs carry the EPUB/ prefix, PC hrefs don't ──

    @Test fun `pc href resolves via suffix match`() {
        assertEquals(13, book.indexOfChapterHref("Text/0012_Chapter_12.xhtml"))
    }

    @Test fun `phone href resolves exactly`() {
        assertEquals(14, book.indexOfChapterHref("EPUB/Text/0013_Chapter_13.xhtml"))
    }

    @Test fun `url-encoded href resolves after decode`() {
        assertEquals(13, book.indexOfChapterHref("EPUB%2FText%2F0012_Chapter_12.xhtml"))
    }

    @Test fun `bare filename resolves via basename fallback`() {
        assertEquals(21, book.indexOfChapterHref("0020_Chapter_20.xhtml"))
    }

    @Test fun `unknown href gives null`() {
        assertNull(book.indexOfChapterHref("Text/9999_Nope.xhtml"))
    }

    // ── resolveRemoteChapter ──

    private fun resolve(
        href: String? = null,
        percent: Double = 0.0,
        local: Int = 14,
        remoteAt: Long = 2_000L,
        localReadAt: Long = 1_000L,
        now: Long = 10_000L,
    ): Int? = ShadowSync.resolveRemoteChapter(
        chapterHref = href,
        percent = percent,
        totalChapters = 3605,
        localIndex = local,
        remoteUpdatedAt = remoteAt,
        localReadAt = localReadAt,
        nowMs = now,
        indexOfHref = { book.indexOfChapterHref(it) },
    )

    @Test fun `exact href forward wins over misleading percent`() {
        // percent 0.0001 floors to chapter 0; href is chapter 20 (index 21).
        assertEquals(21, resolve(href = "Text/0020_Chapter_20.xhtml", percent = 0.0001, local = 14))
    }

    @Test fun `exact href backward applies despite percent pointing forward`() {
        // percent 0.0099 floors to index 35; href is chapter 11 (index 12).
        assertEquals(12, resolve(href = "Text/0011_Chapter_11.xhtml", percent = 0.0099, local = 14))
    }

    @Test fun `newer record for current chapter resolves to current chapter`() {
        // Same chapter but newer remote: resolving to the current index lets
        // the caller apply the remote exact line within the chapter.
        assertEquals(14, resolve(href = "Text/0013_Chapter_13.xhtml", percent = 0.5, local = 14))
    }

    @Test fun `older record for current chapter is a no-op`() {
        assertNull(
            resolve(
                href = "Text/0013_Chapter_13.xhtml",
                remoteAt = 500L,
                localReadAt = 1_000L,
                local = 14,
            )
        )
    }

    @Test fun `stale record older than local read is ignored`() {
        assertNull(
            resolve(
                href = "Text/0020_Chapter_20.xhtml",
                remoteAt = 500L,
                localReadAt = 1_000L,
            )
        )
    }

    @Test fun `record older than a week is ignored`() {
        val week = 7L * 24 * 60 * 60 * 1000
        assertNull(
            resolve(
                href = "Text/0020_Chapter_20.xhtml",
                remoteAt = 10_000L - week,
                localReadAt = 0L,
                now = 10_000L + week,
            )
        )
    }

    @Test fun `percent fallback applies only forward`() {
        // local 14/3605 ~= 0.0039; 0.02 is ahead -> floor(0.02*3605)=72.
        assertEquals(72, resolve(percent = 0.02, local = 14))
        // 0.001 is behind -> nothing.
        assertNull(resolve(percent = 0.001, local = 14))
    }

    @Test fun `percent fallback applies at first open (unset local)`() {
        assertEquals(72, resolve(percent = 0.02, local = 0))
    }

    @Test fun `unresolvable href falls back to percent`() {
        assertEquals(72, resolve(href = "Text/nope.xhtml", percent = 0.02, local = 14))
    }
}
