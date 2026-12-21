package dev.sprax.emakimono.ui.login

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.sprax.emakimono.ui.theme.EmakimonoColors

@Composable
fun LoginScreen(viewModel: LoginViewModel) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    when (val current = state) {
        LoginUiState.Intro -> Intro(null, viewModel::start)
        is LoginUiState.Failed -> Intro(current.message, viewModel::start)
        is LoginUiState.Web -> LoginWebPage(current.url, viewModel)
        LoginUiState.Exchanging -> Exchanging()
    }
}

@Composable
private fun Intro(error: String?, onLogin: () -> Unit) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(32.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Emakimono", style = MaterialTheme.typography.displaySmall)
        Spacer(Modifier.height(16.dp))
        Text(
            "An unofficial app for Pixiv. It is not made or endorsed by Pixiv. " +
                "You log in on Pixiv's own page; this app never sees your password.",
            style = MaterialTheme.typography.bodyLarge,
            color = EmakimonoColors.Dim,
        )
        Spacer(Modifier.height(32.dp))
        if (error != null) {
            Text(error, style = MaterialTheme.typography.bodyLarge, color = EmakimonoColors.Fault)
            Spacer(Modifier.height(12.dp))
        }
        Button(onClick = onLogin) { Text("Log in with Pixiv") }
    }
}

@Composable
private fun LoginWebPage(url: String, viewModel: LoginViewModel) {
    var webView by remember { mutableStateOf<WebView?>(null) }
    BackHandler {
        val view = webView
        if (view != null && view.canGoBack()) view.goBack() else viewModel.cancel()
    }
    AndroidView(
        factory = { context -> loginWebView(context, viewModel).also { it.loadUrl(url); webView = it } },
        onRelease = { it.destroy() },
        modifier = Modifier.fillMaxSize().safeDrawingPadding(),
    )
}

@SuppressLint("SetJavaScriptEnabled")
private fun loginWebView(context: Context, viewModel: LoginViewModel) = WebView(context).apply {
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
            viewModel.onNavigation(request.url.toString())

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame && !viewModel.onNavigation(request.url.toString())) viewModel.onPageError()
        }
    }
}

@Composable
private fun Exchanging() {
    Column(
        Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CircularProgressIndicator()
        Spacer(Modifier.height(16.dp))
        Text("Logging in", style = MaterialTheme.typography.bodyLarge)
    }
}
