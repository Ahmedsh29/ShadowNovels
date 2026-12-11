package com.lagradost.quicknovel

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Share-to-import gate (spec #47): book mime/extension acceptance. */
class ShareImportGateTest {

    @Test
    fun `accepts epub by mime or extension`() {
        assertTrue(isImportableBook("application/epub+zip", "anything.bin"))
        assertTrue(isImportableBook("", "Book.epub"))
        assertTrue(isImportableBook("application/octet-stream", "BOOK.EPUB"))
    }

    @Test
    fun `accepts pdf mobi azw3`() {
        assertTrue(isImportableBook("", "doc.pdf"))
        assertTrue(isImportableBook("", "book.mobi"))
        assertTrue(isImportableBook("", "book.azw3"))
        assertTrue(isImportableBook("application/pdf", "noext"))
    }

    @Test
    fun `rejects non-books`() {
        assertFalse(isImportableBook("text/plain", "notes.txt"))
        assertFalse(isImportableBook("image/png", "cover.png"))
        assertFalse(isImportableBook("", "archive.zip"))
        assertFalse(isImportableBook("", "noextension"))
    }
}
