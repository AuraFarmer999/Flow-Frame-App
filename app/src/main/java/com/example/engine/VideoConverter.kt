package com.example.engine

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.SurfaceTexture
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.media.MediaMuxer
import android.net.Uri
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.HandlerThread
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.view.Surface
import androidx.core.content.FileProvider
import com.example.model.BitrateOption
import com.example.model.ConversionProgress
import com.example.model.OutputSize
import com.example.model.QualityPreset
import com.example.model.VideoCodecOption
import com.example.model.VideoMetadata
import com.example.model.WorkflowStage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.roundToInt

object VideoConverter {

    suspend fun inspectVideo(context: Context, uri: Uri): VideoMetadata =
        withContext(Dispatchers.IO) {
            val displayName = resolveDisplayName(context, uri)
            val retriever = MediaMetadataRetriever()
            val extractor = MediaExtractor()
            try {
                retriever.setDataSource(context, uri)
                val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull() ?: 0L
                val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                    ?.toIntOrNull() ?: 0
                val retWidth = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                    ?.toIntOrNull() ?: 0
                val retHeight = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                    ?.toIntOrNull() ?: 0
                val captureFps = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CAPTURE_FRAMERATE)
                        ?.toFloatOrNull()
                } else null

                extractor.setDataSource(context, uri, null)
                var videoTrackIdx = -1
                var videoFormat: MediaFormat? = null
                var audioMime: String? = null
                for (i in 0 until extractor.trackCount) {
                    val fmt = extractor.getTrackFormat(i)
                    val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                    if (mime.startsWith("video/") && videoTrackIdx == -1) {
                        videoTrackIdx = i
                        videoFormat = fmt
                    } else if (mime.startsWith("audio/") && audioMime == null) {
                        audioMime = mime
                    }
                }

                val width = videoFormat?.getIntOrNull(MediaFormat.KEY_WIDTH) ?: retWidth
                val height = videoFormat?.getIntOrNull(MediaFormat.KEY_HEIGHT) ?: retHeight
                val formatFps = videoFormat?.getFloatOrIntAsFloat(MediaFormat.KEY_FRAME_RATE)
                val measuredFps = if (formatFps == null && videoTrackIdx >= 0) {
                    estimateFpsFromSamples(extractor, videoTrackIdx)
                } else null

                val sourceFps = (formatFps ?: captureFps ?: measuredFps ?: 30f).coerceIn(1f, 240f)
                val videoMime = videoFormat?.getString(MediaFormat.KEY_MIME) ?: "video/avc"

