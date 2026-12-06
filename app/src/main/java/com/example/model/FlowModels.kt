package com.example.model

import android.media.MediaFormat
import android.net.Uri

enum class QualityPreset(
    val label: String,
    val pyramidLevels: Int,
    val searchRadius: Int,
    val smoothnessPenalty: Float,
    val ghostThreshold: Float,
    val subpixelRefine: Boolean,
    val summary: String
) {
    FAST(
        label = "Fast",
        pyramidLevels = 2,
        searchRadius = 2,
        smoothnessPenalty = 0.015f,
        ghostThreshold = 0.17f,
        subpixelRefine = false,
        summary = "2 pyramid levels · 8x8 SAD · Quick GPU pass"
    ),
    BALANCED(
        label = "Balanced",
        pyramidLevels = 3,
        searchRadius = 3,
        smoothnessPenalty = 0.025f,
        ghostThreshold = 0.13f,
        subpixelRefine = true,
        summary = "3 pyramid levels · Subpixel refine · Recommended"
    ),
    HIGH(
        label = "High",
        pyramidLevels = 4,
        searchRadius = 4,
        smoothnessPenalty = 0.036f,
        ghostThreshold = 0.10f,
        subpixelRefine = true,
        summary = "4 pyramid levels · Wide search · Strict anti-ghosting"
    )
}

enum class OutputSize(
    val label: String,
    val maxShortSide: Int?
) {
    ORIGINAL("Original", null),
    P1080("1080p", 1080),
    P720("720p", 720)
}

enum class VideoCodecOption(
    val label: String,
    val mimeType: String
) {
    H264("H.264", MediaFormat.MIMETYPE_VIDEO_AVC),
    HEVC("HEVC", MediaFormat.MIMETYPE_VIDEO_HEVC),
    VP9("VP9", MediaFormat.MIMETYPE_VIDEO_VP9)
}

enum class BitrateOption(
    val label: String,
    val bps: Int?
) {
    AUTO("Auto", null),
    MBPS_8("8 Mbps", 8_000_000),
    MBPS_16("16 Mbps", 16_000_000),
    MBPS_24("24 Mbps", 24_000_000),
    MBPS_40("40 Mbps", 40_000_000)
}

enum class WorkflowStage(
    val index: Int,
    val title: String,
    val shortTitle: String,
    val description: String
) {
    LOAD(
        index = 0,
        title = "Load & Demux",
        shortTitle = "Load",
        description = "MediaExtractor inspects video track, rotation metadata, FPS, and AAC audio."
    ),
    DECODE(
        index = 1,
        title = "Hardware Decode",
        shortTitle = "Decode",
        description = "MediaCodec decodes frames directly into GPU SurfaceTexture with queue pacing."
    ),
    INTERPOLATE(
        index = 2,
        title = "GPU Motion Warp",
        shortTitle = "Interpolate",
        description = "OpenGL ES 3.0 computes coarse-to-fine 8x8 SAD flow + anti-ghosting warp."
    ),
    ENCODE(
        index = 3,
        title = "Hardware Encode",
        shortTitle = "Encode",
        description = "EGL Surface feeds MediaCodec encoder at target FPS with exact PTS timestamps."
    ),
    SAVE(
        index = 4,
        title = "Mux & Save",
        shortTitle = "Save",
        description = "MediaMuxer copies AAC audio untouched, preserves rotation, and exports MP4."
    )
}

data class VideoMetadata(
    val uri: Uri,
    val displayName: String,
    val width: Int,
    val height: Int,
    val rotationDegrees: Int,
    val durationMs: Long,
    val sourceFps: Float,
    val videoMime: String,
    val hasAudio: Boolean,
    val audioMime: String?
) {
    val displayWidth: Int get() = if (rotationDegrees == 90 || rotationDegrees == 270) height else width
    val displayHeight: Int get() = if (rotationDegrees == 90 || rotationDegrees == 270) width else height
}

data class ConversionProgress(
    val stage: WorkflowStage = WorkflowStage.LOAD,
    val progress: Float = 0f,
    val framesRendered: Int = 0,
    val estimatedTotalFrames: Int = 0,
    val currentOutputFps: Float = 0f,
    val etaSeconds: Long? = null,
    val statusDetail: String = ""
)

data class CodecSupportInfo(
    val codec: VideoCodecOption,
    val supported: Boolean,
    val encoderName: String?,
    val isHardware: Boolean,
    val maxWidth: Int,
    val maxHeight: Int,
    val supports1080p120: Boolean,
    val supports1080p144: Boolean
)

data class DeviceCapabilities(
    val hasOpenGlEs3: Boolean,
    val glRenderer: String,
    val hasFloatRenderTargets: Boolean,
    val displayRefreshHz: Float,
    val measuredRefreshHz: Float,
    val codecSupport: List<CodecSupportInfo>
) {
    val effectiveRefreshHz: Float
        get() = maxOf(displayRefreshHz, measuredRefreshHz)

    val supportsNative144Hz: Boolean
        get() = effectiveRefreshHz >= 140f
}
