package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.brand.Brand
import com.example.model.WorkflowStage
import com.example.ui.FlowUiState
import com.example.ui.components.SectionCard
import com.example.ui.theme.FlowAccentGradient
import com.example.ui.theme.FlowAccentHorizontalGradient
import com.example.ui.theme.FlowBlue
import com.example.ui.theme.FlowBorder
import com.example.ui.theme.FlowSuccess
import com.example.ui.theme.FlowSurfaceElevated
import com.example.ui.theme.FlowTextMuted
import com.example.ui.theme.FlowTextPrimary
import com.example.ui.theme.FlowTextSecondary
import com.example.ui.theme.FlowViolet
import com.example.ui.theme.FlowWarning
import com.example.ui.theme.JetBrainsMonoFamily
import java.util.Locale

@Composable
fun WorkflowScreen(
    state: FlowUiState,
    onRefreshCapabilities: () -> Unit,
    onToggleAllow144: (Boolean) -> Unit,
    onToggleBurnWatermark: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 640.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 1. Five-Stage SVP Pipeline Overview
            SectionCard {
                Text(
                    text = "FlowFrame 5-Stage Pipeline",
                    style = MaterialTheme.typography.titleLarge,
                    color = FlowTextPrimary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "100% on-device OpenGL ES 3.0 hierarchical 8×8 SAD block-motion estimation with coarse-to-fine mip levels, smoothness penalty, and anti-ghosting bidirectional warp.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = FlowTextSecondary
                )
                Spacer(Modifier.height(14.dp))

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    WorkflowStage.entries.forEach { stage ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(FlowSurfaceElevated)
                                .padding(12.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(FlowAccentGradient),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = "${stage.index + 1}",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color.White
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stage.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = FlowTextPrimary
                                )
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = stage.description,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = FlowTextSecondary
                                )
                            }
                        }
                    }
                }
            }

            // 2. Device Capabilities Card
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.Memory,
                            contentDescription = null,
                            tint = FlowBlue,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Device Capabilities",
                            style = MaterialTheme.typography.titleMedium,
                            color = FlowTextPrimary
                        )
                    }
                    IconButton(
                        onClick = onRefreshCapabilities,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("refresh_capabilities_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Refresh capabilities",
                            tint = FlowTextSecondary
                        )
                    }
                }

                val caps = state.capabilities
                if (caps == null) {
                    Text(
                        text = "Probing GPU & MediaCodec capabilities...",
                        style = MaterialTheme.typography.bodyMedium,
                        color = FlowTextSecondary
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        CapabilityRow(
                            label = "GPU Shader Pipeline",
                            value = if (caps.hasOpenGlEs3) "OpenGL ES 3.0" else "Unsupported",
                            ok = caps.hasOpenGlEs3
                        )
                        CapabilityRow(
                            label = "GPU Renderer",
                            value = caps.glRenderer,
                            ok = true
                        )
                        CapabilityRow(
                            label = "Motion Vector FBO",
                            value = if (caps.hasFloatRenderTargets) "RGBA16F Float" else "RGBA8 Normalized",
                            ok = true
                        )
                        CapabilityRow(
                            label = "Display Refresh Rate",
                            value = String.format(
                                Locale.US,
                                "%.1f Hz (Choreographer %.1f Hz)",
                                caps.displayRefreshHz,
                                caps.measuredRefreshHz
                            ),
                            ok = caps.effectiveRefreshHz >= 60f
                        )
                        CapabilityRow(
                            label = "144 fps Display Gate",
                            value = if (caps.supportsNative144Hz) "Unlocked (>=140 Hz)" else "Locked (<140 Hz)",
                            ok = caps.supportsNative144Hz
                        )

                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Hardware / Software Encoders",
                            style = MaterialTheme.typography.labelMedium,
                            color = FlowTextSecondary
                        )
                        caps.codecSupport.forEach { info ->
                            val badge = when {
                                !info.supported -> "Unavailable"
                                info.supports1080p144 -> "1080p144 · ${if (info.isHardware) "HW" else "SW"}"
                                info.supports1080p120 -> "1080p120 · ${if (info.isHardware) "HW" else "SW"}"
                                else -> "Up to ${info.maxWidth}×${info.maxHeight} · ${if (info.isHardware) "HW" else "SW"}"
                            }
                            CapabilityRow(
                                label = info.codec.label,
                                value = badge,
                                ok = info.supported
                            )
                        }
                    }
                }
            }

            // 3. Preferences Card
            SectionCard {
                Text(
                    text = "Engine Preferences",
                    style = MaterialTheme.typography.titleMedium,
                    color = FlowTextPrimary
                )
                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Allow 144 on any device", style = MaterialTheme.typography.bodyMedium, color = FlowTextPrimary)
                        Text("Override 140 Hz display refresh check", style = MaterialTheme.typography.labelMedium, color = FlowTextMuted)
                    }
                    Switch(
                        checked = state.allow144AnyDevice,
                        onCheckedChange = onToggleAllow144,
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = FlowViolet),
                        modifier = Modifier.testTag("workflow_allow_144_switch")
                    )
                }

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Burn watermark into exported video", style = MaterialTheme.typography.bodyMedium, color = FlowTextPrimary)
                        Text("Default OFF · Bottom-right frame stamp", style = MaterialTheme.typography.labelMedium, color = FlowTextMuted)
                    }
                    Switch(
                        checked = state.burnWatermark,
                        onCheckedChange = onToggleBurnWatermark,
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = FlowViolet),
                        modifier = Modifier.testTag("workflow_burn_watermark_switch")
                    )
                }
            }

            // 4. Credit Card
            SectionCard(borderColor = FlowViolet.copy(alpha = 0.5f)) {
                Text(
                    text = "CREDITS",
                    style = MaterialTheme.typography.labelSmall,
                    color = FlowTextMuted
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = Brand.WATERMARK_FULL,
                    style = TextStyle(
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        letterSpacing = 1.6.sp,
                        brush = FlowAccentHorizontalGradient
                    )
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Zero uploads · Zero external APIs · Pure on-device GPU & MediaCodec processing.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = FlowTextSecondary
                )
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun CapabilityRow(
    label: String,
    value: String,
    ok: Boolean
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = FlowSurfaceElevated,
        border = BorderStroke(1.dp, FlowBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 9.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                color = FlowTextSecondary,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                color = if (ok) FlowSuccess else FlowWarning
            )
        }
    }
}
