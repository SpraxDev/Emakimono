package dev.sprax.emakimono.ui.common

import coil3.Extras
import coil3.ImageLoader
import coil3.Uri
import coil3.fetch.Fetcher
import coil3.getExtra
import coil3.request.Options
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

val WaitsWhenUncached = Extras.Key(default = false)

suspend fun waitBeforeNetwork(waits: Boolean, cached: suspend () -> Boolean) {
    if (waits && !cached()) delay(CALM_MILLIS)
}

class CalmFetcherFactory(private val network: Fetcher.Factory<Uri>) : Fetcher.Factory<Uri> {
    override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
        val fetcher = network.create(data, options, imageLoader) ?: return null
        return Fetcher {
            waitBeforeNetwork(options.getExtra(WaitsWhenUncached)) {
                imageLoader.isOnDisk(options.diskCacheKey ?: data.toString())
            }
            fetcher.fetch()
        }
    }
}

private suspend fun ImageLoader.isOnDisk(key: String): Boolean = withContext(Dispatchers.IO) {
    diskCache?.openSnapshot(key)?.use { true } ?: false
}
