package com.lagradost.quicknovel

import com.lagradost.quicknovel.shadowsync.ShadowSync
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Pairing-token helpers (spec #39): header value + connect-link parsing. */
class ShadowSyncTokenTest {

    @Test
    fun `auth header value`() {
        assertEquals("Bearer abc123", ShadowSync.authHeaderValue("abc123"))
        assertEquals("Bearer abc123", ShadowSync.authHeaderValue("  abc123  "))
        assertNull(ShadowSync.authHeaderValue(""))
        assertNull(ShadowSync.authHeaderValue("   "))
    }

    @Test
    fun `token from connect link`() {
        assertEquals(
            "tokXYZ",
            ShadowSync.tokenFromConnectLink(
                "shadownovels://connect?url=http%3A%2F%2F192.168.1.22%3A8765&token=tokXYZ"
            )
        )
        // Token first, url second; encoded characters decode.
        assertEquals(
            "a b/c",
            ShadowSync.tokenFromConnectLink("shadownovels://connect?token=a%20b%2Fc&url=http%3A%2F%2Fx")
        )
    }

    @Test
    fun `legacy connect link without token`() {
        assertNull(
            ShadowSync.tokenFromConnectLink("shadownovels://connect?url=http%3A%2F%2F192.168.1.22%3A8765")
        )
        assertNull(ShadowSync.tokenFromConnectLink("http://192.168.1.22:8765"))
        assertNull(ShadowSync.tokenFromConnectLink(""))
    }
}
