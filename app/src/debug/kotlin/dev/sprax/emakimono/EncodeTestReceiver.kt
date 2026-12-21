package dev.sprax.emakimono

import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Log
import androidx.core.graphics.createBitmap
import androidx.core.graphics.get
import androidx.core.net.toUri
import dev.sprax.emakimono.animation.encodeMp4
import dev.sprax.emakimono.data.model.Animation
import dev.sprax.emakimono.data.model.AnimationFrame
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.math.abs

private const val TAG = "EncodeTest"
private const val TEST_DIR = "Pictures/Emakimono/test/"

// adb shell am broadcast -n dev.sprax.emakimono/.EncodeTestReceiver --es case <square|odd|small|hd|single|long|scaled|mixed|missing|cancel|save> | --es check <path|content uri> --es delays "60,1000,170" | --ez delete true
class EncodeTestReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val check = intent.getStringExtra("check")
                when {
                    intent.getBooleanExtra("delete", false) -> deleteSaved(context)
                    check != null -> readBack(context, check, parseDelays(intent.getStringExtra("delays").orEmpty()))
                    else -> runCase(context, intent.getStringExtra("case") ?: "square")
                }
            } catch (e: Exception) {
                Log.w(TAG, "failed: ${e.javaClass.simpleName} ${e.message}", e)
            } finally {
                pending.finish()
            }
        }
    }
}

private class TestCase(val sizes: List<Pair<Int, Int>>, val delays: List<Int>)

private fun testCase(name: String): TestCase = when (name) {
    "square" -> uniform(1000, 1000, 35, 80)
    "odd", "save" -> TestCase(List(7) { 549 to 309 }, listOf(60, 60, 1000, 170, 3000, 60, 4000))
    "small" -> uniform(320, 240, 10, 100)
    "hd" -> uniform(1920, 1080, 10, 100)
    "single" -> uniform(600, 600, 1, 2000)
    "long" -> uniform(600, 600, 150, 60)
    "scaled" -> uniform(2400, 1200, 5, 200)
    "mixed" -> TestCase(List(5) { if (it == 2) 500 to 400 else 600 to 600 }, List(5) { 200 })
    "missing" -> uniform(600, 600, 5, 100)
    "cancel" -> uniform(600, 600, 35, 80)
    else -> error("unknown case $name")
}

private fun uniform(width: Int, height: Int, count: Int, delay: Int) = TestCase(List(count) { width to height }, List(count) { delay })

private fun parseDelays(text: String) = text.split(',').filter { it.isNotBlank() }.map { it.trim().toInt() }

private suspend fun runCase(context: Context, name: String) {
    val case = testCase(name)
    val dir = File(context.cacheDir, "encode-test").apply { mkdirs() }
    val zip = File(dir, "$name.zip")
    val out = File(dir, "$name.mp4")
    try {
        writeZip(zip, case, skip = if (name == "missing") 3 else -1)
        val animation = Animation("https://i.pximg.net/x/1_ugoira600x600.zip", case.delays.mapIndexed { i, d -> AnimationFrame(frameName(i), d) })
        val started = SystemClock.elapsedRealtime()
        val error = encode(zip, animation, out, cancelAfter = if (name == "cancel") 5 else -1)
        val tookMs = SystemClock.elapsedRealtime() - started
        Log.i(TAG, "CASE $name frames=${case.delays.size} in=${case.sizes[0].first}x${case.sizes[0].second} tookMs=$tookMs error=$error outExists=${out.exists()}")
        if (error != null) return
        readBack(context, out.path, case.delays)
        logColourError(zip, out, case)
        if (name == "save") save(context, out)
    } finally {
        zip.delete()
        out.delete()
        dir.delete()
    }
}

private suspend fun encode(zip: File, animation: Animation, out: File, cancelAfter: Int): String? = try {
    var done = 0
    coroutineScope {
        launch {
            encodeMp4(zip, animation, out) { frames, _ ->
                done = frames
                if (frames == cancelAfter) cancel()
            }
        }.join()
    }
    if (done < animation.frames.size) "cancelled after $done frames" else null
} catch (e: Exception) {
    "${e.javaClass.simpleName}: ${e.message}"
}

private fun frameName(i: Int) = "%06d.jpg".format(i)

private val patches = listOf(
    Color.rgb(255, 0, 0), Color.rgb(0, 255, 0), Color.rgb(0, 0, 255),
    Color.rgb(255, 255, 255), Color.rgb(128, 128, 128), Color.rgb(230, 180, 150),
)

private fun writeZip(zip: File, case: TestCase, skip: Int) {
    ZipOutputStream(zip.outputStream().buffered()).use { stream ->
        case.sizes.forEachIndexed { i, (width, height) ->
            if (i == skip) return@forEachIndexed
            val bytes = jpeg(drawFrame(width, height, i))
            val entry = ZipEntry(frameName(i)).apply {
                method = ZipEntry.STORED
                size = bytes.size.toLong()
                compressedSize = bytes.size.toLong()
                crc = CRC32().apply { update(bytes) }.value
            }
            stream.putNextEntry(entry)
            stream.write(bytes)
            stream.closeEntry()
        }
    }
}

private fun jpeg(bitmap: Bitmap): ByteArray {
    val bytes = ByteArrayOutputStream()
    bitmap.compress(Bitmap.CompressFormat.JPEG, 90, bytes)
    bitmap.recycle()
    return bytes.toByteArray()
}

