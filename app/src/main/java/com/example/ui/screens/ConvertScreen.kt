package com.example.ui.screens

import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.engine.VideoConverter
import com.example.model.BitrateOption
import com.example.model.OutputSize
import com.example.model.QualityPreset
import com.example.model.VideoCodecOption
import com.example.model.VideoMetadata
import com.example.model.WorkflowStage
import com.example.ui.FlowUiState
import com.example.ui.components.ErrorNoticeBanner
import com.example.ui.components.GradientActionButton
import com.example.ui.components.SectionCard
import com.example.ui.components.SelectablePill
import com.example.ui.components.WorkflowStepperBar
import com.example.ui.theme.FlowBlue
import com.example.ui.theme.FlowBorder
import com.example.ui.theme.FlowBorderBright
import com.example.ui.theme.FlowSuccess
import com.example.ui.theme.FlowSurfaceElevated
import com.example.ui.theme.FlowTextMuted
import com.example.ui.theme.FlowTextPrimary
import com.example.ui.theme.FlowTextSecondary
import com.example.ui.theme.FlowViolet
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConvertScreen(
    state: FlowUiState,
    onVideoPicked: (Uri) -> Unit,
    onSelectPresetFps: (Int) -> Unit,
    onSelectCustomFpsMode: () -> Unit,
    onSetCustomFps: (Int) -> Unit,
    onSetQualityPreset: (QualityPreset) -> Unit,
    onSetOutputSize: (OutputSize) -> Unit,
    onSetCodec: (VideoCodecOption) -> Unit,
    onSetBitrateOption: (BitrateOption) -> Unit,
    onToggleAllow144: (Boolean) -> Unit,
    onToggleBurnWatermark: (Boolean) -> Unit,
    onStartConversion: () -> Unit,
    onCancelConversion: () -> Unit,
    onSaveToMovies: () -> Unit,
    onDismissError: () -> Unit,
    onDismissBanner: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
        onResult = { uri -> if (uri != null) onVideoPicked(uri) }
    )
    val docPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri -> if (uri != null) onVideoPicked(uri) }
    )

    val scroll = rememberScrollState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 640.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            WorkflowStepperBar(
                activeStage = state.conversionProgress.stage,
                isRunning = state.isConverting,
                isCompleted = state.exportedFile != null && !state.isConverting
            )

            AnimatedVisibility(visible = state.errorMessage != null) {
                state.errorMessage?.let {
                    ErrorNoticeBanner(message = it, onDismiss = onDismissError)
                }
            }

            AnimatedVisibility(visible = state.statusBanner != null) {
                state.statusBanner?.let { banner ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = FlowSuccess.copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, FlowSuccess.copy(alpha = 0.45f)),
                        onClick = onDismissBanner
                    ) {
                        Text(
                            text = banner,
                            style = MaterialTheme.typography.bodyMedium,
                            color = FlowTextPrimary,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            // 1. Source Video Card
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Source Video",
                        style = MaterialTheme.typography.titleMedium,
                        color = FlowTextPrimary
                    )
                    if (state.isInspectingVideo) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = FlowBlue
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))

                if (state.selectedVideo == null) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(FlowSurfaceElevated)
                            .padding(18.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Rounded.Movie,
                                contentDescription = "Select a video",
                                tint = FlowBlue,
                                modifier = Modifier.size(34.dp)
                            )
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = "Choose a video clip to boost to 60–144 fps on-device",
                                style = MaterialTheme.typography.bodyMedium,
                                color = FlowTextSecondary
                            )
                        }
                    }
                } else {
                    VideoMetadataSummary(metadata = state.selectedVideo)
                }

                Spacer(Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            photoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                            )
                        },
                        enabled = !state.isConverting,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = FlowBlue,
                            contentColor = Color.White
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("pick_video_button")
                    ) {
                        Icon(Icons.Rounded.VideoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Pick Video")
                    }

                    OutlinedButton(
                        onClick = { docPicker.launch(arrayOf("video/*")) },
                        enabled = !state.isConverting,
                        border = BorderStroke(1.dp, FlowBorderBright),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("browse_video_button")
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp), tint = FlowTextPrimary)
                        Spacer(Modifier.width(6.dp))
                        Text("Files", color = FlowTextPrimary)
                    }
                }
            }

            // 2. Target FPS & Quality Card
            SectionCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Target Frame Rate",
                        style = MaterialTheme.typography.titleMedium,
                        color = FlowTextPrimary
                    )
                    Text(
                        text = "${state.targetFps} fps",
                        style = MaterialTheme.typography.labelLarge,
                        color = FlowViolet
                    )
                }
                Spacer(Modifier.height(10.dp))

                val supports144 = state.allow144AnyDevice || state.capabilities?.supportsNative144Hz == true
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(60, 90, 120).forEach { fps ->
                        SelectablePill(
                            text = "$fps",
                            subtitle = "fps",
                            selected = !state.isCustomFps && state.targetFps == fps,
                            enabled = !state.isConverting,
                            testTag = "fps_chip_$fps",
                            onClick = { onSelectPresetFps(fps) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    SelectablePill(
                        text = "144",
                        subtitle = if (supports144) "fps" else "140Hz+",
                        selected = !state.isCustomFps && state.targetFps == 144,
                        enabled = !state.isConverting && supports144,
                        testTag = "fps_chip_144",
                        onClick = { onSelectPresetFps(144) },
                        modifier = Modifier.weight(1f)
                    )
                    SelectablePill(
                        text = "Custom",
                        subtitle = if (state.isCustomFps) "${state.customFps}" else "24-240",
                        selected = state.isCustomFps,
                        enabled = !state.isConverting,
                        testTag = "fps_chip_custom",
                        onClick = onSelectCustomFpsMode,
                        modifier = Modifier.weight(1.15f)
                    )
                }

                AnimatedVisibility(visible = state.isCustomFps) {
                    Column(modifier = Modifier.padding(top = 12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Custom FPS (24–240)", style = MaterialTheme.typography.bodyMedium, color = FlowTextSecondary)
                            Text("${state.customFps} fps", style = MaterialTheme.typography.labelLarge, color = FlowTextPrimary)
                        }
                        Slider(
                            value = state.customFps.toFloat(),
                            onValueChange = { onSetCustomFps(it.roundToInt()) },
                            valueRange = 24f..240f,
                            enabled = !state.isConverting,
                            colors = SliderDefaults.colors(
                                thumbColor = FlowViolet,
                                activeTrackColor = FlowBlue
                            ),
                            modifier = Modifier.testTag("custom_fps_slider")
                        )
                    }
                }

                if (state.capabilities?.supportsNative144Hz != true) {
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Allow 144 on any device",
                                style = MaterialTheme.typography.bodyMedium,
                                color = FlowTextPrimary
                            )
                            Text(
                                text = "Display measured at ${state.capabilities?.effectiveRefreshHz?.toInt() ?: 60} Hz",
                                style = MaterialTheme.typography.labelMedium,
                                color = FlowTextMuted
                            )
                        }
                        Switch(
                            checked = state.allow144AnyDevice,
                            onCheckedChange = onToggleAllow144,
                            enabled = !state.isConverting,
                            colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = FlowViolet),
                            modifier = Modifier.testTag("allow_144_switch")
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                Text(
                    text = "Motion Quality Preset",
                    style = MaterialTheme.typography.titleMedium,
                    color = FlowTextPrimary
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
                            enabled = !state.isConverting,
                            testTag = "quality_${preset.name.lowercase()}",
                            onClick = { onSetQualityPreset(preset) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = state.qualityPreset.summary,
                    style = MaterialTheme.typography.bodyMedium,
                    color = FlowTextSecondary
                )
            }

            // 3. Export Settings Card
            SectionCard {
                Text(
                    text = "Output & Encoder",
                    style = MaterialTheme.typography.titleMedium,
                    color = FlowTextPrimary
                )
                Spacer(Modifier.height(10.dp))

                Text("Output Size", style = MaterialTheme.typography.labelMedium, color = FlowTextSecondary)
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutputSize.entries.forEach { size ->
                        SelectablePill(
                            text = size.label,
                            selected = state.outputSize == size,
                            enabled = !state.isConverting,
                            testTag = "size_${size.name.lowercase()}",
                            onClick = { onSetOutputSize(size) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text("Codec", style = MaterialTheme.typography.labelMedium, color = FlowTextSecondary)
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VideoCodecOption.entries.forEach { codec ->
                        val supported = state.capabilities?.codecSupport
                            ?.firstOrNull { it.codec == codec }?.supported ?: true
                        SelectablePill(
                            text = codec.label,
                            subtitle = if (supported) null else "N/A",
                            selected = state.codec == codec,
                            enabled = !state.isConverting && supported,
                            testTag = "codec_${codec.name.lowercase()}",
                            onClick = { onSetCodec(codec) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))
                Text("Bitrate", style = MaterialTheme.typography.labelMedium, color = FlowTextSecondary)
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    BitrateOption.entries.forEach { br ->
                        SelectablePill(
                            text = br.label,
                            selected = state.bitrateOption == br,
                            enabled = !state.isConverting,
                            testTag = "bitrate_${br.name.lowercase()}",
                            onClick = { onSetBitrateOption(br) }
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Burn watermark into exported video",
                            style = MaterialTheme.typography.bodyMedium,
                            color = FlowTextPrimary
                        )
                        Text(
                            text = "Draws bottom-right attribution onto each frame before encoding",
                            style = MaterialTheme.typography.labelMedium,
                            color = FlowTextMuted
                        )
                    }
                    Switch(
                        checked = state.burnWatermark,
                        onCheckedChange = onToggleBurnWatermark,
                        enabled = !state.isConverting,
                        colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = FlowViolet),
                        modifier = Modifier.testTag("burn_watermark_switch")
                    )
                }
            }

            // 4. Convert / Cancel + Progress Card
            if (state.isConverting) {
                SectionCard(borderColor = FlowBlue.copy(alpha = 0.6f)) {
                    val prog = state.conversionProgress
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${prog.stage.title} (${(prog.progress * 100).roundToInt()}%)",
                            style = MaterialTheme.typography.titleMedium,
                            color = FlowTextPrimary
                        )
                        val etaText = prog.etaSeconds?.let { "ETA ${formatSeconds(it)}" } ?: "Estimating..."
                        Text(
                            text = etaText,
                            style = MaterialTheme.typography.labelMedium,
                            color = FlowViolet
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { prog.progress.coerceIn(0f, 1f) },
                        color = FlowBlue,
                        trackColor = FlowSurfaceElevated,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${prog.framesRendered} / ${prog.estimatedTotalFrames} frames",
                            style = MaterialTheme.typography.labelMedium,
                            color = FlowTextSecondary
                        )
                        Text(
                            text = String.format(Locale.US, "Throughput: %.1f fps", prog.currentOutputFps),
                            style = MaterialTheme.typography.labelMedium,
                            color = FlowTextSecondary
                        )
                    }
                    if (prog.statusDetail.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = prog.statusDetail,
                            style = MaterialTheme.typography.bodyMedium,
                            color = FlowTextMuted
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    GradientActionButton(
                        text = "Cancel Conversion",
                        isDanger = true,
                        onClick = onCancelConversion,
                        testTag = "cancel_conversion_button"
                    )
                }
            } else {
                GradientActionButton(
                    text = if (state.selectedVideo == null) "Select a Video to Interpolate" else "Boost to ${state.targetFps} fps",
                    enabled = state.selectedVideo != null && !state.isInspectingVideo,
                    onClick = onStartConversion,
                    testTag = "start_conversion_button"
                )
            }

            // 5. Result Preview + Save & Share
            state.exportedFile?.let { file ->
                ResultPreviewCard(
                    file = file,
                    targetFps = state.targetFps,
                    isSaving = state.isSavingToMovies,
                    savedAlready = state.savedMoviesUri != null,
                    onSave = onSaveToMovies,
                    onShare = {
                        val intent = VideoConverter.buildShareIntent(context, file)
                        context.startActivity(android.content.Intent.createChooser(intent, "Share FlowFrame Video"))
                    }
                )
            }

            Spacer(Modifier.height(8.dp))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VideoMetadataSummary(metadata: VideoMetadata) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(FlowSurfaceElevated)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = metadata.displayName,
            style = MaterialTheme.typography.titleMedium,
            color = FlowTextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            MetaChip("${metadata.displayWidth}×${metadata.displayHeight}")
            MetaChip(String.format(Locale.US, "%.1f fps", metadata.sourceFps))
            MetaChip(formatMs(metadata.durationMs))
            MetaChip(if (metadata.rotationDegrees != 0) "Rot ${metadata.rotationDegrees}°" else "0°")
            MetaChip(if (metadata.hasAudio) "Audio Kept" else "No Audio")
        }
    }
}

