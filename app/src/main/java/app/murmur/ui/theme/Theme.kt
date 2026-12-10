package app.murmur.ui.theme

import android.app.Activity
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import app.murmur.ui.theme.BoardPalette as P

private val NightScheme: ColorScheme = darkColorScheme(
    primary = P.NightInk,
    onPrimary = P.NightGround,
    primaryContainer = P.NightPlatform,
    onPrimaryContainer = P.NightInk,
    secondary = P.NightInkMuted,
    onSecondary = P.NightGround,
    secondaryContainer = P.NightSurfaceHighest,
    onSecondaryContainer = P.NightInk,
    tertiary = P.NightGo,
    onTertiary = P.NightGround,
    background = P.NightGround,
    onBackground = P.NightInk,
    surface = P.NightGround,
    onSurface = P.NightInk,
    surfaceVariant = P.NightSurfaceHigh,
    onSurfaceVariant = P.NightInkMuted,
    surfaceContainerLowest = P.NightGround,
    surfaceContainerLow = P.NightSurface,
    surfaceContainer = P.NightSurface,
    surfaceContainerHigh = P.NightSurfaceHigh,
    surfaceContainerHighest = P.NightSurfaceHighest,
    outline = P.NightInkMuted,
    outlineVariant = P.NightRule,
    error = P.NightCancel,
    onError = P.NightGround,
    errorContainer = P.NightCancel.copy(alpha = 0.18f),
    onErrorContainer = P.NightCancel,
)

private val DayScheme: ColorScheme = lightColorScheme(
    primary = P.DayInk,
    onPrimary = P.DayGround,
    primaryContainer = P.DayPlatform,
    onPrimaryContainer = P.DayInk,
    secondary = P.DayInkMuted,
    onSecondary = P.DaySurface,
    secondaryContainer = P.DaySurfaceHighest,
    onSecondaryContainer = P.DayInk,
    tertiary = P.DayGo,
    onTertiary = P.DaySurface,
    background = P.DayGround,
    onBackground = P.DayInk,
    surface = P.DayGround,
    onSurface = P.DayInk,
    surfaceVariant = P.DaySurfaceHigh,
    onSurfaceVariant = P.DayInkMuted,
    surfaceContainerLowest = P.DaySurface,
    surfaceContainerLow = P.DaySurface,
    surfaceContainer = P.DaySurfaceHigh,
    surfaceContainerHigh = P.DaySurfaceHigh,
    surfaceContainerHighest = P.DaySurfaceHighest,
    outline = P.DayInkMuted,
    outlineVariant = P.DayRule,
    error = P.DayCancel,
    onError = P.DaySurface,
    errorContainer = P.DayCancel.copy(alpha = 0.12f),
    onErrorContainer = P.DayCancel,
)

/** Board signs are squarish: small radii everywhere. */
val MurmurShapes = Shapes(
    extraSmall = RoundedCornerShape(2.dp),
    small = RoundedCornerShape(4.dp),
    medium = RoundedCornerShape(6.dp),
    large = RoundedCornerShape(10.dp),
    extraLarge = RoundedCornerShape(16.dp),
)

/** @param themeSetting "system" | "light" | "dark" */
@Composable
fun MurmurTheme(themeSetting: String = "dark", content: @Composable () -> Unit) {
    // Dark (night board) unless the user explicitly chose light. The phone's own setting is ignored.
    val dark = themeSetting != "light"
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
        }
    }
    CompositionLocalProvider(LocalSignals provides if (dark) NightSignals else DaySignals) {
        MaterialTheme(
            colorScheme = if (dark) NightScheme else DayScheme,
            typography = MurmurTypography,
            shapes = MurmurShapes,
            content = content,
        )
    }
}

/** Access: MaterialTheme.signals.cancel */
val MaterialTheme.signals: Signals
    @Composable @ReadOnlyComposable get() = LocalSignals.current
