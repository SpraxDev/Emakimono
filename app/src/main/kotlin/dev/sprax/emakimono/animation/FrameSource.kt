package dev.sprax.emakimono.animation

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.Closeable
import java.io.IOException
import java.util.zip.ZipFile

class FrameSource(loaded: LoadedAnimation) : Closeable {
    private val zip = ZipFile(loaded.zip)
    private val entries = loaded.animation.frames.map { frame ->
        zip.getEntry(frame.file) ?: throw IOException("The animation has no frame ${frame.file}").also { zip.close() }
    }

    fun decode(index: Int, into: Bitmap?): Bitmap {
        val options = BitmapFactory.Options().apply {
            inMutable = true
            inBitmap = into
        }
        return try {
            decodeEntry(index, options)
        } catch (_: IllegalArgumentException) {
            options.inBitmap = null
            decodeEntry(index, options)
        }
    }

    private fun decodeEntry(index: Int, options: BitmapFactory.Options): Bitmap =
        zip.getInputStream(entries[index]).use { BitmapFactory.decodeStream(it, null, options) }
            ?: throw IOException("Couldn't decode frame $index")

    override fun close() = zip.close()
}