private fun drawFrame(width: Int, height: Int, index: Int): Bitmap {
    val bitmap = createBitmap(width, height)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    canvas.drawColor(Color.rgb(20, 30, 80))
    val patchWidth = width / patches.size.toFloat()
    patches.forEachIndexed { k, colour ->
        paint.color = colour
        canvas.drawRect(k * patchWidth, 0f, (k + 1) * patchWidth, height / 3f, paint)
    }
    paint.color = Color.WHITE
    paint.textSize = height / 2.5f
    paint.textAlign = Paint.Align.CENTER
    canvas.drawText("$index", width / 2f, height * 0.85f, paint)
    return bitmap
}

private fun readBack(context: Context, source: String, delays: List<Int>) {
    val times = sampleTimes(context, source)
    val expected = delays.runningFold(0L) { start, delay -> start + delay * 1000L }
    val totalUs = expected.last()
    val starts = expected.dropLast(1)
    val timesMatch = times.take(starts.size) == starts
    val repeats = times.drop(starts.size)
    val retriever = MediaMetadataRetriever()
    try {
        if (source.startsWith("content://")) retriever.setDataSource(context, source.toUri()) else retriever.setDataSource(source)
        val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLong()
        val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
        val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
        val durationMatches = durationMs != null && abs(durationMs * 1000 - totalUs) <= 1000
        Log.i(TAG, "READBACK $source size=${width}x$height bytes=${byteCount(context, source)} samples=${times.size} timesMatch=$timesMatch repeatMs=${repeats.map { it / 1000.0 }} durationMs=$durationMs expectedMs=${totalUs / 1000} durationMatches=$durationMatches")
        Log.i(TAG, "  timesMs=${summarise(times.map { it / 1000 })}")
        if (!timesMatch) Log.i(TAG, "  expectedMs=${summarise(starts.map { it / 1000 })}")
    } finally {
        retriever.release()
    }
}

private fun sampleTimes(context: Context, source: String): List<Long> {
    val extractor = MediaExtractor()
    try {
        if (source.startsWith("content://")) extractor.setDataSource(context, source.toUri(), null) else extractor.setDataSource(source)
        val track = (0 until extractor.trackCount).first { extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("video/") }
        extractor.selectTrack(track)
        val times = mutableListOf<Long>()
        while (extractor.sampleTime >= 0) {
            times += extractor.sampleTime
            extractor.advance()
        }
        return times
    } finally {
        extractor.release()
    }
}

private fun summarise(values: List<Long>) =
    if (values.size <= 40) values.toString() else "${values.take(20)} … ${values.takeLast(5)}"

private fun byteCount(context: Context, source: String) =
    if (source.startsWith("content://")) context.contentResolver.openAssetFileDescriptor(source.toUri(), "r")?.use { it.length } else File(source).length()

private fun logColourError(zip: File, out: File, case: TestCase) {
    val frame = minOf(2, case.delays.lastIndex)
    val atUs = case.delays.take(frame).sum() * 1000L + case.delays[frame] * 500L
    val original = ZipFile(zip).use { file -> file.getInputStream(file.getEntry(frameName(frame))).use { BitmapFactory.decodeStream(it)!! } }
    val retriever = MediaMetadataRetriever()
    val decoded = try {
        retriever.setDataSource(out.path)
        retriever.getFrameAtTime(atUs, MediaMetadataRetriever.OPTION_CLOSEST)!!
    } finally {
        retriever.release()
    }
    val errors = patches.indices.map { k -> channelError(patchAverage(original, k), patchAverage(decoded, k)) }
    Log.i(TAG, "COLOUR frame=$frame decoded=${decoded.width}x${decoded.height} ${decoded.config} maxError=${errors.max()} perPatch=$errors")
}

private fun patchAverage(bitmap: Bitmap, patch: Int): IntArray {
    val patchWidth = bitmap.width / patches.size
    val left = patch * patchWidth + patchWidth / 4
    val top = bitmap.height / 9
    val sums = IntArray(3)
    var count = 0
    for (y in top until top + bitmap.height / 9) {
        for (x in left until left + patchWidth / 2) {
            val p = bitmap[x, y]
            sums[0] += Color.red(p)
            sums[1] += Color.green(p)
            sums[2] += Color.blue(p)
            count++
        }
    }
    return IntArray(3) { sums[it] / count }
}

private fun channelError(a: IntArray, b: IntArray) = (0..2).maxOf { abs(a[it] - b[it]) }

private fun save(context: Context, out: File) {
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.Video.Media.DISPLAY_NAME, "encode_test_${System.currentTimeMillis()}.mp4")
        put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
        put(MediaStore.Video.Media.RELATIVE_PATH, TEST_DIR)
        put(MediaStore.Video.Media.IS_PENDING, 1)
    }
    val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)!!
    resolver.openOutputStream(uri)!!.use { stream -> out.inputStream().use { it.copyTo(stream) } }
    resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
    Log.i(TAG, "SAVED $uri")
}

private fun deleteSaved(context: Context) {
    val deleted = context.contentResolver.delete(
        MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
        "${MediaStore.Video.Media.RELATIVE_PATH} = ? AND ${MediaStore.Video.Media.DISPLAY_NAME} LIKE 'encode_test_%'",
        arrayOf(TEST_DIR),
    )
    Log.i(TAG, "DELETED $deleted")
}
