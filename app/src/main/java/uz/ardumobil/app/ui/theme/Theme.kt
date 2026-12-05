package uz.ardumobil.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

val ArduTeal = Color(0xFF00979D)
val ArduTealDark = Color(0xFF006468)

@Immutable
data class CodeColors(
    val background: Color,
    val gutter: Color,
    val gutterText: Color,
    val text: Color,
    val keyword: Color,
    val type: Color,
    val function: Color,
    val number: Color,
    val string: Color,
    val comment: Color,
    val preprocessor: Color,
    val constant: Color,
    val errorLine: Color,
    val consoleBg: Color,
    val consoleText: Color,
    val ok: Color,
    val warn: Color,
    val err: Color,
)

private val LightCode = CodeColors(
    background = Color(0xFFFFFFFF), gutter = Color(0xFFF0F3F4), gutterText = Color(0xFF8A9599),
    text = Color(0xFF1E2529), keyword = Color(0xFF00878F), type = Color(0xFF00878F), function = Color(0xFFD35400),
    number = Color(0xFF8A7B52), string = Color(0xFF005C5F), comment = Color(0xFF95A5A6), preprocessor = Color(0xFF728E00),
    constant = Color(0xFF00979D), errorLine = Color(0x33E53935),
    consoleBg = Color(0xFF101418), consoleText = Color(0xFFDDE3E6), ok = Color(0xFF66BB6A), warn = Color(0xFFFFB74D), err = Color(0xFFEF5350),
)

private val DarkCode = CodeColors(
    background = Color(0xFF14191C), gutter = Color(0xFF1B2226), gutterText = Color(0xFF5E6A70),
    text = Color(0xFFDCE3E6), keyword = Color(0xFF4FC3C9), type = Color(0xFF4FC3C9), function = Color(0xFFF39C55),
    number = Color(0xFFC7B98A), string = Color(0xFF7FD6D9), comment = Color(0xFF6B7B80), preprocessor = Color(0xFFA9C93A),
    constant = Color(0xFF4FC3C9), errorLine = Color(0x55E53935),
    consoleBg = Color(0xFF0B0E10), consoleText = Color(0xFFDDE3E6), ok = Color(0xFF66BB6A), warn = Color(0xFFFFB74D), err = Color(0xFFEF5350),
)

val LocalCodeColors = staticCompositionLocalOf { LightCode }

@Composable
fun ArduTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val scheme = if (dark) {
        darkColorScheme(primary = Color(0xFF4FC3C9), onPrimary = Color(0xFF00363A), primaryContainer = ArduTealDark, onPrimaryContainer = Color(0xFFCFF4F5), secondary = Color(0xFFE5B85C))
    } else {
        lightColorScheme(primary = ArduTeal, onPrimary = Color.White, primaryContainer = Color(0xFFCFF4F5), onPrimaryContainer = Color(0xFF00363A), secondary = Color(0xFFB7862A))
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalCodeColors provides if (dark) DarkCode else LightCode) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
