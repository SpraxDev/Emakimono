package dev.sprax.emakimono.animation

import dev.sprax.emakimono.data.model.Animation
import dev.sprax.emakimono.data.model.AnimationFrame
import dev.sprax.emakimono.download.HttpStatusException
import dev.sprax.emakimono.download.Progress
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class AnimationExportTest {
    @get:Rule val folder = TemporaryFolder()

    private val metadataCalls = mutableListOf<Long>()
    private val zipCalls = mutableListOf<String>()
    private val zipStarts = mutableListOf<Long>()
    private val encodeCalls = mutableListOf<Pair<File, Animation>>()
    private val encodeOuts = mutableListOf<File>()
    private val encodeSpans = mutableListOf<Pair<Long, Long>>()
    private val zipFailures = mutableMapOf<String, Exception>()
    private val transfers = MutableStateFlow<Map<String, Progress>>(emptyMap())
    private var zipGate: CompletableDeferred<Unit>? = null
    private var encodeBody: suspend (out: File, report: (Int, Int) -> Unit) -> Unit = { out, _ -> out.writeText("mp4") }
    private val dir by lazy { folder.root.resolve("animations") }

    private fun fetchMetadata(workId: Long): Animation {
        metadataCalls += workId
        return animationOf(workId)
    }

    private fun TestScope.export(animation: suspend (Long) -> Animation = ::fetchMetadata) = AnimationExport(
        animation = animation,
        fetchZip = { url ->
            zipCalls += url
            zipStarts += testScheduler.currentTime
            zipFailures[url]?.let { throw it }
            zipGate?.await()
            delay(ZIP_MS)
            folder.root.resolve(url.substringAfterLast('/')).apply { writeText("zip") }
        },
        encode = { zip, animation, out, report ->
            encodeCalls += zip to animation
            encodeOuts += out
            val start = testScheduler.currentTime
            try {
                delay(ENCODE_MS)
                encodeBody(out, report)
            } finally {
                encodeSpans += start to testScheduler.currentTime
            }
        },
        dir = dir,
        transfers = transfers,
        scope = backgroundScope,
        encoding = Mutex(),
    )

    @Test fun exports_the_large_zip() = runTest {
        val file = export().mp4(1000)

        assertEquals(listOf(largeZip(1000)), zipCalls)
        assertEquals(listOf(folder.root.resolve("1000_ugoira1920x1080.zip") to animationOf(1000)), encodeCalls)
        assertEquals(listOf(dir.resolve("1000.mp4.part")), encodeOuts)
        assertEquals(dir.resolve("1000.mp4"), file)
        assertEquals("mp4", file.readText())
        assertEquals(listOf("1000.mp4"), dir.list()!!.toList())
    }

    @Test fun playing_then_exporting_one_work_fetches_its_metadata_once() = runTest {
        val animations = Animations(::fetchMetadata, { url -> folder.root.resolve(url.substringAfterLast('/')) }, transfers, emptyList())

        animations.load(1000)
        export(animations::metadata).mp4(1000)

        assertEquals(listOf(1000L), metadataCalls)
    }

    @Test fun falls_back_to_the_small_zip_on_404() = runTest {
        zipFailures[largeZip(1000)] = HttpStatusException(404)

        val file = export().mp4(1000)

        assertEquals(listOf(largeZip(1000), smallZip(1000)), zipCalls)
        assertEquals(folder.root.resolve("1000_ugoira600x600.zip"), encodeCalls.single().first)
        assertEquals(dir.resolve("1000.mp4"), file)
    }

    @Test fun other_failures_of_the_large_zip_are_thrown_on() = runTest {
        zipFailures[largeZip(1000)] = HttpStatusException(403)

        try {
            export().mp4(1000)
            fail("expected HttpStatusException")
        } catch (e: HttpStatusException) {
            assertEquals(403, e.code)
        }

        assertEquals(listOf(largeZip(1000)), zipCalls)
        assertTrue(encodeCalls.isEmpty())
    }

    @Test fun two_callers_share_one_export() = runTest {
        zipGate = CompletableDeferred()
        val export = export()
        val first = async { export.mp4(1000) }
        runCurrent()
        val second = async { export.mp4(1000) }
        runCurrent()
        zipGate!!.complete(Unit)

        assertSame(first.await(), second.await())
        assertEquals(listOf(1000L), metadataCalls)
        assertEquals(1, zipCalls.size)
        assertEquals(1, encodeCalls.size)
    }

    @Test fun cancelling_one_of_two_callers_keeps_the_export() = runTest {
        zipGate = CompletableDeferred()
        val export = export()
        val leaving = launch { export.mp4(1000) }
        val staying = async { export.mp4(1000) }
        runCurrent()
        leaving.cancel()
        runCurrent()
        zipGate!!.complete(Unit)

        assertEquals(dir.resolve("1000.mp4"), staying.await())
        assertTrue(staying.await().exists())
        assertEquals(1, zipCalls.size)
        assertEquals(1, encodeCalls.size)
    }

    @Test fun cancelling_the_only_caller_stops_it_and_leaves_no_file() = runTest {
        val encoding = CompletableDeferred<Unit>()
        encodeBody = { out, _ -> out.writeText("half"); encoding.complete(Unit); awaitCancellation() }
        val export = export()
        val caller = launch { export.mp4(1000) }
        encoding.await()

        caller.cancel()
        runCurrent()

        assertEquals(1, encodeSpans.size)
        assertFalse(dir.resolve("1000.mp4.part").exists())
        assertTrue(dir.listFiles().orEmpty().isEmpty())
        assertTrue(export.steps.value.isEmpty())
    }

    @Test fun an_existing_file_is_reused() = runTest {
        val export = export()
        val first = export.mp4(1000)
        metadataCalls.clear()
        zipCalls.clear()
        encodeCalls.clear()

        assertEquals(first, export.mp4(1000))

        assertTrue(metadataCalls.isEmpty())
        assertTrue(zipCalls.isEmpty())
        assertTrue(encodeCalls.isEmpty())
    }

    @Test fun a_half_written_file_from_a_killed_run_is_not_reused() = runTest {
        dir.mkdirs()
        dir.resolve("1000.mp4.part").writeText("half")

        val file = export().mp4(1000)

        assertEquals("mp4", file.readText())
        assertEquals(1, encodeCalls.size)
        assertEquals(listOf("1000.mp4"), dir.list()!!.toList())
    }

    @Test fun only_one_encode_runs_at_a_time() = runTest {
        val export = export()
        val first = async { export.mp4(1000) }
        val second = async { export.mp4(2000) }
        first.await()
        second.await()

        assertEquals(listOf(0L, 0L), zipStarts)
        assertEquals(listOf(ZIP_MS to ZIP_MS + ENCODE_MS, ZIP_MS + ENCODE_MS to ZIP_MS + 2 * ENCODE_MS), encodeSpans)
    }

    @Test fun steps_follow_the_export() = runTest {
        zipGate = CompletableDeferred()
        val converting = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        encodeBody = { out, report -> report(3, 10); converting.complete(Unit); finish.await(); out.writeText("mp4") }
        val export = export()
        val run = async { export.mp4(1000) }
        runCurrent()
        assertEquals(mapOf(1000L to ExportStep.Loading(null)), export.steps.value)

        transfers.value = mapOf(largeZip(1000) to Progress(40, 100))
        runCurrent()
        assertEquals(mapOf(1000L to ExportStep.Loading(Progress(40, 100))), export.steps.value)

        zipGate!!.complete(Unit)
        converting.await()
        assertEquals(mapOf(1000L to ExportStep.Converting(3, 10)), export.steps.value)

        finish.complete(Unit)
        run.await()
        assertTrue(export.steps.value.isEmpty())
    }

    @Test fun steps_end_after_a_failure() = runTest {
        zipFailures[largeZip(1000)] = IOException("reset")
        val export = export()

        try {
            export.mp4(1000)
            fail("expected IOException")
        } catch (e: IOException) {
            assertEquals("reset", e.message)
        }

        assertTrue(export.steps.value.isEmpty())
    }

    @Test fun a_failed_encode_is_thrown_and_leaves_no_file() = runTest {
        encodeBody = { out, _ -> out.writeText("half"); throw ConversionFailedException("This device can't encode this animation") }
        val export = export()

        try {
            export.mp4(1000)
            fail("expected ConversionFailedException")
        } catch (e: ConversionFailedException) {
            assertEquals("This device can't encode this animation", e.message)
        }

        assertFalse(dir.resolve("1000.mp4.part").exists())
        assertTrue(dir.listFiles().orEmpty().isEmpty())
        encodeBody = { out, _ -> out.writeText("mp4") }
        assertEquals("mp4", export.mp4(1000).readText())
        assertEquals(2, encodeCalls.size)
    }

    @Test fun sweep_removes_only_old_files() = runTest {
        val now = System.currentTimeMillis()
        dir.mkdirs()
        val old = dir.resolve("1000.mp4").apply { writeText("old"); setLastModified(now - 25 * HOUR_MS) }
        val oldPart = dir.resolve("3000.mp4.part").apply { writeText("old"); setLastModified(now - 25 * HOUR_MS) }
        val fresh = dir.resolve("2000.mp4").apply { writeText("fresh"); setLastModified(now - 23 * HOUR_MS) }

        export().sweep()

        assertFalse(old.exists())
        assertFalse(oldPart.exists())
        assertTrue(fresh.exists())
    }

    private companion object {
        const val ZIP_MS = 1_000L
        const val ENCODE_MS = 5_000L
        const val HOUR_MS = 60 * 60 * 1000L

        fun smallZip(workId: Long) = "https://i.pximg.net/img-zip-ugoira/img/2026/01/01/00/00/00/${workId}_ugoira600x600.zip"

        fun largeZip(workId: Long) = smallZip(workId).replace("600x600", "1920x1080")

        fun animationOf(workId: Long) = Animation(smallZip(workId), List(10) { AnimationFrame("%06d.jpg".format(it), 100) })
    }
}
