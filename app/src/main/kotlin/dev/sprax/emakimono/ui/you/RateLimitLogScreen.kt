package dev.sprax.emakimono.ui.you

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.sprax.emakimono.ui.common.TopBar
import dev.sprax.emakimono.ui.theme.EmakimonoColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun RateLimitLogScreen(readLines: () -> List<String>, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val lines by produceState<List<String>?>(null) { value = withContext(Dispatchers.IO) { readLines() } }
    Scaffold(modifier = modifier, topBar = { TopBar("Rate-limit log", onBack = onBack) }) { padding ->
        val shown = lines
        when {
            shown == null -> Unit
            shown.isEmpty() -> Box(Modifier.padding(padding).fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text("Pixiv hasn't limited this app yet", color = EmakimonoColors.Paper)
            }
            else -> LazyColumn(Modifier.padding(padding).fillMaxSize()) {
                items(shown) { line ->
                    SelectionContainer {
                        Text(
                            text = line,
                            color = EmakimonoColors.Dim,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        )
                    }
                }
            }
        }
    }
}
