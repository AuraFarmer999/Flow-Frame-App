package com.example.engine

import android.content.Context
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.view.Surface
import com.example.model.QualityPreset
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.max

data class LiveHudStats(
    val renderFps: Float = 0f,
    val sourceFps: Float = 30f,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isPlaying: Boolean = false,
    val isInterpolating: Boolean = true,
    val errorMessage: String? = null
)

/**
 * Real-time GPU interpolation player powered by GLSurfaceView + MediaExtractor + MediaCodec + MotionEngine.
 * Decodes source video frames on a background decoder thread, uploads to prev/curr FBO textures,
 * and renders smooth interpolated frames at the display refresh rate with live ON/OFF toggle.
 */
class LivePlaySurfaceView(context: Context) : GLSurfaceView(context) {

    private val renderer = LivePlayRenderer(context.applicationContext)

    init {
        setEGLContextClientVersion(3)
        setRenderer(renderer)
        renderMode = RENDERMODE_CONTINUOUSLY
    }

    fun loadVideo(uri: Uri, sourceFps: Float, durationMs: Long) {
        renderer.loadVideo(uri, sourceFps, durationMs)
    }

    fun setPlaying(playing: Boolean) {
        renderer.setPlaying(playing)
    }

    fun setInterpolationEnabled(enabled: Boolean) {
        renderer.setInterpolationEnabled(enabled)
    }

    fun setQualityPreset(preset: QualityPreset) {
        renderer.setQualityPreset(preset)
    }

    fun seekTo(positionMs: Long) {
        renderer.seekTo(positionMs)
    }

    fun setOnStatsListener(listener: (LiveHudStats) -> Unit) {
        renderer.onStats = listener
    }

    fun releasePlayer() {
        renderer.stopAndRelease()
    }

    private class LivePlayRenderer(private val context: Context) : Renderer {

        @Volatile var onStats: ((LiveHudStats) -> Unit)? = null

        private val motionEngine = MotionEngine()
        private var oesTexId = 0
        private var prevTexId = 0
        private var prevFboId = 0
        private var currTexId = 0
        private var currFboId = 0
        private var frameW = 0
        private var frameH = 0
        private var viewW = 1
        private var viewH = 1

        private var surfaceTexture: SurfaceTexture? = null
        private var decoderSurface: Surface? = null
        private val newFrameAvailable = AtomicBoolean(false)

        private val currentUri = AtomicReference<Uri?>(null)
        private val pendingSeekMs = AtomicLong(-1L)
        private val isPlaying = AtomicBoolean(false)
        private val interpolateOn = AtomicBoolean(true)
        private val presetRef = AtomicReference(QualityPreset.BALANCED)
        private val workerStop = AtomicBoolean(false)
        private var decoderThread: Thread? = null

        @Volatile private var sourceFps = 30f
        @Volatile private var durationMs = 0L
        @Volatile private var currentPosMs = 0L
        @Volatile private var prevFramePtsUs = -1L
        @Volatile private var currFramePtsUs = -1L
        @Volatile private var currFrameWallNs = 0L
        @Volatile private var hasPrev = false
        @Volatile private var hasCurr = false
        @Volatile private var lastError: String? = null

        private val texMatrix = FloatArray(16)
        private var fpsWindowStartNs = System.nanoTime()
        private var fpsFrameCount = 0
        private var lastStatsDispatchNs = 0L
        private var measuredRenderFps = 0f

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            motionEngine.init()
            val arr = IntArray(1)
            GLES30.glGenTextures(1, arr, 0)
            oesTexId = arr[0]
            GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexId)
            GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

            surfaceTexture = SurfaceTexture(oesTexId).apply {
                setOnFrameAvailableListener {
                    newFrameAvailable.set(true)
                }
            }
            decoderSurface = Surface(surfaceTexture)

