package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val FlowDarkColorScheme = darkColorScheme(
    primary = FlowBlue,
    onPrimary = FlowTextPrimary,
    primaryContainer = FlowBlue.copy(alpha = 0.22f),
    onPrimaryContainer = FlowTextPrimary,
    secondary = FlowViolet,
    onSecondary = FlowTextPrimary,
    secondaryContainer = FlowViolet.copy(alpha = 0.22f),
    onSecondaryContainer = FlowTextPrimary,
    tertiary = FlowCyan,
    background = FlowBackground,
    onBackground = FlowTextPrimary,
    surface = FlowSurface,
    onSurface = FlowTextPrimary,
    surfaceVariant = FlowSurfaceElevated,
    onSurfaceVariant = FlowTextSecondary,
    outline = FlowBorder,
    outlineVariant = FlowBorderBright,
    error = FlowError,
    onError = FlowTextPrimary
)

val FlowShapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun FlowFrameTheme(
    content: @Composable () -> Unit
) {
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = false
            WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = false
        }
    }

    MaterialTheme(
        colorScheme = FlowDarkColorScheme,
        typography = FlowTypography,
        shapes = FlowShapes,
        content = content
    )
}