@Composable
private fun MetaChip(label: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = FlowBlue.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, FlowBorder)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = FlowTextPrimary,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun ResultPreviewCard(
    file: File,
    targetFps: Int,
    isSaving: Boolean,
    savedAlready: Boolean,
    onSave: () -> Unit,
    onShare: () -> Unit
) {
    SectionCard(borderColor = FlowSuccess.copy(alpha = 0.55f)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Exported Result ($targetFps fps)",
                style = MaterialTheme.typography.titleMedium,
                color = FlowSuccess
            )
            val sizeMb = file.length() / (1024f * 1024f)
            Text(
                text = String.format(Locale.US, "%.1f MB", sizeMb),
                style = MaterialTheme.typography.labelMedium,
                color = FlowTextSecondary
            )
        }
        Spacer(Modifier.height(10.dp))

        AndroidView(
            factory = { ctx ->
                VideoView(ctx).apply {
                    val controller = MediaController(ctx)
                    controller.setAnchorView(this)
                    setMediaController(controller)
                    setVideoPath(file.absolutePath)
                    setOnPreparedListener { mp ->
                        mp.isLooping = true
                        start()
                    }
                }
            },
            update = { view ->
                view.setVideoPath(file.absolutePath)
            },
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.Black)
        )

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Button(
                onClick = onSave,
                enabled = !isSaving && !savedAlready,
                colors = ButtonDefaults.buttonColors(
                    containerColor = FlowSuccess,
                    contentColor = Color.White
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("save_video_button")
            ) {
                Icon(Icons.Rounded.SaveAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (savedAlready) "Saved" else if (isSaving) "Saving..." else "Save")
            }

            OutlinedButton(
                onClick = onShare,
                border = BorderStroke(1.dp, FlowBorderBright),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("share_video_button")
            ) {
                Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp), tint = FlowTextPrimary)
                Spacer(Modifier.width(6.dp))
                Text("Share", color = FlowTextPrimary)
            }
        }
    }
}

private fun formatSeconds(sec: Long): String {
    val s = sec.coerceAtLeast(0L)
    val m = s / 60
    val rem = s % 60
    return if (m > 0) "${m}m ${rem}s" else "${rem}s"
}

private fun formatMs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val m = totalSec / 60
    val s = totalSec % 60
    return String.format(Locale.US, "%d:%02d", m, s)
}
