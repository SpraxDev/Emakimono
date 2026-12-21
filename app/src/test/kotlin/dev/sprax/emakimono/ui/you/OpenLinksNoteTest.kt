package dev.sprax.emakimono.ui.you

import org.junit.Assert.assertEquals
import org.junit.Test

class OpenLinksNoteTest {
    @Test
    fun android_12_and_later_names_add_link() {
        assertEquals("Android asks you to allow this once: choose Add link, then tick both pixiv.net entries", openLinksNote(31))
    }

    @Test
    fun android_10_and_11_name_open_supported_links() {
        val note = "Android asks you to allow this once: choose Open by default (under Advanced), then set Open supported links to Open in this app"
        assertEquals(note, openLinksNote(29))
        assertEquals(note, openLinksNote(30))
    }
}
