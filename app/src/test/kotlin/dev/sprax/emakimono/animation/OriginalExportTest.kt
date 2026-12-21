package dev.sprax.emakimono.animation

import dev.sprax.emakimono.data.model.Animation
import dev.sprax.emakimono.data.model.AnimationFrame
import dev.sprax.emakimono.data.settings.AnimationFormat
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class OriginalExportTest {
    @get:Rule val folder = TemporaryFolder()

    private val first = "https://i.pximg.net/img-original/img/2026/12/01/10/20/30/153415978_ugoira0.jpg"

    @Test fun frame_n_replaces_the_zero_before_the_extension() {
        assertEquals(first, frameUrl(first, 0))
        assertEquals("https://i.pximg.net/img-original/img/2026/12/01/10/20/30/153415978_ugoira5.jpg", frameUrl(first, 5))
    }

    @Test fun a_two_digit_frame_number_is_written_whole() {
        assertEquals("https://i.pximg.net/img-original/img/2026/12/01/10/20/30/153415978_ugoira12.jpg", frameUrl(first, 12))
    }

    @Test fun an_id_that_ends_in_zero_keeps_its_zero() {
        val url = "https://i.pximg.net/img-original/img/2026/12/01/10/20/30/152965570_ugoira0.png"
        assertEquals("https://i.pximg.net/img-original/img/2026/12/01/10/20/30/152965570_ugoira3.png", frameUrl(url, 3))
    }

    @Test fun an_extension_with_digits_stays() {
        val url = "https://i.pximg.net/img-original/img/2026/12/01/10/20/30/100_ugoira0.jp2"
        assertEquals("https://i.pximg.net/img-original/img/2026/12/01/10/20/30/100_ugoira7.jp2", frameUrl(url, 7))
    }

    @Test fun only_works_larger_than_1920_by_1080_use_original_frames_and_only_under_original_size() {
        val original = AnimationFormat.Mp4OriginalSize
        assertFalse(usesOriginalFrames(original, 1920, 1080))
        assertTrue(usesOriginalFrames(original, 1921, 1080))
        assertTrue(usesOriginalFrames(original, 1920, 1081))
        assertTrue(usesOriginalFrames(original, 2000, 1016))
        assertFalse(usesOriginalFrames(original, 560, 315))
        assertFalse(usesOriginalFrames(original, 0, 0))

        val mp4 = AnimationFormat.Mp4
        assertFalse(usesOriginalFrames(mp4, 1920, 1080))
        assertFalse(usesOriginalFrames(mp4, 1921, 1080))
        assertFalse(usesOriginalFrames(mp4, 1920, 1081))
        assertFalse(usesOriginalFrames(mp4, 0, 0))
    }

    @Test fun progress_counts_frames() {
        assertEquals("0 of 86 frames", framesLine(0, 86))
        assertEquals("12 of 86 frames", framesLine(12, 86))
    }

    @Test fun the_fallback_note_names_the_size_and_the_reason() {
        assertEquals("Saved at 1920×1080: this device can't encode the original size", SAVED_AT_ZIP_SIZE)
    }

    @Test fun an_address_without_ugoira0_and_extension_at_its_end_is_refused() {
        assertThrows(IOException::class.java) { frameUrl("$first?x=1", 1) }
        assertThrows(IOException::class.java) { frameUrl("https://i.pximg.net/img-original/img/2026/12/01/10/20/30/153415978_p0.jpg", 1) }
    }

    @Test fun only_encoder_trouble_counts_as_a_refused_original_size() {
        val damaged = DamagedFrameException("/frames/1/3", null)
        assertSame(damaged, originalSizeFailure(damaged))
        val cancelled = CancellationException("left")
        assertSame(cancelled, originalSizeFailure(cancelled))

        val diskFull = originalSizeFailure(IOException("No space left on device"))
        assertTrue(diskFull is ConversionFailedException)
        assertFalse(diskFull is OriginalSizeRefusedException)

        assertTrue(originalSizeFailure(IllegalStateException("configure")) is OriginalSizeRefusedException)
        assertTrue(originalSizeFailure(OutOfMemoryError()) is OriginalSizeRefusedException)
    }

    @Test fun an_original_size_encode_waits_for_the_shared_encoding_lock() = runBlocking {
        val encoding = Mutex()
        val encodes = AtomicInteger()
        val export = OriginalExport(
            { Animation("zip", List(2) { AnimationFrame("$it.jpg", 100) }) },
            { _, into -> into.writeText("frame") },
            { _, _, out, _ -> encodes.incrementAndGet(); out.writeText("mp4") },
            { error("no zip") },
            folder.root.resolve("frames"),
            encoding,
        )
        encoding.lock()
        val saving = async(Dispatchers.Default) { export.mp4(1, first) }
        delay(300)
        assertEquals(0, encodes.get())

        encoding.unlock()
        saving.await()
        assertEquals(1, encodes.get())
    }

    @Test fun the_sweep_removes_only_old_leftovers() {
        val dir = folder.newFolder("frames")
        val old = dir.resolve("1").apply { mkdirs(); resolve("0").writeText("frame") }
        val oldVideo = dir.resolve("2.mp4").apply { writeText("mp4") }
        val young = dir.resolve("3").apply { mkdirs(); resolve("0").writeText("frame") }
        val eightDaysAgo = System.currentTimeMillis() - 8 * 24 * 60 * 60 * 1000L
        old.setLastModified(eightDaysAgo)
        oldVideo.setLastModified(eightDaysAgo)
        val export = OriginalExport({ error("unused") }, { _, _ -> }, { _, _, _, _ -> }, { error("unused") }, dir, Mutex())

        export.sweep()

        assertFalse(old.exists())
        assertFalse(oldVideo.exists())
        assertTrue(young.resolve("0").exists())
    }
}
