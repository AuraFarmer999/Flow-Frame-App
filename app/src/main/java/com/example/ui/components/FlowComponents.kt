package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.brand.Brand
import com.example.model.WorkflowStage
import com.example.ui.theme.FlowAccentGradient
import com.example.ui.theme.FlowAccentHorizontalGradient
import com.example.ui.theme.FlowBlue
import com.example.ui.theme.FlowBorder
import com.example.ui.theme.FlowBorderBright
import com.example.ui.theme.FlowError
import com.example.ui.theme.FlowSuccess
import com.example.ui.theme.FlowSurface
import com.example.ui.theme.FlowSurfaceElevated
import com.example.ui.theme.FlowTextMuted
import com.example.ui.theme.FlowTextPrimary
import com.example.ui.theme.FlowTextSecondary
import com.example.ui.theme.FlowViolet
import com.example.ui.theme.JetBrainsMonoFamily

@Composable
fun FlowLogoMark(
    modifier: Modifier = Modifier,
    size: Dp = 56.dp
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val skew = w * 0.16f
        val strokeW = w * 0.065f

        val colors = listOf(
            FlowBlue,
            Color(0xFF6366F1),
            FlowViolet
        )
        val alphas = listOf(0.55f, 0.78f, 1f)

        for (i in 0..2) {
            val dx = (i - 1) * (w * 0.14f)
            val dy = (i - 1) * (h * 0.08f)
            val left = w * 0.24f + dx
            val right = w * 0.68f + dx
            val top = h * 0.22f + dy
            val bottom = h * 0.78f + dy

            val path = Path().apply {
                moveTo(left + skew, top)
                lineTo(right + skew, top)
                lineTo(right - skew, bottom)
                lineTo(left - skew, bottom)
                close()
            }
            drawPath(
                path = path,
                color = colors[i].copy(alpha = alphas[i] * 0.18f)
            )
            drawPath(
                path = path,
                brush = Brush.linearGradient(
                    colors = listOf(colors[i].copy(alpha = alphas[i]), FlowViolet.copy(alpha = alphas[i])),
                    start = Offset(left, top),
                    end = Offset(right, bottom)
                ),
                style = Stroke(width = strokeW, cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
        }
    }
}

@Composable
fun FlowWatermarkFooter(
    modifier: Modifier = Modifier
) {
    val text = buildAnnotatedString {
        withStyle(SpanStyle(color = FlowTextMuted)) {
            append(Brand.WATERMARK_PREFIX)
        }
        withStyle(
            SpanStyle(
                brush = FlowAccentHorizontalGradient,
                fontWeight = FontWeight.SemiBold
            )
        ) {
            append(Brand.AUTHOR_NAME)
        }
    }
    Text(
        text = text,
        style = TextStyle(
            fontFamily = JetBrainsMonoFamily,
            fontSize = 11.sp,
            letterSpacing = 2.sp,
            textAlign = TextAlign.Center
        ),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
    )
}

@Composable
fun SectionCard(
    modifier: Modifier = Modifier,
    borderColor: Color = FlowBorder,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = FlowSurface,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            content = content
        )
    }
}

@Composable
fun WorkflowStepperBar(
    activeStage: WorkflowStage,
    isRunning: Boolean,
    isCompleted: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = FlowSurface,
        border = BorderStroke(1.dp, FlowBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            WorkflowStage.entries.forEachIndexed { idx, stage ->
                val done = isCompleted || (isRunning && stage.index < activeStage.index)
                val active = !isCompleted && isRunning && stage == activeStage
                val pillBg by animateColorAsState(
                    targetValue = when {
                        done -> FlowSuccess.copy(alpha = 0.2f)
                        active -> FlowBlue.copy(alpha = 0.28f)
                        else -> FlowSurfaceElevated
                    },
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                    label = "stageBg"
                )
                val borderCol by animateColorAsState(
                    targetValue = when {
                        done -> FlowSuccess
                        active -> FlowViolet
                        else -> FlowBorder
                    },
                    label = "stageBorder"
                )

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(pillBg)
                            .border(1.2.dp, borderCol, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        if (done) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "${stage.shortTitle} complete",
                                tint = FlowSuccess,
                                modifier = Modifier.size(15.dp)
                            )
                        } else {
                            Text(
                                text = "${idx + 1}",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (active) FlowTextPrimary else FlowTextMuted
                            )
                        }
                    }
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = stage.shortTitle,
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.sp),
                        color = when {
                            done -> FlowSuccess
                            active -> FlowTextPrimary
                            else -> FlowTextSecondary
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
fun SelectablePill(
    text: String,
    selected: Boolean,
    enabled: Boolean = true,
    subtitle: String? = null,
    testTag: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val bgBrush = if (selected) {
        FlowAccentGradient
    } else {
        Brush.linearGradient(listOf(FlowSurfaceElevated, FlowSurfaceElevated))
    }
    val borderCol = when {
        selected -> Color.Transparent
        !enabled -> FlowBorder.copy(alpha = 0.45f)
        else -> FlowBorderBright
    }

    Box(
        modifier = modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(12.dp))
            .background(bgBrush)
            .border(1.dp, borderCol, RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .testTag(testTag)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = text,
                style = MaterialTheme.typography.labelLarge,
                color = when {
                    selected -> Color.White
                    enabled -> FlowTextPrimary
                    else -> FlowTextMuted
                },
                maxLines = 1
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelMedium.copy(fontSize = 9.sp),
                    color = if (selected) Color.White.copy(alpha = 0.85f) else FlowTextMuted,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
fun GradientActionButton(
    text: String,
    onClick: () -> Unit,
    testTag: String,
    enabled: Boolean = true,
    isDanger: Boolean = false,
    modifier: Modifier = Modifier
) {
    val brush = when {
        isDanger -> Brush.horizontalGradient(listOf(FlowError, Color(0xFFDC2626)))
        enabled -> FlowAccentHorizontalGradient
        else -> Brush.horizontalGradient(listOf(FlowSurfaceElevated, FlowSurfaceElevated))
    }
    Button(
        onClick = onClick,
        enabled = enabled,
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.Transparent,
            disabledContainerColor = Color.Transparent,
            contentColor = Color.White,
            disabledContentColor = FlowTextMuted
        ),
        contentPadding = PaddingValues(0.dp),
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .testTag(testTag)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .background(brush, RoundedCornerShape(14.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.titleMedium,
                color = if (enabled || isDanger) Color.White else FlowTextMuted
            )
        }
    }
}

@Composable
fun ErrorNoticeBanner(
    message: String,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = FlowError.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, FlowError.copy(alpha = 0.55f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.ErrorOutline,
                contentDescription = "Error",
                tint = FlowError,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = FlowTextPrimary,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "Dismiss",
                style = MaterialTheme.typography.labelLarge,
                color = FlowError,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clickable(onClick = onDismiss)
                    .padding(horizontal = 6.dp, vertical = 4.dp)
            )
        }
    }
}
