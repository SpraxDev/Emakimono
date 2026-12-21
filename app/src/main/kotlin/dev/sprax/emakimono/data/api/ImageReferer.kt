package dev.sprax.emakimono.data.api

import okhttp3.Interceptor
import okhttp3.Response

class ImageReferer : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (request.url.host != "i.pximg.net") return chain.proceed(request)
        return chain.proceed(request.newBuilder().header("Referer", "https://app-api.pixiv.net/").build())
    }
}