                VideoMetadata(
                    uri = uri,
                    displayName = displayName,
                    width = max(2, width),
                    height = max(2, height),
                    rotationDegrees = rotation,
                    durationMs = durationMs,
                    sourceFps = sourceFps,
                    videoMime = videoMime,
                    hasAudio = audioMime != null,
                    audioMime = audioMime
                )
            } finally {
                runCatching { extractor.release() }
                runCatching { retriever.release() }
            }
        }

    suspend fun convertVideo(
        context: Context,
        metadata: VideoMetadata,
        targetFps: Int,
        preset: QualityPreset,
        outputSize: OutputSize,
        codec: VideoCodecOption,
        bitrateOption: BitrateOption,
        burnWatermark: Boolean,
        onProgress: (ConversionProgress) -> Unit
    ): File = withContext(Dispatchers.Default) {
        val startMs = System.currentTimeMillis()
        onProgress(
            ConversionProgress(
                stage = WorkflowStage.LOAD,
                progress = 0.02f,
                statusDetail = "Inspecting tracks and validating ${codec.label} encoder..."
            )
        )

        val (outW, outH) = computeTargetDimensions(metadata.width, metadata.height, outputSize)
        val validationError = CapabilitiesDetector.validateEncoderConfig(codec, outW, outH, targetFps)
        if (validationError != null) {
            throw IllegalArgumentException(validationError)
        }

        val outDir = File(context.cacheDir, "flowframe").apply { mkdirs() }
        val baseName = metadata.displayName.substringBeforeLast('.').ifBlank { "flowframe" }
        val outFile = File(outDir, "${baseName}_${targetFps}fps_${System.currentTimeMillis()}.mp4")

        val bitrate = bitrateOption.bps ?: estimateAutoBitrate(outW, outH, targetFps)
        val estTotalFrames = max(1, ((metadata.durationMs / 1000.0) * targetFps).roundToInt())

        val videoExtractor = MediaExtractor()
        var audioExtractor: MediaExtractor? = null
        var decoder: MediaCodec? = null
        var encoder: MediaCodec? = null
        var muxer: MediaMuxer? = null
        var eglSurface: EglEncoderSurface? = null
        var motionEngine: MotionEngine? = null
        var surfaceTexture: SurfaceTexture? = null
        var decoderSurface: Surface? = null
        var stThread: HandlerThread? = null

        var oesTexId = 0
        var prevTexId = 0
        var prevFboId = 0
        var currTexId = 0
        var currFboId = 0

        try {
            videoExtractor.setDataSource(context, metadata.uri, null)
            var videoTrackIdx = -1
            var videoFormat: MediaFormat? = null
            var audioTrackIdx = -1
            var audioFormat: MediaFormat? = null

            for (i in 0 until videoExtractor.trackCount) {
                val fmt = videoExtractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/") && videoTrackIdx == -1) {
                    videoTrackIdx = i
                    videoFormat = fmt
                } else if (mime.startsWith("audio/") && audioTrackIdx == -1) {
                    audioTrackIdx = i
                    audioFormat = fmt
                }
            }

            if (videoTrackIdx == -1 || videoFormat == null) {
                throw IllegalStateException("No video track found in selected file.")
            }
            videoExtractor.selectTrack(videoTrackIdx)

            // Configure encoder
            val encFormat = MediaFormat.createVideoFormat(codec.mimeType, outW, outH).apply {
                setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrate)
                setInteger(MediaFormat.KEY_FRAME_RATE, targetFps)
                setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
            }
            encoder = MediaCodec.createEncoderByType(codec.mimeType)
            encoder.configure(encFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            val encoderInputSurface = encoder.createInputSurface()
            encoder.start()

            // Set up offscreen EGL + MotionEngine on current worker thread
            eglSurface = EglEncoderSurface(encoderInputSurface)
            motionEngine = MotionEngine().apply {
                init()
                ensureSize(outW, outH, preset.pyramidLevels)
            }

            val oesArr = IntArray(1)
            GLES30.glGenTextures(1, oesArr, 0)
            oesTexId = oesArr[0]
            GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexId)
            GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

            val prevPair = motionEngine.createRgbaTextureTarget(outW, outH)
            prevTexId = prevPair.first
            prevFboId = prevPair.second

            val currPair = motionEngine.createRgbaTextureTarget(outW, outH)
            currTexId = currPair.first
            currFboId = currPair.second

            stThread = HandlerThread("FlowFrameST").apply { start() }
            val frameAvailable = Semaphore(0)
            surfaceTexture = SurfaceTexture(oesTexId).apply {
                setDefaultBufferSize(metadata.width, metadata.height)
                setOnFrameAvailableListener({ frameAvailable.release() }, Handler(stThread.looper))
            }
            decoderSurface = Surface(surfaceTexture)

            val inputMime = videoFormat.getString(MediaFormat.KEY_MIME)!!
            decoder = MediaCodec.createDecoderByType(inputMime)
            decoder.configure(videoFormat, decoderSurface, null, 0)
            decoder.start()

            // Configure MediaMuxer (MP4 container; keep orientation hint & AAC audio if compatible)
            muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            if (metadata.rotationDegrees != 0) {
                muxer.setOrientationHint(metadata.rotationDegrees)
            }

            val copyAudio = audioTrackIdx >= 0 && audioFormat != null && isMp4AudioCompatible(audioFormat)
            var muxerAudioTrack = -1
            if (copyAudio) {
                muxerAudioTrack = muxer.addTrack(audioFormat!!)
            }

            var muxerVideoTrack = -1
            var muxerStarted = false

            val decInfo = MediaCodec.BufferInfo()
            val encInfo = MediaCodec.BufferInfo()
            val texMatrix = FloatArray(16)

            var decoderInputDone = false
            var decoderOutputDone = false
            var encoderOutputDone = false
            var encoderSignaledEos = false

            var hasPrevFrame = false
            var prevPtsUs = -1L
            val stepUs = 1_000_000.0 / targetFps.toDouble()
            var nextOutFrameIndex = 0L
            var renderedFrames = 0

            val durationUs = max(1L, metadata.durationMs * 1000L)
            var lastUiReportMs = 0L

            onProgress(
                ConversionProgress(
                    stage = WorkflowStage.DECODE,
                    progress = 0.05f,
                    estimatedTotalFrames = estTotalFrames,
                    statusDetail = "Decoding & estimating GPU block motion..."
                )
            )

            while (!encoderOutputDone) {
                currentCoroutineContext().ensureActive()

                // 1. Feed decoder input (with backpressure)
                if (!decoderInputDone) {
                    val inIdx = decoder.dequeueInputBuffer(5_000)
                    if (inIdx >= 0) {
                        val buf = decoder.getInputBuffer(inIdx)!!
                        val sampleSize = videoExtractor.readSampleData(buf, 0)
                        if (sampleSize < 0) {
                            decoder.queueInputBuffer(
                                inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM
                            )
                            decoderInputDone = true
                        } else {
                            val ptsUs = videoExtractor.sampleTime
                            decoder.queueInputBuffer(inIdx, 0, sampleSize, ptsUs, 0)
                            videoExtractor.advance()
                        }
                    }
                }

                // 2. Drain decoder output -> SurfaceTexture -> MotionEngine -> Encoder Surface
                if (!decoderOutputDone) {
                    val outIdx = decoder.dequeueOutputBuffer(decInfo, 5_000)
                    when {
                        outIdx >= 0 -> {
                            val doRender = decInfo.size > 0 &&
                                (decInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0
                            decoder.releaseOutputBuffer(outIdx, doRender)

                            if (doRender) {
                                if (frameAvailable.tryAcquire(1_500, TimeUnit.MILLISECONDS)) {
                                    // Drain any coalesced signals
                                    while (frameAvailable.tryAcquire()) { /* drain */ }
                                    surfaceTexture.updateTexImage()
                                    surfaceTexture.getTransformMatrix(texMatrix)

                                    val currPtsUs = decInfo.presentationTimeUs
                                    motionEngine.blitOesToTarget(
                                        oesTexId, texMatrix, currFboId, outW, outH
                                    )

                                    if (!hasPrevFrame) {
                                        // Emit initial frame at t = 0
                                        motionEngine.renderPassthrough(
                                            currTexId, burnWatermark, flipY = false,
                                            targetFbo = 0, outWidth = outW, outHeight = outH
                                        )
                                        eglSurface.setPresentationTime(currPtsUs * 1000L)
                                        eglSurface.swapBuffers()
                                        renderedFrames++
                                        nextOutFrameIndex = 1L

                                        // Swap curr -> prev
                                        val tmpTex = prevTexId; val tmpFbo = prevFboId
                                        prevTexId = currTexId; prevFboId = currFboId
                                        currTexId = tmpTex; currFboId = tmpFbo
                                        prevPtsUs = currPtsUs
                                        hasPrevFrame = true
                                    } else if (currPtsUs > prevPtsUs) {
                                        motionEngine.invalidateMotion()
                                        val spanUs = (currPtsUs - prevPtsUs).toDouble()

                                        while (true) {
                                            currentCoroutineContext().ensureActive()
                                            val targetPtsUs = (nextOutFrameIndex * stepUs).roundToInt().toLong()
                                            if (targetPtsUs > currPtsUs) break

                                            val alpha = ((targetPtsUs - prevPtsUs).toDouble() / spanUs)
                                                .toFloat()
                                                .coerceIn(0f, 1f)

                                            if (alpha <= 0.01f) {
                                                motionEngine.renderPassthrough(
                                                    prevTexId, burnWatermark, flipY = false,
                                                    targetFbo = 0, outWidth = outW, outHeight = outH
                                                )
                                            } else if (alpha >= 0.99f) {
                                                motionEngine.renderPassthrough(
                                                    currTexId, burnWatermark, flipY = false,
                                                    targetFbo = 0, outWidth = outW, outHeight = outH
                                                )
                                            } else {
                                                motionEngine.renderInterpolated(
                                                    prevTexId, currTexId, alpha, preset,
                                                    burnWatermark, flipY = false,
                                                    targetFbo = 0, outWidth = outW, outHeight = outH
                                                )
                                            }

                                            eglSurface.setPresentationTime(targetPtsUs * 1000L)
                                            eglSurface.swapBuffers()
                                            renderedFrames++
                                            nextOutFrameIndex++

                                            // Drain encoder each emitted frame to prevent surface queue stall
                                            val drainRes = drainEncoder(
                                                encoder, encInfo, muxer, muxerVideoTrack, muxerStarted
                                            ) { newTrack ->
                                                muxerVideoTrack = newTrack
                                                muxer.start()
                                                muxerStarted = true
                                            }
                                            if (drainRes) encoderOutputDone = true
                                        }

                                        val tmpTex = prevTexId; val tmpFbo = prevFboId
                                        prevTexId = currTexId; prevFboId = currFboId
                                        currTexId = tmpTex; currFboId = tmpFbo
                                        prevPtsUs = currPtsUs
                                    }

                                    val nowMs = System.currentTimeMillis()
                                    if (nowMs - lastUiReportMs >= 160L) {
                                        lastUiReportMs = nowMs
                                        val frac = (currPtsUs.toFloat() / durationUs.toFloat()).coerceIn(0.05f, 0.92f)
                                        val elapsedSec = max(0.2f, (nowMs - startMs) / 1000f)
                                        val procFps = renderedFrames / elapsedSec
                                        val etaSec = ((1f - frac) / max(0.01f, frac) * elapsedSec).toLong()
                                        onProgress(
                                            ConversionProgress(
                                                stage = WorkflowStage.INTERPOLATE,
                                                progress = frac,
                                                framesRendered = renderedFrames,
                                                estimatedTotalFrames = max(renderedFrames, estTotalFrames),
                                                currentOutputFps = procFps,
                                                etaSeconds = etaSec,
                                                statusDetail = "Interpolating $renderedFrames frames @ ${targetFps} fps (${preset.label})"
                                            )
                                        )
                                    }
                                }
                            }

                            if ((decInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                decoderOutputDone = true
                                if (!encoderSignaledEos) {
                                    encoder.signalEndOfInputStream()
                                    encoderSignaledEos = true
                                    onProgress(
                                        ConversionProgress(
                                            stage = WorkflowStage.ENCODE,
                                            progress = 0.93f,
                                            framesRendered = renderedFrames,
                                            estimatedTotalFrames = renderedFrames,
                                            statusDetail = "Flushing ${codec.label} encoder stream..."
                                        )
                                    )
                                }
                            }
                        }
                    }
                }

                // 3. Drain encoder output
                val eos = drainEncoder(
                    encoder, encInfo, muxer, muxerVideoTrack, muxerStarted
                ) { newTrack ->
                    muxerVideoTrack = newTrack
                    muxer.start()
                    muxerStarted = true
                }
                if (eos) encoderOutputDone = true
            }

            // 4. Copy AAC audio untouched if present and muxer started
            if (copyAudio && muxerStarted && muxerAudioTrack >= 0) {
                onProgress(
                    ConversionProgress(
                        stage = WorkflowStage.SAVE,
                        progress = 0.96f,
                        framesRendered = renderedFrames,
                        estimatedTotalFrames = renderedFrames,
                        statusDetail = "Copying original audio track untouched..."
                    )
                )
                audioExtractor = MediaExtractor().apply {
                    setDataSource(context, metadata.uri, null)
                    selectTrack(audioTrackIdx)
                }
                val maxAudioBuf = audioFormat!!.getIntOrNull(MediaFormat.KEY_MAX_INPUT_SIZE)
                    ?.coerceAtLeast(256 * 1024) ?: (256 * 1024)
                val audioBuf = ByteBuffer.allocateDirect(maxAudioBuf)
                val audioInfo = MediaCodec.BufferInfo()
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val size = audioExtractor.readSampleData(audioBuf, 0)
                    if (size < 0) break
                    audioInfo.offset = 0
                    audioInfo.size = size
                    audioInfo.presentationTimeUs = audioExtractor.sampleTime
                    audioInfo.flags = audioExtractor.sampleFlags
                    muxer.writeSampleData(muxerAudioTrack, audioBuf, audioInfo)
                    audioExtractor.advance()
                }
            }

            onProgress(
                ConversionProgress(
                    stage = WorkflowStage.SAVE,
                    progress = 1f,
                    framesRendered = renderedFrames,
                    estimatedTotalFrames = renderedFrames,
                    currentOutputFps = renderedFrames / max(0.2f, (System.currentTimeMillis() - startMs) / 1000f),
                    etaSeconds = 0L,
                    statusDetail = "Done! Exported $renderedFrames frames at $targetFps fps."
                )
            )
            outFile
        } catch (t: Throwable) {
            runCatching { outFile.delete() }
            if (t is CancellationException) throw t
            throw IllegalStateException(
                "Conversion failed: ${t.localizedMessage ?: "Unsupported video/codec settings"}",
                t
            )
        } finally {
            runCatching { decoder?.stop(); decoder?.release() }
            runCatching { encoder?.stop(); encoder?.release() }
            runCatching { muxer?.stop(); muxer?.release() }
            runCatching { videoExtractor.release() }
            runCatching { audioExtractor?.release() }
            runCatching {
                eglSurface?.makeCurrent()
                motionEngine?.deleteTextureAndFbo(prevTexId, prevFboId)
                motionEngine?.deleteTextureAndFbo(currTexId, currFboId)
                if (oesTexId != 0) GLES30.glDeleteTextures(1, intArrayOf(oesTexId), 0)
                motionEngine?.release()
            }
            runCatching { eglSurface?.release() }
            runCatching { decoderSurface?.release() }
            runCatching { surfaceTexture?.release() }
            runCatching { stThread?.quitSafely() }
        }
    }

    private fun drainEncoder(
        encoder: MediaCodec,
        encInfo: MediaCodec.BufferInfo,
        muxer: MediaMuxer,
        muxerVideoTrack: Int,
        muxerStarted: Boolean,
        onFormatChanged: (Int) -> Unit
    ): Boolean {
        var sawEos = false
        while (true) {
            val idx = encoder.dequeueOutputBuffer(encInfo, 2_000)
            when {
                idx == MediaCodec.INFO_TRY_AGAIN_LATER -> break
                idx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                    if (!muxerStarted) {
                        val newTrack = muxer.addTrack(encoder.outputFormat)
                        onFormatChanged(newTrack)
                    }
                }
                idx >= 0 -> {
                    val outBuf = encoder.getOutputBuffer(idx)
                    if (outBuf != null && (encInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && encInfo.size > 0) {
                        if (muxerStarted && muxerVideoTrack >= 0) {
                            outBuf.position(encInfo.offset)
                            outBuf.limit(encInfo.offset + encInfo.size)
                            muxer.writeSampleData(muxerVideoTrack, outBuf, encInfo)
                        }
                    }
                    encoder.releaseOutputBuffer(idx, false)
                    if ((encInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                        sawEos = true
                        break
                    }
                }
            }
        }
        return sawEos
    }

    suspend fun saveToMovies(context: Context, sourceFile: File): Uri =
        withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, sourceFile.name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(
                        MediaStore.Video.Media.RELATIVE_PATH,
                        "${Environment.DIRECTORY_MOVIES}/FlowFrame"
                    )
                    put(MediaStore.Video.Media.IS_PENDING, 1)
                }
            }
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Could not create entry in Movies/FlowFrame")
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(out)
                }
            } ?: throw IllegalStateException("Failed to write video file to MediaStore")

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val update = ContentValues().apply {
                    put(MediaStore.Video.Media.IS_PENDING, 0)
                }
                resolver.update(uri, update, null, null)
            }
            uri
        }

    fun buildShareIntent(context: Context, file: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        return Intent(Intent.ACTION_SEND).apply {
            type = "video/mp4"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    private fun computeTargetDimensions(
        srcW: Int,
        srcH: Int,
        outputSize: OutputSize
    ): Pair<Int, Int> {
        val maxShort = outputSize.maxShortSide
        if (maxShort == null) {
            return alignEven(srcW) to alignEven(srcH)
        }
        val shortSide = minOf(srcW, srcH)
        if (shortSide <= maxShort) {
            return alignEven(srcW) to alignEven(srcH)
        }
        val scale = maxShort.toFloat() / shortSide.toFloat()
        val w = align16((srcW * scale).roundToInt())
        val h = align16((srcH * scale).roundToInt())
        return max(16, w) to max(16, h)
    }

    private fun alignEven(v: Int): Int = max(2, v and 1.inv())
    private fun align16(v: Int): Int = max(16, ((v + 8) / 16) * 16)

    private fun estimateAutoBitrate(w: Int, h: Int, fps: Int): Int {
        val pixels = w.toLong() * h.toLong()
        val base = when {
            pixels >= 3840L * 2160L -> 36_000_000L
            pixels >= 1920L * 1080L -> 16_000_000L
            pixels >= 1280L * 720L -> 9_000_000L
            else -> 5_000_000L
        }
        val fpsScale = (fps / 60f).coerceIn(0.8f, 2.2f)
        return (base * fpsScale).toInt().coerceIn(3_000_000, 60_000_000)
    }

    private fun isMp4AudioCompatible(format: MediaFormat): Boolean {
        val mime = format.getString(MediaFormat.KEY_MIME).orEmpty().lowercase()
        return mime == MediaFormat.MIMETYPE_AUDIO_AAC || mime.contains("mp4a")
    }

    private fun estimateFpsFromSamples(extractor: MediaExtractor, trackIndex: Int): Float? {
        return runCatching {
            extractor.selectTrack(trackIndex)
            val times = ArrayList<Long>(16)
            var count = 0
            while (count < 16) {
                val t = extractor.sampleTime
                if (t < 0) break
                times.add(t)
                if (!extractor.advance()) break
                count++
            }
            extractor.unselectTrack(trackIndex)
            if (times.size >= 4) {
                val spanUs = times.last() - times.first()
                if (spanUs > 0) ((times.size - 1) * 1_000_000.0 / spanUs).toFloat() else null
            } else null
        }.getOrNull()
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = cursor.getString(idx)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "video.mp4"
    }

    private fun MediaFormat.getIntOrNull(key: String): Int? =
        if (containsKey(key)) runCatching { getInteger(key) }.getOrNull() else null

    private fun MediaFormat.getFloatOrIntAsFloat(key: String): Float? {
        if (!containsKey(key)) return null
        return runCatching { getFloat(key) }.getOrNull()
            ?: runCatching { getInteger(key).toFloat() }.getOrNull()
    }
}
