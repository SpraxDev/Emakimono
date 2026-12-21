package dev.sprax.emakimono.animation

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import androidx.core.graphics.createBitmap
import dev.sprax.emakimono.data.model.Animation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipException
import java.util.zip.ZipFile

open class ConversionFailedException(message: String, cause: Throwable? = null) : IOException(message, cause)

class OriginalSizeRefusedException(cause: Throwable) : ConversionFailedException("This device can't encode the original size", cause)

class DamagedFrameException(val file: String?, cause: Throwable?) : ConversionFailedException("The animation's files are damaged", cause)

private const val MIME = MediaFormat.MIMETYPE_VIDEO_AVC
private const val TIMEOUT_US = 10_000L
private const val STALL_NS = 10_000_000_000L

suspend fun encodeMp4(
    zip: File,
    animation: Animation,
    out: File,
    onProgress: (done: Int, total: Int) -> Unit,
) = withContext(Dispatchers.Default) {
    try {
        openZip(zip).use { encode(FrameDecoder(zipEntries(it)), animation, out, onProgress, originalSize = false) }
    } catch (e: Throwable) {
        out.delete()
        throw when (e) {
            is CancellationException, is ConversionFailedException -> e
            is OutOfMemoryError -> ConversionFailedException("Not enough memory to convert this animation", e)
            !is Exception -> e
            else -> ConversionFailedException("The animation couldn't be converted", e)
        }
    }
}

suspend fun encodeOriginalMp4(
    frames: List<File>,
    animation: Animation,
    out: File,
    onProgress: (done: Int, total: Int) -> Unit,
) = withContext(Dispatchers.Default) {
    val onDisk = animation.copy(frames = animation.frames.zip(frames) { frame, file -> frame.copy(file = file.path) })
    try {
        encode(FrameDecoder { path -> File(path).takeIf { it.isFile }?.inputStream() }, onDisk, out, onProgress, originalSize = true)
    } catch (e: Throwable) {
        out.delete()
        throw originalSizeFailure(e)
    }
}

private fun zipEntries(zip: ZipFile): (String) -> InputStream? = { name -> zip.getEntry(name)?.let(zip::getInputStream) }

private fun openZip(zip: File): ZipFile =
    try {
        ZipFile(zip)
    } catch (e: ZipException) {
        throw damaged(cause = e)
    }

private fun damaged(file: String? = null, cause: Throwable? = null): ConversionFailedException = DamagedFrameException(file, cause)

private fun stalled() = ConversionFailedException("The video encoder stopped responding")

private suspend fun encode(decoder: FrameDecoder, animation: Animation, out: File, onProgress: (Int, Int) -> Unit, originalSize: Boolean) {
    try {
        if (animation.frames.isEmpty()) throw damaged()
        encodeDecoded(decoder, animation, out, onProgress, originalSize)
    } finally {
        decoder.recycle()
    }
}

