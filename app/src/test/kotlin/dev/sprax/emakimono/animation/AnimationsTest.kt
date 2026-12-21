package dev.sprax.emakimono.animation

import dev.sprax.emakimono.data.api.RateGate
import dev.sprax.emakimono.data.model.Animation
import dev.sprax.emakimono.data.model.AnimationFrame
import dev.sprax.emakimono.download.Progress
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.fail
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AnimationsTest {
    private val metadataCalls = mutableListOf<Long>()
    private val zipCalls = mutableListOf<String>()
    private val transfers = MutableStateFlow<Map<String, Progress>>(emptyMap())
    private var metadataFailure: Exception? = null
    private var zipGate: CompletableDeferred<Unit>? = null
    private val zip = File("frames.zip")

    private val animations = Animations(
        animation = { workId ->
            metadataCalls += workId
            metadataFailure?.let { throw it }
            animationOf(workId)
        },
        fetchZip = { url ->
            zipCalls += url
            zipGate?.await()
            zip
        },
        transfers = transfers,
        gates = emptyList(),
    )

    @Test
    fun loads_metadata_once_and_the_small_zip() = runTest {
        val first = animations.load(1000)
        val second = animations.load(1000)

        assertEquals(listOf(1000L), metadataCalls)
        assertEquals(List(2) { smallZip(1000) }, zipCalls)
        assertSame(zip, first.zip)
        assertEquals(animationOf(1000), second.animation)
    }

    @Test
    fun a_failed_load_is_thrown_and_can_be_retried() = runTest {
        metadataFailure = IOException("offline")
        try {
            animations.load(1000)
            fail("expected the failure to be thrown")
        } catch (e: IOException) {
            assertEquals("offline", e.message)
        }

        metadataFailure = null
        val loaded = animations.load(1000)

        assertEquals(listOf(1000L, 1000L), metadataCalls)
        assertEquals(animationOf(1000), loaded.animation)
    }

    @Test
    fun progress_follows_the_zip_transfer() = runTest {
        zipGate = CompletableDeferred()
        val seen = mutableListOf<Progress?>()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { animations.progress(1000).toList(seen) }
        val load = async { animations.load(1000) }
        runCurrent()

        transfers.value = mapOf(smallZip(1000) to Progress(40, 100), smallZip(2000) to Progress(1, 2))
        runCurrent()
        transfers.value = mapOf(smallZip(1000) to Progress(80, 100))
        runCurrent()
        transfers.value = emptyMap()
        zipGate!!.complete(Unit)
        load.await()
        runCurrent()

        assertEquals(listOf(null, Progress(40, 100), Progress(80, 100), null), seen)
    }

    private class PixivBehindGate(val gate: RateGate) {
        var requests = 0
        var limitNext = false

        fun request(): Animation {
            val probe = gate.admit()
            requests++
            if (limitNext) {
                limitNext = false
                gate.onLimitedResponse(probe, 30, "GET animation")
                throw IOException("HTTP 429")
            }
            gate.onUnlimitedResponse(probe)
            return Animation("https://i.example.test/1000.zip", listOf(AnimationFrame("000000.jpg", 60)))
        }
    }

    private fun TestScope.pixivBehindGate(): Pair<PixivBehindGate, Animations> {
        val pixiv = PixivBehindGate(RateGate("app-api.example.test", { testScheduler.currentTime }, {}))
        return pixiv to Animations({ pixiv.request() }, { zip }, transfers, listOf(pixiv.gate))
    }

    @Test
    fun a_load_refused_by_the_rate_limit_starts_again_once_when_the_gate_opens() = runTest {
        val (pixiv, animations) = pixivBehindGate()
        pixiv.gate.onRateLimited(30, "test")
        val events = mutableListOf<String>()

        val load = async { animations.loadWhenAllowed(1000, { events += "limited" }, { events += "retrying" }) }
        advanceTimeBy(29_000)
        assertEquals(0, pixiv.requests)
        assertEquals(listOf("limited"), events)

        advanceTimeBy(2_000)
        assertSame(zip, load.await().zip)
        assertEquals(1, pixiv.requests)
        assertEquals(listOf("limited", "retrying"), events)
    }

    @Test
    fun limited_again_it_waits_for_the_next_opening() = runTest {
        val (pixiv, animations) = pixivBehindGate()
        pixiv.limitNext = true
        val events = mutableListOf<String>()

        val load = async { animations.loadWhenAllowed(1000, { events += "limited" }, { events += "retrying" }) }
        runCurrent()
        assertEquals(1, pixiv.requests)
        assertEquals(listOf("limited"), events)
        advanceTimeBy(29_000)
        assertEquals(1, pixiv.requests)

        advanceTimeBy(2_000)
        load.await()
        assertEquals(2, pixiv.requests)
        assertEquals(listOf("limited", "retrying"), events)
    }

    @Test
    fun another_failure_is_thrown_without_waiting() = runTest {
        val gate = RateGate("app-api.example.test", { testScheduler.currentTime }, {})
        val animations = Animations({ throw IOException("offline") }, { zip }, transfers, listOf(gate))
        var limited = 0

        try {
            animations.loadWhenAllowed(1000, { limited++ }, { limited++ })
            fail("expected the failure to be thrown")
        } catch (e: IOException) {
            assertEquals("offline", e.message)
        }
        assertEquals(0, limited)
    }

    private fun smallZip(workId: Long) = "https://i.example.test/img-zip-ugoira/img/${workId}_ugoira600x600.zip"

    private fun animationOf(workId: Long) =
        Animation(smallZip(workId), listOf(AnimationFrame("000000.jpg", 60), AnimationFrame("000001.jpg", 1000)))
}
