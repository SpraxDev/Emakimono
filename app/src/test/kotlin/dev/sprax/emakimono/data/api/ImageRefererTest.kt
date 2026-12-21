package dev.sprax.emakimono.data.api

import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ImageRefererTest {
    private var seen: Request? = null

    private val recorder = Interceptor { chain ->
        seen = chain.request()
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
            .body("".toResponseBody()).build()
    }

    private val client = OkHttpClient.Builder().addInterceptor(ImageReferer()).addInterceptor(recorder).build()

    private fun get(url: String) = client.newCall(Request.Builder().url(url).build()).execute().close()

    @Test fun adds_referer_for_pximg() {
        get("https://i.pximg.net/img-master/img/1_p0_master1200.jpg")
        assertEquals("https://app-api.pixiv.net/", seen!!.header("Referer"))
    }

    @Test fun leaves_other_hosts_alone() {
        get("https://app-api.pixiv.net/v1/illust/recommended")
        assertNull(seen!!.header("Referer"))
    }
}
