package dev.sprax.emakimono.data.model

import org.junit.Assert.assertEquals
import org.junit.Test

class WorkTest {
    private fun page(large: String) = WorkPage("s", "m", large, "o")

    @Test fun viewer_url_drops_size_segment() {
        val large = "https://i.pximg.net/c/600x1200_90/img-master/img/2026/01/02/03/04/05/1_p0_master1200.jpg"
        assertEquals(
            "https://i.pximg.net/img-master/img/2026/01/02/03/04/05/1_p0_master1200.jpg",
            page(large).viewerUrl,
        )
    }

    @Test fun viewer_url_without_segment_is_unchanged() {
        val large = "https://i.pximg.net/img-master/img/2026/01/02/03/04/05/1_p0_master1200.jpg"
        assertEquals(large, page(large).viewerUrl)
    }
}
