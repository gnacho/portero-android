package app.portero.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** What the user picked in Settings. The system choice is the default. */
enum class Appearance(val wire: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun from(wire: String?): Appearance = entries.firstOrNull { it.wire == wire } ?: SYSTEM
    }
}

/** Palette taken from the redesign mock-up (plans/rediseno/design). */
internal val LightScheme: ColorScheme = lightColorScheme(
    primary = Color(0xFF141C2E),
    onPrimary = Color.White,
    secondary = Color(0xFF1D46B0),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD8DFE7),
    onSecondaryContainer = Color(0xFF141C2E),
    background = Color(0xFFE9EDF1),
    onBackground = Color(0xFF141C2E),
    surface = Color.White,
    onSurface = Color(0xFF141C2E),
    surfaceVariant = Color(0xFFD8DFE7),
    onSurfaceVariant = Color(0xFF546076),
    surfaceContainer = Color.White,
    outline = Color(0xFFCDD5DF),
    outlineVariant = Color(0xFFCDD5DF),
    error = Color(0xFFB3261E),
    onError = Color.White,
    tertiaryContainer = Color(0xFFFFE3A3),
    onTertiaryContainer = Color(0xFF4A2F00),
)

internal val DarkScheme: ColorScheme = darkColorScheme(
    primary = Color(0xFFEEF2F8),
    onPrimary = Color(0xFF141C2E),
    secondary = Color(0xFF8FB0FF),
    onSecondary = Color(0xFF0B1A40),
    secondaryContainer = Color(0xFF2A3753),
    onSecondaryContainer = Color(0xFFEEF2F8),
    background = Color(0xFF10182A),
    onBackground = Color(0xFFEEF2F8),
    surface = Color(0xFF1C2740),
    onSurface = Color(0xFFEEF2F8),
    surfaceVariant = Color(0xFF2A3753),
    onSurfaceVariant = Color(0xFFA9B5C9),
    surfaceContainer = Color(0xFF1C2740),
    outline = Color(0xFF2F3D58),
    outlineVariant = Color(0xFF2F3D58),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    tertiaryContainer = Color(0xFF5A3B00),
    onTertiaryContainer = Color(0xFFFFE3A3),
)

/**
 * Screens drawn over live video (call, camera) keep a dark scheme whatever the
 * theme: they sit on a black background. They get redesigned in phase 2.
 */
val VideoScheme: ColorScheme = darkColorScheme(
    primary = Color(0xFF3F8CFF),
    background = Color(0xFF0B0F14),
    surface = Color(0xFF141A22),
)

private val LocalDark = staticCompositionLocalOf { false }

/** Status tones that are not Material roles but must change with the theme. */
object Tone {
    val ok: Color @Composable get() = if (LocalDark.current) Color(0xFF5BC68A) else Color(0xFF1B6B45)
    val warning: Color @Composable get() = if (LocalDark.current) Color(0xFFE0A84F) else Color(0xFF8A5A00)
    val open: Color @Composable get() = if (LocalDark.current) Color(0xFFF2B82E) else Color(0xFF8A5A00)
}

@Composable
fun PorteroTheme(appearance: Appearance = Appearance.SYSTEM, content: @Composable () -> Unit) {
    val dark = when (appearance) {
        Appearance.SYSTEM -> isSystemInDarkTheme()
        Appearance.LIGHT -> false
        Appearance.DARK -> true
    }
    CompositionLocalProvider(LocalDark provides dark) {
        MaterialTheme(colorScheme = if (dark) DarkScheme else LightScheme, content = content)
    }
}
