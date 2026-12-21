package dev.sprax.emakimono.data.api

import java.util.concurrent.TimeUnit
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.Interceptor
import okhttp3.OkHttpClient

object HttpClients {
    private const val APP_API_HOST = "app-api.pixiv.net"

    fun base(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .build()

    fun browse(
        base: OkHttpClient,
        headers: PixivHeaders,
        auth: AuthInterceptor,
        referer: ImageReferer,
        gates: List<RateGate>,
    ): OkHttpClient = base.newBuilder()
        .addInterceptor(onlyForAppApi(headers))
        .addInterceptor(onlyForAppApi(auth))
        .apply { gates.forEach { addInterceptor(RateGateInterceptor(it)) } }
        .addInterceptor(referer)
        .build()

    fun download(base: OkHttpClient, referer: ImageReferer, gates: List<RateGate>): OkHttpClient = base.newBuilder()
        .connectionPool(ConnectionPool())
        .dispatcher(Dispatcher())
        .apply { gates.forEach { addInterceptor(RateGateInterceptor(it)) } }
        .addInterceptor(referer)
        .build()

    private fun onlyForAppApi(interceptor: Interceptor) = Interceptor { chain ->
        if (chain.request().url.host == APP_API_HOST) interceptor.intercept(chain) else chain.proceed(chain.request())
    }
}