private suspend fun encodeDecoded(decoder: FrameDecoder, animation: Animation, out: File, onProgress: (Int, Int) -> Unit, originalSize: Boolean) {
    val first = decoder.decode(animation.frames[0].file)
    val codec = MediaCodec.createByCodecName(if (originalSize) originalSizeEncoderName(first.width, first.height) else encoderName())
    var muxing: Muxing? = null
    var frames: FrameConverter? = null
    try {
        val shape = if (originalSize) originalShape(codec, first.width, first.height, animation) else fittingShape(codec, first.width, first.height, animation)
        codec.configure(videoFormat(shape), null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        codec.start()
        muxing = Muxing(codec, out, animation.totalMs * 1000)
        frames = FrameConverter(decoder, first, shape)
        queueFrames(codec, muxing, frames, animation, onProgress)
        muxing.finish()
    } finally {
        stopQuietly(codec)
        codec.release()
        muxing?.release()
        frames?.recycle()
    }
}

private fun stopQuietly(codec: MediaCodec) {
    try {
        codec.stop()
    } catch (_: IllegalStateException) {
    }
}

private fun encoderName(): String {
    val codecs = MediaCodecList(MediaCodecList.REGULAR_CODECS)
    // a size every AVC encoder takes; the real size is fitted to the chosen encoder afterwards
    return softwareEncoder(codecs)?.name ?: codecs.findEncoderForFormat(probe(320, 240)) ?: throw cannotEncode()
}

private fun originalSizeEncoderName(width: Int, height: Int): String {
    val codecs = MediaCodecList(MediaCodecList.REGULAR_CODECS)
    val evenWidth = width and 1.inv()
    val evenHeight = height and 1.inv()
    val software = softwareEncoder(codecs)
        ?.takeIf { it.getCapabilitiesForType(MIME).videoCapabilities?.isSizeSupported(evenWidth, evenHeight) == true }
    return software?.name ?: codecs.findEncoderForFormat(probe(evenWidth, evenHeight)) ?: throw cannotEncode()
}

private fun softwareEncoder(codecs: MediaCodecList): MediaCodecInfo? = codecs.codecInfos.firstOrNull { info ->
    info.isEncoder && info.isSoftwareOnly && !info.isVendor && info.supportedTypes.any { it.equals(MIME, true) }
}

private fun probe(width: Int, height: Int) = MediaFormat.createVideoFormat(MIME, width, height).apply {
    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
}

private fun cannotEncode() = ConversionFailedException("This device can't encode this animation")

private fun fittingShape(codec: MediaCodec, frameWidth: Int, frameHeight: Int, animation: Animation): VideoShape {
    val capabilities = codec.codecInfo.getCapabilitiesForType(MIME).videoCapabilities ?: throw cannotEncode()
    val bitRates = capabilities.bitrateRange.let { it.lower..it.upper }
    val alignment = maxOf(capabilities.widthAlignment, capabilities.heightAlignment)
    var maxWidth = capabilities.supportedWidths.upper
    var maxHeight = capabilities.supportedHeights.upper
    repeat(10) {
        val shape = videoShape(frameWidth, frameHeight, animation.frames.size, animation.totalMs, maxWidth, maxHeight, bitRates, alignment)
        if (capabilities.isSizeSupported(shape.width, shape.height)) return shape
        maxWidth = shape.width * 9 / 10
        maxHeight = shape.height * 9 / 10
    }
    throw cannotEncode()
}

private fun originalShape(codec: MediaCodec, frameWidth: Int, frameHeight: Int, animation: Animation): VideoShape {
    val capabilities = codec.codecInfo.getCapabilitiesForType(MIME).videoCapabilities ?: throw cannotEncode()
    val bitRates = capabilities.bitrateRange.let { it.lower..it.upper }
    val alignment = maxOf(capabilities.widthAlignment, capabilities.heightAlignment)
    val shape = videoShape(frameWidth, frameHeight, animation.frames.size, animation.totalMs, frameWidth, frameHeight, bitRates, alignment)
    if (!capabilities.isSizeSupported(shape.width, shape.height)) throw cannotEncode()
    return shape
}

private fun videoFormat(shape: VideoShape) = MediaFormat.createVideoFormat(MIME, shape.width, shape.height).apply {
    setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)
    setInteger(MediaFormat.KEY_FRAME_RATE, shape.frameRate)
    setInteger(MediaFormat.KEY_BIT_RATE, shape.bitRate)
    setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
    setInteger(MediaFormat.KEY_MAX_B_FRAMES, 0)
    setInteger(MediaFormat.KEY_COLOR_STANDARD, MediaFormat.COLOR_STANDARD_BT709)
    setInteger(MediaFormat.KEY_COLOR_RANGE, MediaFormat.COLOR_RANGE_LIMITED)
    setInteger(MediaFormat.KEY_COLOR_TRANSFER, MediaFormat.COLOR_TRANSFER_SDR_VIDEO)
}

