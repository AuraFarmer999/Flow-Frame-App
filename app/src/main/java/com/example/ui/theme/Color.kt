package com.example.ui.theme

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

val FlowBackground = Color(0xFF0B0D12)
val FlowSurface = Color(0xFF121620)
val FlowSurfaceElevated = Color(0xFF181D2B)
val FlowSurfaceCard = Color(0xFF141824)
val FlowBorder = Color(0xFF232A3B)
val FlowBorderBright = Color(0xFF34405A)

val FlowBlue = Color(0xFF3B82F6)
val FlowCyan = Color(0xFF38BDF8)
val FlowViolet = Color(0xFF8B5CF6)
val FlowPurple = Color(0xFFA855F7)

val FlowTextPrimary = Color(0xFFF1F5F9)
val FlowTextSecondary = Color(0xFF94A3B8)
val FlowTextMuted = Color(0xFF64748B)

val FlowSuccess = Color(0xFF10B981)
val FlowWarning = Color(0xFFF59E0B)
val FlowError = Color(0xFFEF4444)

val FlowAccentGradient = Brush.linearGradient(
    colors = listOf(FlowBlue, FlowViolet)
)

val FlowAccentHorizontalGradient = Brush.horizontalGradient(
    colors = listOf(FlowBlue, FlowViolet)
)

val FlowSubtleGlowBrush = Brush.radialGradient(
    colors = listOf(
        FlowBlue.copy(alpha = 0.16f),
        FlowViolet.copy(alpha = 0.08f),
        Color.Transparent
    )
)
