package com.example.engine

import android.content.Context
import android.hardware.display.DisplayManager
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES30
import android.os.Build
import android.view.Choreographer
import android.view.Display
import com.example.model.CodecSupportInfo
import com.example.model.DeviceCapabilities
import com.example.model.VideoCodecOption
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.math.roundToInt

object CapabilitiesDetector {

    suspend fun detect(context: Context): DeviceCapabilities {
        val displayHz = getDisplayRefreshRate(context)
        val measuredHz = measureRefreshRateWithChoreographer()
        val glProbe = withContext(Dispatchers.Default) { probeOpenGlEs3() }
        val codecInfos = withContext(Dispatchers.Default) { probeEncoders() }

        return DeviceCapabilities(
            hasOpenGlEs3 = glProbe.hasEs3,
            glRenderer = glProbe.renderer,
            hasFloatRenderTargets = glProbe.hasFloatTargets,
            displayRefreshHz = displayHz,
            measuredRefreshHz = measuredHz,
            codecSupport = codecInfos
        )
    }

    fun validateEncoderConfig(
        codec: VideoCodecOption,
        width: Int,
        height: Int,
        targetFps: Int
    ): String? {
        val list = MediaCodecList(MediaCodecList.ALL_CODECS)
        val matchingEncoders = list.codecInfos.filter { info ->
            info.isEncoder && info.supportedTypes.any { it.equals(codec.mimeType, ignoreCase = true) }
        }
        if (matchingEncoders.isEmpty()) {
            return "${codec.label} encoder is not available on this device. Try H.264."
        }

        var maxSupportedW = 0
        var maxSupportedH = 0
        for (info in matchingEncoders) {
            val caps = runCatching { info.getCapabilitiesForType(codec.mimeType) }.getOrNull() ?: continue
            val videoCaps = caps.videoCapabilities ?: continue
            maxSupportedW = maxOf(maxSupportedW, videoCaps.supportedWidths.upper)
            maxSupportedH = maxOf(maxSupportedH, videoCaps.supportedHeights.upper)
            if (videoCaps.areSizeAndRateSupported(width, height, targetFps.toDouble())) {
                return null
            }
            // Some encoders report landscape bounds only; check swapped dims too
            if (videoCaps.areSizeAndRateSupported(height, width, targetFps.toDouble())) {
                return null
            }
        }

        // Check if size alone is supported at lower fps (60fps) to give an actionable message
        val sizeSupportedAt60 = matchingEncoders.any { info ->
            val vc = runCatching { info.getCapabilitiesForType(codec.mimeType) }.getOrNull()?.videoCapabilities
            vc != null && (vc.isSizeSupported(width, height) || vc.isSizeSupported(height, width))
        }

        return if (!sizeSupportedAt60) {
            "${codec.label} encoder rejected ${width}x${height} (max ~${maxSupportedW}x${maxSupportedH}). Try a lower output size like 720p or 1080p."
        } else {
            "${codec.label} encoder reported ${width}x${height} @ ${targetFps} fps is out of range. Try lowering output size (720p/1080p) or target FPS (60/90 fps)."
        }
    }