private suspend fun queueFrames(
    codec: MediaCodec,
    muxing: Muxing,
    frames: FrameConverter,
    animation: Animation,
    onProgress: (Int, Int) -> Unit,
) {
    val starts = animation.startsUs()
    val count = animation.frames.size
    for (i in 0 until count) {
        frames.convert(animation.frames[i].file)
        queueFrame(codec, muxing, frames, starts[i])
        onProgress(i + 1, count)
    }
    queueFrame(codec, muxing, frames, lastFrameRepeatUs(starts.last(), animation.totalMs * 1000))
    val index = nextInputBuffer(codec, muxing)
    codec.queueInputBuffer(index, 0, 0, animation.totalMs * 1000, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
}

// players stop once the last sample is shown; the repeat keeps the last frame up for its whole delay
private fun lastFrameRepeatUs(lastStartUs: Long, totalUs: Long): Long {
    val middle = (lastStartUs + totalUs) / 2
    return if (Build.VERSION.SDK_INT >= 30) maxOf(totalUs - 1000, middle) else middle
}

private suspend fun queueFrame(codec: MediaCodec, muxing: Muxing, frames: FrameConverter, timeUs: Long) {
    val index = nextInputBuffer(codec, muxing)
    val size = codec.getInputBuffer(index)!!.capacity()
    writeImage(codec.getInputImage(index)!!, frames)
    codec.queueInputBuffer(index, 0, size, timeUs, 0)
    muxing.drain(0)
}

private suspend fun nextInputBuffer(codec: MediaCodec, muxing: Muxing): Int {
    var lastProgress = System.nanoTime()
    while (true) {
        currentCoroutineContext().ensureActive()
        val index = codec.dequeueInputBuffer(TIMEOUT_US)
        if (index >= 0) return index
        if (muxing.drain(0)) lastProgress = System.nanoTime()
        if (System.nanoTime() - lastProgress > STALL_NS) throw stalled()
    }
}

private fun writeImage(image: Image, frames: FrameConverter) {
    val (y, u, v) = image.planes
    writePlane(y, frames.y, frames.width, frames.height)
    writePlane(u, frames.u, frames.width / 2, frames.height / 2)
    writePlane(v, frames.v, frames.width / 2, frames.height / 2)
}

private fun writePlane(plane: Image.Plane, samples: ByteArray, width: Int, height: Int) {
    val buffer = plane.buffer
    for (row in 0 until height) {
        val offset = row * plane.rowStride
        if (plane.pixelStride == 1) {
            buffer.position(offset)
            buffer.put(samples, row * width, width)
        } else {
            for (x in 0 until width) buffer.put(offset + x * plane.pixelStride, samples[row * width + x])
        }
    }
}

private class FrameDecoder(private val open: (String) -> InputStream?) {
    private val options = BitmapFactory.Options().apply {
        inMutable = true
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }

    fun decode(file: String): Bitmap {
        val bitmap = try {
            decodeStream(file)
        } catch (_: IllegalArgumentException) {
            options.inBitmap?.recycle()
            options.inBitmap = null
            decodeStream(file)
        }
        return (bitmap ?: throw damaged(file)).also { options.inBitmap = it }
    }

    private fun decodeStream(file: String): Bitmap? =
        (open(file) ?: throw damaged(file)).use { BitmapFactory.decodeStream(it, null, options) }

    fun recycle() {
        options.inBitmap?.recycle()
    }
}

private class FrameConverter(private val decoder: FrameDecoder, first: Bitmap, shape: VideoShape) {
    val width = shape.width
    val height = shape.height
    val y = ByteArray(width * height)
    val u = ByteArray(width * height / 4)
    val v = ByteArray(width * height / 4)
    private val argb = IntArray(width * height)
    private val sourceWidth = first.width
    private val sourceHeight = first.height
    private val onlyCropped = width == sourceWidth and 1.inv() && height == sourceHeight and 1.inv()
    private var target: Bitmap? = null
    private var canvas: Canvas? = null
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val targetRect = Rect(0, 0, width, height)
    private var pending: Bitmap? = first

    fun convert(file: String) {
        val frame = pending ?: decoder.decode(file)
        pending = null
        val source = if (onlyCropped && frame.width == sourceWidth && frame.height == sourceHeight) frame else scaled(frame)
        source.getPixels(argb, 0, width, 0, 0, width, height)
        argbToYuv420(argb, width, height, y, u, v)
    }

    private fun scaled(frame: Bitmap): Bitmap {
        val bitmap = target ?: createBitmap(width, height).also {
            target = it
            canvas = Canvas(it)
        }
        canvas!!.drawBitmap(frame, null, targetRect, paint)
        return bitmap
    }

    fun recycle() {
        target?.recycle()
    }
}

private class Muxing(private val codec: MediaCodec, out: File, private val totalUs: Long) {
    private val muxer = MediaMuxer(out.path, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
    private val info = MediaCodec.BufferInfo()
    private var track = -1
    private var ended = false

    fun drain(timeoutUs: Long): Boolean {
        var progressed = false
        while (!ended) {
            val index = codec.dequeueOutputBuffer(info, timeoutUs)
            when {
                index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> startTrack()
                index >= 0 -> writeSample(index)
                index == MediaCodec.INFO_TRY_AGAIN_LATER -> return progressed
            }
            progressed = true
        }
        return progressed
    }

    suspend fun finish() {
        var lastProgress = System.nanoTime()
        while (!ended) {
            currentCoroutineContext().ensureActive()
            if (drain(TIMEOUT_US)) lastProgress = System.nanoTime()
            if (System.nanoTime() - lastProgress > STALL_NS) throw stalled()
        }
        muxer.stop()
    }

    // release() stops a started muxer first; when that stop throws, only a second call frees the native muxer
    fun release() {
        if (!releasedQuietly()) releasedQuietly()
    }

    private fun releasedQuietly(): Boolean =
        try {
            muxer.release()
            true
        } catch (_: IllegalStateException) {
            false
        }

    private fun startTrack() {
        track = muxer.addTrack(codec.outputFormat)
        muxer.start()
    }

    private fun writeSample(index: Int) {
        val buffer = codec.getOutputBuffer(index)!!
        val endOfStream = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
        val isConfig = info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0
        if (!isConfig && info.size > 0) {
            info.flags = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM.inv()
            muxer.writeSampleData(track, buffer, info)
        }
        // the muxer takes the last frame's duration only from an empty end-of-stream sample (API 30+)
        if (endOfStream) {
            info.set(0, 0, totalUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
            muxer.writeSampleData(track, buffer, info)
        }
        codec.releaseOutputBuffer(index, false)
        ended = endOfStream
    }
}
