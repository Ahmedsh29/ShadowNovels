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

    private fun remote(device: String, updatedAt: Long) = ShadowSync.Progress(
        id = "shadow-slave",
        name = "Shadow Slave.epub",
        percent = 0.12,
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
}
