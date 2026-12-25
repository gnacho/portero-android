package app.portero.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

/** What the user picked in Settings. The system choice is the default. */
enum class Appearance(val wire: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun from(wire: String?): Appearance = entries.firstOrNull { it.wire == wire } ?: SYSTEM
    }
}

/**
 * Accent colour for buttons, switches and links. Slate is the mock-up's own
 * colour; System follows the wallpaper (Material You, Android 12+).
 */
enum class Accent(val wire: String, val light: Long, val onLight: Long, val dark: Long, val onDark: Long) {
    SLATE("slate", 0xFF141C2E, 0xFFFFFFFF, 0xFFEEF2F8, 0xFF141C2E),
    SYSTEM("system", 0xFF141C2E, 0xFFFFFFFF, 0xFFEEF2F8, 0xFF141C2E),
    BLUE("blue", 0xFF1D46B0, 0xFFFFFFFF, 0xFF8FB0FF, 0xFF0B1A40),
    GREEN("green", 0xFF1B6B45, 0xFFFFFFFF, 0xFF7DD3A3, 0xFF003920),
    ORANGE("orange", 0xFFA34700, 0xFFFFFFFF, 0xFFFFB68A, 0xFF552000),
    PURPLE("purple", 0xFF6A3FB5, 0xFFFFFFFF, 0xFFCDB8FF, 0xFF31106B);

    companion object {
        fun from(wire: String?): Accent = entries.firstOrNull { it.wire == wire } ?: SLATE

        /** The wallpaper colour exists from Android 12 on. */
        val systemAvailable: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    }
}

/** The scheme with [accent] as its primary colour. */
@Composable
fun accented(base: ColorScheme, accent: Accent, dark: Boolean): ColorScheme {
    if (accent == Accent.SYSTEM && Accent.systemAvailable) {
        val context = LocalContext.current
        val dynamic = if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        return base.copy(primary = dynamic.primary, onPrimary = dynamic.onPrimary, secondary = dynamic.primary)
    }
    if (accent == Accent.SLATE || accent == Accent.SYSTEM) return base
    val primary = Color(if (dark) accent.dark else accent.light)
    // secondary paints the selected tab: it follows the accent too.
    return base.copy(primary = primary, onPrimary = Color(if (dark) accent.onDark else accent.onLight), secondary = primary)
}

/** The theme's own palette, before any accent: what the accent dots are drawn on. */
fun baseScheme(dark: Boolean): ColorScheme = if (dark) DarkScheme else LightScheme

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
fun PorteroTheme(
    appearance: Appearance = Appearance.SYSTEM,
    accent: Accent = Accent.SLATE,
    content: @Composable () -> Unit,
) {
    val dark = when (appearance) {
        Appearance.SYSTEM -> isSystemInDarkTheme()
        Appearance.LIGHT -> false
        Appearance.DARK -> true
    }
    CompositionLocalProvider(LocalDark provides dark) {
        MaterialTheme(colorScheme = accented(baseScheme(dark), accent, dark), content = content)
    }
}
