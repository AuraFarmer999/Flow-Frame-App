package com.example.ui.screens

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.brand.Brand
import com.example.ui.components.FlowLogoMark
import com.example.ui.components.FlowWatermarkFooter
import com.example.ui.theme.FlowAccentHorizontalGradient
import com.example.ui.theme.FlowBackground
import com.example.ui.theme.FlowSubtleGlowBrush
import com.example.ui.theme.FlowTextSecondary
import com.example.ui.theme.SpaceGroteskFamily

@Composable
fun SplashScreen() {
    val scale = remember { Animatable(0.84f) }
    val alpha = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        alpha.animateTo(1f, animationSpec = tween(550, easing = FastOutSlowInEasing))
        scale.animateTo(1f, animationSpec = tween(700, easing = FastOutSlowInEasing))
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(FlowBackground)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .padding(24.dp)
    ) {
        Box(
            modifier = Modifier
                .size(280.dp)
                .align(Alignment.Center)
                .background(FlowSubtleGlowBrush)
        )

        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .scale(scale.value)
                .alpha(alpha.value),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            FlowLogoMark(size = 84.dp)
            Spacer(Modifier.height(20.dp))
            Text(
                text = Brand.APP_NAME,
                style = TextStyle(
                    fontFamily = SpaceGroteskFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 36.sp,
                    letterSpacing = (-0.5).sp,
                    brush = FlowAccentHorizontalGradient
                )
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "ON-DEVICE GPU FRAME INTERPOLATION",
                style = MaterialTheme.typography.labelSmall,
                color = FlowTextSecondary
            )
        }

        FlowWatermarkFooter(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .alpha(alpha.value)
                .padding(bottom = 12.dp)
        )
    }
}
