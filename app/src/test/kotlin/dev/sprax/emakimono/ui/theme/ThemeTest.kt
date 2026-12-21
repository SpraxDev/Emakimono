package dev.sprax.emakimono.ui.theme

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Test

class ThemeTest {
    @Test fun palette_matches_spec() {
        assertEquals(Color(0xFF2B2B2B), EmakimonoColors.Wall)
        assertEquals(Color(0xFF1E1E1E), EmakimonoColors.Bar)
        assertEquals(Color(0xFF3D3D3D), EmakimonoColors.Line)
        assertEquals(Color(0xFFF4F4F2), EmakimonoColors.Paper)
        assertEquals(Color(0xFFB8B8B8), EmakimonoColors.Dim)
        assertEquals(Color(0xFFFF5C7A), EmakimonoColors.Like)
        assertEquals(Color(0xFFFFB454), EmakimonoColors.Fault)
    }
}
