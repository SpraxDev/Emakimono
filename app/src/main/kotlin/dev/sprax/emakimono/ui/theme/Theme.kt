package dev.sprax.emakimono.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import dev.sprax.emakimono.R

object EmakimonoColors {
    val Wall = Color(0xFF2B2B2B)
    val Bar = Color(0xFF1E1E1E)
    val Line = Color(0xFF3D3D3D)
    val Paper = Color(0xFFF4F4F2)
    val Dim = Color(0xFFB8B8B8)
    val Like = Color(0xFFFF5C7A)
    val Fault = Color(0xFFFFB454)
}

private val ZenKakuGothicNew = FontFamily(
    Font(R.font.zen_kaku_gothic_new_medium, FontWeight.Medium),
    Font(R.font.zen_kaku_gothic_new_bold, FontWeight.Bold),
    Font(R.font.zen_kaku_gothic_new_black, FontWeight.Black),
)

private val colorScheme = darkColorScheme(
    background = EmakimonoColors.Wall,
    surface = EmakimonoColors.Wall,
    onBackground = EmakimonoColors.Paper,
    onSurface = EmakimonoColors.Paper,
    primary = EmakimonoColors.Paper,
    onPrimary = EmakimonoColors.Bar,
    error = EmakimonoColors.Fault,
    inverseSurface = EmakimonoColors.Paper,
    inverseOnSurface = EmakimonoColors.Bar,
)

private fun TextStyle.zen(weight: FontWeight) = copy(fontFamily = ZenKakuGothicNew, fontWeight = weight)

private val typography = Typography().run {
    copy(
        displayLarge = displayLarge.zen(FontWeight.Black),
        displayMedium = displayMedium.zen(FontWeight.Black),
        displaySmall = displaySmall.zen(FontWeight.Black),
        headlineLarge = headlineLarge.zen(FontWeight.Black),
        headlineMedium = headlineMedium.zen(FontWeight.Black),
        headlineSmall = headlineSmall.zen(FontWeight.Black),
        titleLarge = titleLarge.zen(FontWeight.Bold),
        titleMedium = titleMedium.zen(FontWeight.Bold),
        titleSmall = titleSmall.zen(FontWeight.Bold),
        bodyLarge = bodyLarge.zen(FontWeight.Medium),
        bodyMedium = bodyMedium.zen(FontWeight.Medium),
        bodySmall = bodySmall.zen(FontWeight.Medium),
        labelLarge = labelLarge.zen(FontWeight.Bold),
        labelMedium = labelMedium.zen(FontWeight.Bold),
        labelSmall = labelSmall.zen(FontWeight.Bold),
    )
}

@Composable
fun EmakimonoTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colorScheme, typography = typography, content = content)
}
