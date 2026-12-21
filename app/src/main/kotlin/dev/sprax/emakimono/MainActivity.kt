package dev.sprax.emakimono

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import dev.sprax.emakimono.ui.RootScreen
import dev.sprax.emakimono.ui.theme.EmakimonoTheme

class MainActivity : ComponentActivity() {
    private val container get() = (application as EmakimonoApp).container

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            takeOpenDownloadsRequest(intent)
            takeLink(intent)
        }
        val darkBars = SystemBarStyle.dark(Color.Transparent.toArgb())
        enableEdgeToEdge(statusBarStyle = darkBars, navigationBarStyle = darkBars)
        setContent {
            EmakimonoTheme {
                Surface(Modifier.fillMaxSize()) {
                    RootScreen(container)
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        container.downloads.resumeIfUnfinished()
        container.updates.checkIfDue()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        takeOpenDownloadsRequest(intent)
        takeLink(intent)
    }

    private fun takeLink(intent: Intent) {
        if (intent.action != Intent.ACTION_VIEW || launchedFromRecents(intent)) return
        val link = intent.dataString?.let(::pixivLink)
        if (link != null) container.pendingLink.offer(link) else container.messages.show("This Pixiv link isn't supported")
    }

    // Recents relaunches a task with the intent that started it, so the link that first opened the app would open again.
    private fun launchedFromRecents(intent: Intent) = intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0

    private fun takeOpenDownloadsRequest(intent: Intent) {
        if (intent.getBooleanExtra(EXTRA_OPEN_DOWNLOADS, false)) container.openDownloadsRequests.request()
    }

    companion object {
        const val EXTRA_OPEN_DOWNLOADS = "open_downloads"
    }
}
