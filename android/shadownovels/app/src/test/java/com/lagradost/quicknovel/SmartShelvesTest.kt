package com.lagradost.quicknovel

import com.lagradost.quicknovel.ui.download.SmartBookFacts
import com.lagradost.quicknovel.ui.download.longestBooks
import com.lagradost.quicknovel.ui.download.mostHighlighted
import com.lagradost.quicknovel.ui.download.recentlyFinished
import org.junit.Assert.assertEquals
import org.junit.Test

/** Smart-shelf selectors (spec #56): ordering, filtering, limits. */
class SmartShelvesTest {

    private val facts = listOf(
        SmartBookFacts(id = 1, name = "Shadow Slave", chapters = 3573, highlights = 12, finished = false, lastAccess = 300),
        SmartBookFacts(id = 2, name = "BEMS", chapters = 14, highlights = 0, finished = false, lastAccess = 200),
        SmartBookFacts(id = 3, name = "Finished One", chapters = 100, highlights = 3, finished = true, lastAccess = 100),
        SmartBookFacts(id = 4, name = "Finished Two", chapters = 50, highlights = 0, finished = true, lastAccess = 400),
        SmartBookFacts(id = 5, name = "No Chapters", chapters = 0, highlights = 7, finished = false, lastAccess = 500),
    )

    @Test
    fun `longest sorts by chapters and skips unknown lengths`() {
        assertEquals(listOf(1, 3, 4, 2), longestBooks(facts))
        assertEquals(listOf(1, 3), longestBooks(facts, limit = 2))
    }

    @Test
    fun `most highlighted requires at least one`() {
        assertEquals(listOf(1, 5, 3), mostHighlighted(facts))
    }

    @Test
    fun `recently finished orders by last access desc`() {
        assertEquals(listOf(4, 3), recentlyFinished(facts))
    }

    @Test
    fun `empty facts give empty shelves`() {
        assertEquals(emptyList<Int>(), longestBooks(emptyList()))
        assertEquals(emptyList<Int>(), mostHighlighted(emptyList()))
        assertEquals(emptyList<Int>(), recentlyFinished(emptyList()))
    }
}
