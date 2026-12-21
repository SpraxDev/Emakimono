package dev.sprax.emakimono.auth

import android.webkit.CookieManager
import android.webkit.WebStorage

fun clearLoginWebData() {
    CookieManager.getInstance().run { removeAllCookies { flush() } }
    WebStorage.getInstance().deleteAllData()
}
