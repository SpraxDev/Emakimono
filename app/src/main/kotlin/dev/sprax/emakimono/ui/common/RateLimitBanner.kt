package dev.sprax.emakimono.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.sprax.emakimono.data.api.RateGate
import dev.sprax.emakimono.data.api.formatWait
import dev.sprax.emakimono.ui.theme.EmakimonoColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine

fun rateLimitBannerText(remainingSeconds: List<Long>): String? {
    val wait = remainingSeconds.maxOrNull()?.takeIf { it > 0 } ?: return null
    return "Pixiv is limiting requests. Trying again in ${formatWait(wait)}"
}

@Composable
fun RateLimitBanner(gates: List<RateGate>) {
    val closings by remember(gates) { combine(gates.map { it.closedUntil }) { it.toList() } }
        .collectAsStateWithLifecycle(emptyList())
    var text by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(gates, closings) {
        while (true) {
            text = rateLimitBannerText(gates.map { it.remainingSeconds() })
            if (text == null) break
            delay(1000)
        }
    }
    text?.let { Banner(it, onTryNow = { gates.filter { gate -> gate.remainingSeconds() > 0 }.forEach(RateGate::tryNow) }) }
}

@Composable
private fun Banner(text: String, onTryNow: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(EmakimonoColors.Bar)
            .statusBarsPadding()
            .padding(start = 16.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, color = EmakimonoColors.Paper, fontSize = 13.sp, modifier = Modifier.weight(1f))
        TextButton(onClick = onTryNow) { Text("Try now") }
    }
}
