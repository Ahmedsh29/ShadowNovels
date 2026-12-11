package com.lagradost.quicknovel

import com.lagradost.quicknovel.shadowsync.HighlightSync
import com.lagradost.quicknovel.shadowsync.ShadowSync
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Content-hash Book ID derivation (spec #33): identical bytes -> identical
 * id regardless of filename; stored full SHA-256 hex maps to the same
 * truncated canonical form the PC server derives.
 */
class ShadowSyncHashIdTest {

    @Test
    fun `same bytes give same id`() {
        val bytes = "fake-epub-bytes".toByteArray()
        assertEquals(ShadowSync.hashIdForBytes(bytes), ShadowSync.hashIdForBytes(bytes.copyOf()))
    }

    @Test
    fun `different bytes give different ids`() {
        val a = ShadowSync.hashIdForBytes("book-a".toByteArray())
        val b = ShadowSync.hashIdForBytes("book-b".toByteArray())
        org.junit.Assert.assertNotEquals(a, b)
    }

    @Test
    fun `id format is b_ plus 16 hex`() {
        val id = ShadowSync.hashIdForBytes("x".toByteArray())
        org.junit.Assert.assertTrue(id.startsWith("b_"))
        assertEquals(18, id.length)
        id.substring(2).toLong(16)
    }

    @Test
    fun `full stored sha256 hex truncates to canonical id`() {
        val bytes = "shadow slave epub".toByteArray()
        val full = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it) }
        assertEquals(ShadowSync.hashIdForBytes(bytes), ShadowSync.hashIdFromFullHex(full))
        // Case-insensitive storage from the import worker still matches.
        assertEquals(ShadowSync.hashIdForBytes(bytes), ShadowSync.hashIdFromFullHex(full.uppercase()))
    }

    @Test
    fun `non-sha256 stored hashes are rejected`() {
        assertNull(ShadowSync.hashIdFromFullHex(null))
        assertNull(ShadowSync.hashIdFromFullHex("abc123")) // short junk
        assertNull(ShadowSync.hashIdFromFullHex("g".repeat(64))) // 64 chars, not hex
        assertNull(ShadowSync.hashIdFromFullHex("a".repeat(63)))
    }

    @Test
    fun `highlight rekey rewrites legacy slug bookIds only`() {
        val recs = mapOf(
            "h1" to HighlightSync.HighlightRec(id = "h1", bookId = "shadow-slave", text = "t"),
            "h2" to HighlightSync.HighlightRec(id = "h2", bookId = "b_0123456789abcdef", text = "u"),
            "h3" to HighlightSync.HighlightRec(id = "h3", bookId = "unknown", text = "v"),
        )
        val out = HighlightSync.rekey(recs, mapOf("shadow-slave" to "b_0123456789abcdef"))
        assertEquals("b_0123456789abcdef", out.getValue("h1").bookId)
        assertEquals("b_0123456789abcdef", out.getValue("h2").bookId)
        assertEquals("unknown", out.getValue("h3").bookId)
    }
}