    private fun getDisplayRefreshRate(context: Context): Float {
        val dm = context.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
        val display = dm?.getDisplay(Display.DEFAULT_DISPLAY) ?: return 60f
        var maxModeHz = display.refreshRate
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            display.supportedModes.forEach { mode ->
                if (mode.refreshRate > maxModeHz) maxModeHz = mode.refreshRate
            }
        }
        return maxModeHz.coerceAtLeast(30f)
    }

    private suspend fun measureRefreshRateWithChoreographer(): Float =
        withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { cont ->
                val choreographer = Choreographer.getInstance()
                val timestamps = ArrayList<Long>(32)
                val callback = object : Choreographer.FrameCallback {
                    override fun doFrame(frameTimeNanos: Long) {
                        timestamps.add(frameTimeNanos)
                        if (timestamps.size >= 25) {
                            val totalNs = timestamps.last() - timestamps.first()
                            val intervals = timestamps.size - 1
                            val hz = if (totalNs > 0 && intervals > 0) {
                                (intervals * 1_000_000_000.0 / totalNs).toFloat()
                            } else {
                                60f
                            }
                            if (cont.isActive) {
                                cont.resume((hz * 10f).roundToInt() / 10f)
                            }
                        } else if (cont.isActive) {
                            choreographer.postFrameCallback(this)
                        }
                    }
                }
                choreographer.postFrameCallback(callback)
                cont.invokeOnCancellation { choreographer.removeFrameCallback(callback) }
            }
        }

    private data class GlProbeResult(
        val hasEs3: Boolean,
        val renderer: String,
        val hasFloatTargets: Boolean
    )

    private fun probeOpenGlEs3(): GlProbeResult {
        var display: EGLDisplay = EGL14.EGL_NO_DISPLAY
        var context: EGLContext = EGL14.EGL_NO_CONTEXT
        var surface: EGLSurface = EGL14.EGL_NO_SURFACE
        return try {
            display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
            if (display == EGL14.EGL_NO_DISPLAY) return GlProbeResult(false, "Unavailable", false)
            val version = IntArray(2)
            if (!EGL14.eglInitialize(display, version, 0, version, 1)) {
                return GlProbeResult(false, "EGL Init Failed", false)
            }
            val attribList = intArrayOf(
                EGL14.EGL_RED_SIZE, 8,
                EGL14.EGL_GREEN_SIZE, 8,
                EGL14.EGL_BLUE_SIZE, 8,
                EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, 0x0040, // EGL_OPENGL_ES3_BIT_KHR
                EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_NONE
            )
            val configs = arrayOfNulls<EGLConfig>(1)
            val numConfigs = IntArray(1)
            if (!EGL14.eglChooseConfig(display, attribList, 0, configs, 0, 1, numConfigs, 0) || numConfigs[0] == 0) {
                return GlProbeResult(false, "No ES3 Config", false)
            }
            val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
            context = EGL14.eglCreateContext(display, configs[0], EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
            if (context == EGL14.EGL_NO_CONTEXT) {
                return GlProbeResult(false, "No ES3 Context", false)
            }
            val pbufferAttribs = intArrayOf(EGL14.EGL_WIDTH, 16, EGL14.EGL_HEIGHT, 16, EGL14.EGL_NONE)
            surface = EGL14.eglCreatePbufferSurface(display, configs[0], pbufferAttribs, 0)
            EGL14.eglMakeCurrent(display, surface, surface, context)

            val renderer = GLES30.glGetString(GLES30.GL_RENDERER).orEmpty().ifBlank { "OpenGL ES 3.0 GPU" }
            val ext = GLES30.glGetString(GLES30.GL_EXTENSIONS).orEmpty()
            val hasFloat = ext.contains("GL_EXT_color_buffer_float") ||
                ext.contains("GL_EXT_color_buffer_half_float")
            GlProbeResult(true, renderer, hasFloat)
        } catch (_: Throwable) {
            GlProbeResult(false, "Probe Error", false)
        } finally {
            if (display != EGL14.EGL_NO_DISPLAY) {
                EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
                if (surface != EGL14.EGL_NO_SURFACE) EGL14.eglDestroySurface(display, surface)
                if (context != EGL14.EGL_NO_CONTEXT) EGL14.eglDestroyContext(display, context)
                EGL14.eglTerminate(display)
            }
        }
    }

    private fun probeEncoders(): List<CodecSupportInfo> {
        val allCodecs = MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos
        return VideoCodecOption.entries.map { option ->
            val encoders = allCodecs.filter { info ->
                info.isEncoder && info.supportedTypes.any { it.equals(option.mimeType, ignoreCase = true) }
            }
            val best = encoders.maxByOrNull { info ->
                val isHw = isHardwareCodec(info)
                val vc = runCatching { info.getCapabilitiesForType(option.mimeType) }.getOrNull()?.videoCapabilities
                val score120 = if (vc?.areSizeAndRateSupported(1920, 1080, 120.0) == true) 2 else 0
                (if (isHw) 10 else 0) + score120
            }
            if (best == null) {
                CodecSupportInfo(
                    codec = option,
                    supported = false,
                    encoderName = null,
                    isHardware = false,
                    maxWidth = 0,
                    maxHeight = 0,
                    supports1080p120 = false,
                    supports1080p144 = false
                )
            } else {
                val vc = runCatching { best.getCapabilitiesForType(option.mimeType) }.getOrNull()?.videoCapabilities
                val s120 = vc?.let {
                    it.areSizeAndRateSupported(1920, 1080, 120.0) || it.areSizeAndRateSupported(1080, 1920, 120.0)
                } == true
                val s144 = vc?.let {
                    it.areSizeAndRateSupported(1920, 1080, 144.0) || it.areSizeAndRateSupported(1080, 1920, 144.0)
                } == true
                CodecSupportInfo(
                    codec = option,
                    supported = true,
                    encoderName = best.name,
                    isHardware = isHardwareCodec(best),
                    maxWidth = vc?.supportedWidths?.upper ?: 1920,
                    maxHeight = vc?.supportedHeights?.upper ?: 1080,
                    supports1080p120 = s120,
                    supports1080p144 = s144
                )
            }
        }
    }

    private fun isHardwareCodec(info: MediaCodecInfo): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            info.isHardwareAccelerated
        } else {
            val lower = info.name.lowercase()
            !lower.startsWith("omx.google.") && !lower.startsWith("c2.android.")
        }
    }
}
