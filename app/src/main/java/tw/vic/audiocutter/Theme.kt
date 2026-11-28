package tw.vic.audiocutter

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object Palette {
    val Ink = Color(0xFF12141A)
    val Panel = Color(0xFF1C1F27)
    val PanelHi = Color(0xFF262A34)
    val Line = Color(0xFF353A46)
    val Teal = Color(0xFF4FB59A)
    val Gold = Color(0xFFC8A24A)
    val Text = Color(0xFFE4E8EE)
    val Dim = Color(0xFF9AA3B2)
    val Danger = Color(0xFFE5776B)
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Palette.Teal,
            onPrimary = Color(0xFF06231B),
            secondary = Palette.Gold,
            onSecondary = Color(0xFF2A1E00),
            background = Palette.Ink,
            onBackground = Palette.Text,
            surface = Palette.Panel,
            onSurface = Palette.Text,
            surfaceVariant = Palette.PanelHi,
            onSurfaceVariant = Palette.Dim,
            outline = Palette.Line,
            error = Palette.Danger,
        ),
        content = content,
    )
}
