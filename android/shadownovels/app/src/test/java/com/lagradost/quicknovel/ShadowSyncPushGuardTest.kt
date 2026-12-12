package com.lagradost.quicknovel

import com.lagradost.quicknovel.shadowsync.ShadowSync
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Shared push guard: a stale local position must never overwrite a newer
 * remote Progress record, from either push path (reader or background
 * worker). Predicate-level cases live in ShadowSyncWorkerTest; these cover
 * the record-level decision both paths now share.
 * Run with: ./gradlew :app:testDebugUnitTest
 */
class ShadowSyncPushGuardTest {

    private fun remote(device: String, updatedAt: Long, chapterIndex: Int? = null) = ShadowSync.Progress(
        id = "shadow-slave",
        name = "Shadow Slave.epub",
        percent = 0.12,
        chapterIndex = chapterIndex,
        updatedAt = updatedAt,
        device = device,
    )

    @Test
    fun `pc record newer than local read blocks push`() {
        assertTrue(ShadowSync.shouldSkipPush(remote("pc", 200L), 100L))
    }

    @Test
    fun `no remote record does not block push`() {
        assertFalse(ShadowSync.shouldSkipPush(null, 100L))
    }

    @Test
    fun `own-phone remote record does not block push`() {
        assertFalse(ShadowSync.shouldSkipPush(remote("phone", 200L), 100L))
    }

    @Test
    fun `local ahead of remote never blocks push`() {
        // VPN-blocked morning read: local at Ch.432 (idx 435), remote PC
        // re-stamped Ch.421 (idx 424) with a newer timestamp. Local ahead
        // must push so the server learns the newer position.
        assertFalse(ShadowSync.shouldSkipPush(remote("pc", 200L, chapterIndex = 424), 100L, localChapterIndex = 435))
    }

    @Test
    fun `local behind remote still blocks push when remote newer`() {
        assertTrue(ShadowSync.shouldSkipPush(remote("pc", 200L, chapterIndex = 435), 100L, localChapterIndex = 424))
    }

    @Test
    fun `local equal to remote still blocks when remote newer`() {
        assertTrue(ShadowSync.shouldSkipPush(remote("pc", 200L, chapterIndex = 424), 100L, localChapterIndex = 424))
    }
}
