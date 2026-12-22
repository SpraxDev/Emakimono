package dev.sprax.emakimono.download

import dev.sprax.emakimono.animation.ConversionFailedException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import retrofit2.HttpException

class SaveFailedException(cause: IOException) : IOException(cause.message, cause)

fun reason(error: Throwable, page: Int, pageCount: Int): String {
    val single = pageCount == 1
    return when (error) {
        is ConversionFailedException -> error.message.orEmpty().ifEmpty { "Couldn't convert the animation" }
        is SaveFailedException -> if (single) "Couldn't save the file" else "Couldn't save image $page of $pageCount"
        is SocketTimeoutException -> if (single) "Download timed out" else "Image $page of $pageCount timed out"
        is UnknownHostException, is ConnectException -> "No connection"
        is HttpStatusException -> "Pixiv returned ${error.code}"
        is HttpException -> "Pixiv returned ${error.code()}"
        else -> if (single) "Download failed" else "Image $page of $pageCount failed"
    }
}
