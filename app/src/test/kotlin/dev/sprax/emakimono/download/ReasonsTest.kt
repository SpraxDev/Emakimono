package dev.sprax.emakimono.download

import dev.sprax.emakimono.animation.ConversionFailedException
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

class ReasonsTest {
    @Test
    fun a_timeout_names_the_page() =
        assertEquals("Image 5 of 12 timed out", reason(SocketTimeoutException(), 5, 12))

    @Test
    fun a_timeout_of_a_single_page_job() =
        assertEquals("Download timed out", reason(SocketTimeoutException(), 1, 1))

    @Test
    fun an_unknown_host_is_no_connection() =
        assertEquals("No connection", reason(UnknownHostException("i.pximg.net"), 5, 12))

    @Test
    fun a_refused_connection_is_no_connection() =
        assertEquals("No connection", reason(ConnectException(), 1, 1))

    @Test
    fun an_http_status_names_the_code() =
        assertEquals("Pixiv returned 404", reason(HttpStatusException(404), 5, 12))

    @Test
    fun an_api_status_names_the_code() =
        assertEquals("Pixiv returned 404", reason(HttpException(Response.error<Unit>(404, "".toResponseBody())), 1, 1))

    @Test
    fun a_failed_save_names_the_page() =
        assertEquals("Couldn't save image 5 of 12", reason(SaveFailedException(IOException("disk full")), 5, 12))

    @Test
    fun a_failed_save_of_a_single_page_job() =
        assertEquals("Couldn't save the file", reason(SaveFailedException(IOException("disk full")), 1, 1))

    @Test
    fun anything_else_names_the_page() =
        assertEquals("Image 5 of 12 failed", reason(IllegalStateException("odd"), 5, 12))

    @Test
    fun anything_else_of_a_single_page_job() =
        assertEquals("Download failed", reason(IOException("reset"), 1, 1))

    @Test
    fun a_failed_conversion_reads_as_its_message() {
        assertEquals("This device can't encode this animation", reason(ConversionFailedException("This device can't encode this animation"), 1, 1))
        assertEquals("Couldn't convert the animation", reason(ConversionFailedException(""), 1, 1))
    }
}
