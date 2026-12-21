package dev.sprax.emakimono.ui.common

import dev.sprax.emakimono.data.api.ApiError
import org.junit.Assert.assertEquals
import org.junit.Test

class ErrorMessagesTest {
    @Test fun every_error_has_its_exact_copy() {
        assertEquals("No connection", ApiError.NoConnection.message())
        assertEquals("Pixiv took too long to answer", ApiError.Timeout.message())
        assertEquals("Pixiv is limiting requests", ApiError.RateLimited(30).message())
        assertEquals("Pixiv is limiting requests", ApiError.RateLimited(null).message())
        assertEquals("Pixiv no longer has this", ApiError.NotFound.message())
        assertEquals("Pixiv returned an error (503)", ApiError.Server(503).message())
        assertEquals("Something went wrong", ApiError.Unexpected.message())
    }
}
