package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.brand.Brand
import com.example.engine.LiveHudStats
import com.example.engine.LivePlaySurfaceView
import com.example.model.QualityPreset
import com.example.ui.FlowUiState
import com.example.ui.components.ErrorNoticeBanner
import com.example.ui.components.SectionCard
import com.example.ui.components.SelectablePill
import com.example.ui.theme.FlowBlue
import com.example.ui.theme.FlowBorder
import com.example.ui.theme.FlowSuccess
import com.example.ui.theme.FlowSurfaceElevated
import com.example.ui.theme.FlowTextMuted
import com.example.ui.theme.FlowTextPrimary
import com.example.ui.theme.FlowTextSecondary
import com.example.ui.theme.FlowViolet
import com.example.ui.theme.JetBrainsMonoFamily
import java.util.Locale

@Composable
fun LivePlayScreen(
    state: FlowUiState,
    onVideoPicked: (Uri) -> Unit,
    onSetQualityPreset: (QualityPreset) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri -> if (uri != null) onVideoPicked(uri) }
    )

    var interpEnabled by remember { mutableStateOf(true) }
    var isPlaying by remember { mutableStateOf(true) }
    var hudStats by remember { mutableStateOf(LiveHudStats()) }
    var liveView by remember { mutableStateOf<LivePlaySurfaceView?>(null) }

    val video = state.selectedVideo

    LaunchedEffect(video?.uri) {
        if (video != null) {
            isPlaying = true
            liveView?.loadVideo(video.uri, video.sourceFps, video.durationMs)
        }
    }

    LaunchedEffect(state.qualityPreset) {
        liveView?.setQualityPreset(state.qualityPreset)
    }

    DisposableEffect(Unit) {
        onDispose {
            liveView?.releasePlayer()
        }
    }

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
            if (hudStats.errorMessage != null) {
                ErrorNoticeBanner(
                    message = hudStats.errorMessage!!,
                    onDismiss = { hudStats = hudStats.copy(errorMessage = null) }
                )
            }

            // Live OpenGL Interpolation Viewport
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color.Black,
                border = BorderStroke(1.dp, FlowBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                ) {
                    if (video != null) {
                        AndroidView(
                            factory = {
                                LivePlaySurfaceView(context).apply {
                                    setOnStatsListener { stats -> hudStats = stats }
                                    setInterpolationEnabled(interpEnabled)
                                    setQualityPreset(state.qualityPreset)
                                    loadVideo(video.uri, video.sourceFps, video.durationMs)
                                    liveView = this
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )

                        // Floating FPS HUD (Top-Left)
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = Color(0xCC0B0D12),
                            border = BorderStroke(1.dp, if (interpEnabled) FlowBlue.copy(alpha = 0.6f) else FlowBorder),
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = String.format(Locale.US, "%.0f FPS", hudStats.renderFps),
                                    fontFamily = JetBrainsMonoFamily,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    color = if (interpEnabled) FlowSuccess else FlowTextPrimary
                                )
                                Text(
                                    text = if (interpEnabled) "GPU WARP ON" else "PASSTHROUGH",
                                    fontFamily = JetBrainsMonoFamily,
                                    fontSize = 10.sp,
                                    color = if (interpEnabled) FlowViolet else FlowTextSecondary
                                )
                            }
                        }

                        // Subtle bottom-right Live Play overlay watermark (~55% opacity)
                        Text(
                            text = Brand.WATERMARK_FULL,
                            fontFamily = JetBrainsMonoFamily,
                            fontSize = 9.sp,
                            letterSpacing = 1.4.sp,
                            color = Color.White,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .padding(10.dp)
                                .alpha(0.55f)
                        )
                    } else {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(20.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Text(
                                text = "Real-Time GPU Interpolation Player",
                                style = MaterialTheme.typography.titleMedium,
                                color = FlowTextPrimary
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = "Pick a video to preview live motion-compensated frame boosting",
                                style = MaterialTheme.typography.bodyMedium,
                                color = FlowTextSecondary
                            )
                            Spacer(Modifier.height(14.dp))
                            Button(
                                onClick = {
                                    picker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                                    )
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = FlowBlue),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("live_pick_video_button")
                            ) {
                                Icon(Icons.Rounded.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Pick Video")
                            }
                        }
                    }
                }
            }

            // Playback & Seek Controls
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(
                        onClick = {
                            val next = !isPlaying
                            isPlaying = next
                            liveView?.setPlaying(next)
                        },
                        enabled = video != null,
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(FlowSurfaceElevated)
                            .testTag("live_play_pause_button")
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = FlowTextPrimary
                        )
                    }

                    Spacer(Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        val dur = (video?.durationMs ?: hudStats.durationMs).coerceAtLeast(1L)
                        val pos = hudStats.positionMs.coerceIn(0L, dur)
                        Slider(
                            value = pos.toFloat() / dur.toFloat(),
                            onValueChange = { frac ->
                                val targetMs = (frac * dur).toLong()
                                liveView?.seekTo(targetMs)
                            },
                            enabled = video != null,
                            colors = SliderDefaults.colors(
                                thumbColor = FlowViolet,
                                activeTrackColor = FlowBlue
                            ),
                            modifier = Modifier.testTag("live_seek_slider")
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = formatLiveTime(pos),
                                style = MaterialTheme.typography.labelMedium,
                                color = FlowTextSecondary
                            )
                            Text(
                                text = "Src ${String.format(Locale.US, "%.1f", video?.sourceFps ?: 0f)} fps · ${formatLiveTime(dur)}",
                                style = MaterialTheme.typography.labelMedium,
                                color = FlowTextMuted
                            )
                        }
                    }
                }
            }

            // Live Interpolation Toggle + Preset Switcher
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Real-Time Motion Interpolation",
                            style = MaterialTheme.typography.titleMedium,
                            color = FlowTextPrimary
                        )
                        Text(
                            text = if (interpEnabled) "Active: 8x8 SAD + bidirectional warp" else "Bypassed: showing native source frames",
                            style = MaterialTheme.typography.bodyMedium,
                            color = FlowTextSecondary
                        )
                    }
                    Switch(
                        checked = interpEnabled,
                        onCheckedChange = {
                            interpEnabled = it
                            liveView?.setInterpolationEnabled(it)
                        },
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = FlowViolet),
                        modifier = Modifier.testTag("live_interp_switch")
                    )
                }

                Spacer(Modifier.height(14.dp))
                Text(
                    text = "Live Shader Quality",
                    style = MaterialTheme.typography.labelMedium,
                    color = FlowTextSecondary
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    QualityPreset.entries.forEach { preset ->
                        SelectablePill(
                            text = preset.label,
                            selected = state.qualityPreset == preset,
                            testTag = "live_quality_${preset.name.lowercase()}",
                            onClick = { onSetQualityPreset(preset) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                if (video != null) {
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = {
                            picker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                            )
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = FlowSurfaceElevated,
                            contentColor = FlowTextPrimary
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("live_switch_video_button")
                    ) {
                        Icon(Icons.Rounded.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Load Another Video")
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}

private fun formatLiveTime(ms: Long): String {
    val sec = (ms / 1000L).coerceAtLeast(0L)
    return String.format(Locale.US, "%d:%02d", sec / 60, sec % 60)
}
