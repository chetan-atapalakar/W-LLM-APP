package ai.wimble.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val WimblePalette = lightColorScheme(
    primary = Color(0xFF191A18),
    onPrimary = Color(0xFFFFFFFF),
    background = Color(0xFFF8F8F5),
    onBackground = Color(0xFF191A18),
    surface = Color(0xFFF8F8F5),
    onSurface = Color(0xFF191A18),
    surfaceVariant = Color(0xFFEEEEEA),
    onSurfaceVariant = Color(0xFF686A64),
    outline = Color(0xFFDEDFD8)
)

@Composable
fun WimbleTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = WimblePalette, content = content)
}
