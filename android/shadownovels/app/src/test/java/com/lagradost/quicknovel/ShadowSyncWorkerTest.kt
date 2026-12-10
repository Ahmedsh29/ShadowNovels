package com.lagradost.quicknovel

import com.lagradost.quicknovel.shadowsync.ShadowSyncWorker
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Background-push guard: a newer remote (PC) record blocks pushing the
 * stale local position with a fresh timestamp.
 * Run with: ./gradlew :app:testDebugUnitTest
 */
class ShadowSyncWorkerTest {

    @Test
    fun `remote newer than local read blocks push`() {
        assertTrue(ShadowSyncWorker.remoteIsNewer("pc", remoteUpdatedAt = 200L, localReadAt = 100L))
    }

    @Test
    fun `older or same-device remote does not block push`() {
        assertFalse(ShadowSyncWorker.remoteIsNewer("pc", remoteUpdatedAt = 50L, localReadAt = 100L))
        assertFalse(ShadowSyncWorker.remoteIsNewer("phone", remoteUpdatedAt = 200L, localReadAt = 100L))
        assertFalse(ShadowSyncWorker.remoteIsNewer(null, remoteUpdatedAt = 200L, localReadAt = 100L))
        assertFalse(ShadowSyncWorker.remoteIsNewer("", remoteUpdatedAt = 200L, localReadAt = 100L))
    }

    @Test
    fun `unknown local read time lets pc record win`() {
        // No recorded local read: the remote record is the only evidence of
        // progress, and an unstamped local position must not mint a fresh
        // timestamp that beats it.
        assertTrue(ShadowSyncWorker.remoteIsNewer("pc", remoteUpdatedAt = 200L, localReadAt = 0L))
    }
}
