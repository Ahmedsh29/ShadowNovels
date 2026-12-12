package com.lagradost.quicknovel

import com.lagradost.quicknovel.shadowsync.FolderWatchLogic
import com.lagradost.quicknovel.shadowsync.ImportHarvest
import com.lagradost.quicknovel.shadowsync.WatchCandidate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Folder-watch scan decisions (spec #48): import only EPUBs whose content
 * hash is not already in the library, not in flight, and not previously
 * failed; a book deleted from the library re-imports on the next scan.
 */
class FolderWatchDecisionTest {

    private fun cand(name: String, hash: String, size: Long = 100L, mtime: Long = 7L) =
        WatchCandidate(name = name, size = size, mtime = mtime, docUri = "content://tree/$name", hashId = hash)

    @Test
    fun `new epub is enqueued`() {
        val c = cand("New Book.epub", "b_aaaaaaaaaaaaaaaa")
        assertEquals(listOf(c), FolderWatchLogic.decideImports(listOf(c), emptySet(), emptySet(), emptySet()))
    }

    @Test
    fun `epub already in library by hash is skipped, whatever its filename`() {
        val c = cand("Renamed Copy.epub", "b_aaaaaaaaaaaaaaaa")
        val result = FolderWatchLogic.decideImports(listOf(c), setOf("b_aaaaaaaaaaaaaaaa"), emptySet(), emptySet())
        assertTrue(result.isEmpty())
    }

    @Test
    fun `deleted book still in folder re-imports`() {
        // Hash no longer in the library and no recorded failure: the spec's
        // documented v1 behavior is to import it again on the next scan.
        val c = cand("Deleted Book.epub", "b_bbbbbbbbbbbbbbbb")
        assertEquals(listOf(c), FolderWatchLogic.decideImports(listOf(c), emptySet(), emptySet(), emptySet()))
    }

    @Test
    fun `in-flight import is not enqueued twice`() {
        val c = cand("Book.epub", "b_cccccccccccccccc")
        val result = FolderWatchLogic.decideImports(listOf(c), emptySet(), setOf("b_cccccccccccccccc"), emptySet())
        assertTrue(result.isEmpty())
    }

    @Test
    fun `previously failed file is not retried`() {
        val c = cand("Corrupt.epub", "b_dddddddddddddddd")
        val result = FolderWatchLogic.decideImports(listOf(c), emptySet(), emptySet(), setOf(c.failedKey))
        assertTrue(result.isEmpty())
    }

    @Test
    fun `same content under two names imports once`() {
        val a = cand("One.epub", "b_eeeeeeeeeeeeeeee")
        val b = cand("Two.epub", "b_eeeeeeeeeeeeeeee")
        assertEquals(listOf(a), FolderWatchLogic.decideImports(listOf(a, b), emptySet(), emptySet(), emptySet()))
    }

    @Test
    fun `harvest keeps real failures and drops duplicate failures`() {
        val corrupt = ImportHarvest(failedKey = "Corrupt.epub|10|1", hashId = "b_1111111111111111", failed = true)
        val dupe = ImportHarvest(failedKey = "Dupe.epub|10|1", hashId = "b_2222222222222222", failed = true)
        val ok = ImportHarvest(failedKey = "Fine.epub|10|1", hashId = "b_3333333333333333", failed = false)
        val result = FolderWatchLogic.harvestFailures(
            listOf(corrupt, dupe, ok),
            libraryHashIds = setOf("b_2222222222222222"),
        )
        assertEquals(setOf("Corrupt.epub|10|1"), result)
    }
}
