package dev.sprax.emakimono.ui.viewer

import dev.sprax.emakimono.download.mimeType
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ShareTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun share_file_name_has_the_title_whatever_the_file_naming() {
        val url = "https://i.pximg.net/img-original/img/2026/01/01/00/00/00/1000_p2.png"
        val source = folder.newFile("cached").apply { writeText("image bytes") }
        val shareDir = folder.newFolder("share")
        shareDir.resolve("earlier_999_p0.jpg").writeText("old")

        val copy = copyForSharing(source, shareDir, "Paper lanterns", 1000, 2, 3, url)

        assertEquals("Paper lanterns_1000_p2.png", copy.name)
        assertEquals(shareDir, copy.parentFile)
        assertEquals("image bytes", copy.readText())
        assertEquals(listOf(copy.name), shareDir.list()!!.toList())
    }

    @Test fun a_shared_video_is_named_after_the_work() {
        val url = "https://i.pximg.net/img-original/img/2026/01/01/00/00/00/1000_ugoira0.jpg"
        val source = folder.newFile("1000.mp4").apply { writeText("video bytes") }
        val shareDir = folder.newFolder("share")
        shareDir.resolve("Earlier_999_p0.jpg").writeText("old")

        val copy = copyForSharing(source, shareDir, "Title", 1000, 0, 1, url)

        assertEquals("Title_1000_p0.mp4", copy.name)
        assertEquals("video bytes", copy.readText())
        assertEquals(listOf(copy.name), shareDir.list()!!.toList())
        assertEquals("video/mp4", mimeType(url))
    }
}