            currentUri.get()?.let { uri ->
                startDecoderThread(uri)
            }
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            viewW = max(1, width)
            viewH = max(1, height)
        }

        override fun onDrawFrame(gl: GL10?) {
            val nowNs = System.nanoTime()
            fpsFrameCount++
            val elapsedNs = nowNs - fpsWindowStartNs
            if (elapsedNs >= 500_000_000L) {
                measuredRenderFps = (fpsFrameCount * 1_000_000_000.0 / elapsedNs).toFloat()
                fpsFrameCount = 0
                fpsWindowStartNs = nowNs
            }

            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
            GLES30.glViewport(0, 0, viewW, viewH)
            GLES30.glClearColor(0.043f, 0.051f, 0.071f, 1f)
            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)

            val st = surfaceTexture
            if (st != null && newFrameAvailable.compareAndSet(true, false)) {
                runCatching {
                    st.updateTexImage()
                    st.getTransformMatrix(texMatrix)
                    val ptsUs = st.timestamp / 1000L
                    if (frameW > 0 && frameH > 0) {
                        ensureTargets(frameW, frameH)
                        if (hasCurr) {
                            // Rotate curr -> prev
                            val tmpTex = prevTexId; val tmpFbo = prevFboId
                            prevTexId = currTexId; prevFboId = currFboId
                            currTexId = tmpTex; currFboId = tmpFbo
                            prevFramePtsUs = currFramePtsUs
                            hasPrev = true
                        }
                        motionEngine.blitOesToTarget(oesTexId, texMatrix, currFboId, frameW, frameH)
                        motionEngine.invalidateMotion()
                        currFramePtsUs = ptsUs
                        currFrameWallNs = nowNs
                        hasCurr = true
                    }
                }
            }

            if (hasCurr && frameW > 0 && frameH > 0) {
                val (vpX, vpY, vpW, vpH) = computeFitViewport(frameW, frameH, viewW, viewH)
                GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)
                GLES30.glViewport(vpX, vpY, vpW, vpH)

                val useInterp = interpolateOn.get() && hasPrev && isPlaying.get()
                if (useInterp && currFramePtsUs > prevFramePtsUs) {
                    val frameSpanNs = ((currFramePtsUs - prevFramePtsUs).coerceIn(4_000L, 120_000L)) * 1000.0
                    val alpha = ((nowNs - currFrameWallNs) / frameSpanNs).toFloat().coerceIn(0f, 1f)
                    motionEngine.renderInterpolated(
                        prevRgbaTex = prevTexId,
                        currRgbaTex = currTexId,
                        alpha = alpha,
                        preset = presetRef.get(),
                        burnWatermark = false,
                        flipY = false,
                        targetFbo = 0,
                        outWidth = vpW,
                        outHeight = vpH
                    )
                } else {
                    motionEngine.renderPassthrough(
                        texId = currTexId,
                        burnWatermark = false,
                        flipY = false,
                        targetFbo = 0,
                        outWidth = vpW,
                        outHeight = vpH
                    )
                }
                GLES30.glViewport(0, 0, viewW, viewH)
            }

            if (nowNs - lastStatsDispatchNs >= 150_000_000L) {
                lastStatsDispatchNs = nowNs
                onStats?.invoke(
                    LiveHudStats(
                        renderFps = measuredRenderFps,
                        sourceFps = sourceFps,
                        positionMs = currentPosMs,
                        durationMs = durationMs,
                        isPlaying = isPlaying.get(),
                        isInterpolating = interpolateOn.get(),
                        errorMessage = lastError
                    )
                )
            }
        }

        fun loadVideo(uri: Uri, srcFps: Float, durMs: Long) {
            stopDecoderThread()
            currentUri.set(uri)
            sourceFps = srcFps
            durationMs = durMs
            currentPosMs = 0L
            hasPrev = false
            hasCurr = false
            lastError = null
            isPlaying.set(true)
            if (decoderSurface != null) {
                startDecoderThread(uri)
            }
        }

        fun setPlaying(playing: Boolean) {
            isPlaying.set(playing)
        }

        fun setInterpolationEnabled(enabled: Boolean) {
            interpolateOn.set(enabled)
        }

        fun setQualityPreset(preset: QualityPreset) {
            presetRef.set(preset)
        }

        fun seekTo(positionMs: Long) {
            pendingSeekMs.set(positionMs.coerceAtLeast(0L))
        }

        fun stopAndRelease() {
            stopDecoderThread()
            runCatching { decoderSurface?.release() }
            runCatching { surfaceTexture?.release() }
            decoderSurface = null
            surfaceTexture = null
            motionEngine.release()
        }

        private fun ensureTargets(w: Int, h: Int) {
            if (prevTexId != 0 && currTexId != 0) {
                motionEngine.ensureSize(w, h, presetRef.get().pyramidLevels)
                return
            }
            motionEngine.ensureSize(w, h, 4)
            val p = motionEngine.createRgbaTextureTarget(w, h)
            prevTexId = p.first
            prevFboId = p.second
            val c = motionEngine.createRgbaTextureTarget(w, h)
            currTexId = c.first
            currFboId = c.second
        }

        private fun stopDecoderThread() {
            workerStop.set(true)
            decoderThread?.interrupt()
            runCatching { decoderThread?.join(500) }
            decoderThread = null
            workerStop.set(false)
        }

        private fun startDecoderThread(uri: Uri) {
            val outSurface = decoderSurface ?: return
            workerStop.set(false)
            decoderThread = Thread({
                val extractor = MediaExtractor()
                var decoder: MediaCodec? = null
                try {
                    extractor.setDataSource(context, uri, null)
                    var videoTrack = -1
                    var format: MediaFormat? = null
                    for (i in 0 until extractor.trackCount) {
                        val fmt = extractor.getTrackFormat(i)
                        if (fmt.getString(MediaFormat.KEY_MIME).orEmpty().startsWith("video/")) {
                            videoTrack = i
                            format = fmt
                            break
                        }
                    }
                    if (videoTrack == -1 || format == null) {
                        lastError = "No video track available for Live Play."
                        return@Thread
                    }
                    extractor.selectTrack(videoTrack)

                    val rawW = if (format.containsKey(MediaFormat.KEY_WIDTH)) format.getInteger(MediaFormat.KEY_WIDTH) else 1280
                    val rawH = if (format.containsKey(MediaFormat.KEY_HEIGHT)) format.getInteger(MediaFormat.KEY_HEIGHT) else 720
                    // Cap live decode buffer analysis size at 960p for responsive 60-120fps shader playback
                    val scale = if (minOf(rawW, rawH) > 720) 720f / minOf(rawW, rawH).toFloat() else 1f
                    frameW = max(16, (rawW * scale).toInt() and 1.inv())
                    frameH = max(16, (rawH * scale).toInt() and 1.inv())

                    val mime = format.getString(MediaFormat.KEY_MIME)!!
                    decoder = MediaCodec.createDecoderByType(mime)
                    decoder.configure(format, outSurface, null, 0)
                    decoder.start()

                    val info = MediaCodec.BufferInfo()
                    var inputEos = false
                    var baseMediaPtsUs = -1L
                    var baseWallNs = 0L

                    while (!workerStop.get() && !Thread.currentThread().isInterrupted) {
                        val seekReq = pendingSeekMs.getAndSet(-1L)
                        if (seekReq >= 0L) {
                            extractor.seekTo(seekReq * 1000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                            decoder.flush()
                            inputEos = false
                            baseMediaPtsUs = -1L
                            hasPrev = false
                            currentPosMs = seekReq
                        }

                        if (!isPlaying.get()) {
                            Thread.sleep(30)
                            continue
                        }

                        if (!inputEos) {
                            val inIdx = decoder.dequeueInputBuffer(4_000)
                            if (inIdx >= 0) {
                                val buf = decoder.getInputBuffer(inIdx)!!
                                val size = extractor.readSampleData(buf, 0)
                                if (size < 0) {
                                    decoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    inputEos = true
                                } else {
                                    decoder.queueInputBuffer(inIdx, 0, size, extractor.sampleTime, 0)
                                    extractor.advance()
                                }
                            }
                        }

                        val outIdx = decoder.dequeueOutputBuffer(info, 4_000)
                        if (outIdx >= 0) {
                            val ptsUs = info.presentationTimeUs
                            if (baseMediaPtsUs < 0L || ptsUs < baseMediaPtsUs) {
                                baseMediaPtsUs = ptsUs
                                baseWallNs = System.nanoTime()
                            } else {
                                val targetWallNs = baseWallNs + (ptsUs - baseMediaPtsUs) * 1000L
                                val waitMs = (targetWallNs - System.nanoTime()) / 1_000_000L
                                if (waitMs in 1..250) {
                                    Thread.sleep(waitMs)
                                } else if (waitMs > 250) {
                                    baseMediaPtsUs = ptsUs
                                    baseWallNs = System.nanoTime()
                                }
                            }

                            val render = info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                            decoder.releaseOutputBuffer(outIdx, render)
                            if (render) {
                                currentPosMs = ptsUs / 1000L
                            }

                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                // Loop smoothly back to start
                                extractor.seekTo(0L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                                decoder.flush()
                                inputEos = false
                                baseMediaPtsUs = -1L
                            }
                        }
                    }
                } catch (_: InterruptedException) {
                    // Clean shutdown
                } catch (t: Throwable) {
                    lastError = "Live Play decoder error: ${t.localizedMessage ?: "Unsupported video"}"
                } finally {
                    runCatching { decoder?.stop(); decoder?.release() }
                    runCatching { extractor.release() }
                }
            }, "FlowFrameLiveDecoder").apply { start() }
        }

        private fun computeFitViewport(
            srcW: Int,
            srcH: Int,
            dstW: Int,
            dstH: Int
        ): IntArray {
            val srcAspect = srcW.toFloat() / max(1, srcH).toFloat()
            val dstAspect = dstW.toFloat() / max(1, dstH).toFloat()
            return if (srcAspect > dstAspect) {
                val h = (dstW / srcAspect).toInt().coerceAtLeast(1)
                val y = (dstH - h) / 2
                intArrayOf(0, y, dstW, h)
            } else {
                val w = (dstH * srcAspect).toInt().coerceAtLeast(1)
                val x = (dstW - w) / 2
                intArrayOf(x, 0, w, dstH)
            }
        }
    }
}
