package com.example.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLUtils
import com.example.brand.Brand
import com.example.model.QualityPreset
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.ceil
import kotlin.math.max

/**
 * OpenGL ES 3.0 hierarchical block-motion estimation & bidirectional motion-compensated warp engine.
 * Works both on offscreen EGL encoder surfaces and onscreen GLSurfaceView for Live Play.
 */
class MotionEngine {

    private data class FrameTarget(
        val texId: Int,
        val fboId: Int,
        val width: Int,
        val height: Int
    )

    private var quadVao = 0
    private var quadVbo = 0

    private var oesProgram = 0
    private var lumaExtractProgram = 0
    private var downsampleLumaProgram = 0
    private var motionEstProgram = 0
    private var interpolateProgram = 0
    private var passthroughProgram = 0

    private var useFloatTargets = false

    private var frameWidth = 0
    private var frameHeight = 0

    private var prevLumaPyramid: List<FrameTarget> = emptyList()
    private var currLumaPyramid: List<FrameTarget> = emptyList()
    private var flowPyramid: List<FrameTarget> = emptyList()

    private var watermarkTexId = 0
    private var watermarkWidth = 0
    private var watermarkHeight = 0

    private var motionComputedForPair = false

    fun init() {
        val extensions = GLES30.glGetString(GLES30.GL_EXTENSIONS).orEmpty()
        useFloatTargets = extensions.contains("GL_EXT_color_buffer_float") ||
            extensions.contains("GL_EXT_color_buffer_half_float")

        setupQuad()

        oesProgram = buildProgram(MotionShaders.QUAD_VERTEX_SHADER, MotionShaders.OES_TO_RGBA_FRAGMENT_SHADER)
        lumaExtractProgram = buildProgram(MotionShaders.QUAD_VERTEX_SHADER, MotionShaders.LUMA_EXTRACT_FRAGMENT_SHADER)
        downsampleLumaProgram = buildProgram(MotionShaders.QUAD_VERTEX_SHADER, MotionShaders.DOWNSAMPLE_LUMA_FRAGMENT_SHADER)
        motionEstProgram = buildProgram(MotionShaders.QUAD_VERTEX_SHADER, MotionShaders.MOTION_ESTIMATION_FRAGMENT_SHADER)
        interpolateProgram = buildProgram(MotionShaders.QUAD_VERTEX_SHADER, MotionShaders.INTERPOLATE_WARP_FRAGMENT_SHADER)
        passthroughProgram = buildProgram(MotionShaders.QUAD_VERTEX_SHADER, MotionShaders.PASSTHROUGH_FRAGMENT_SHADER)

        watermarkTexId = createWatermarkTexture()
    }

    fun supportsFloatRenderTargets(): Boolean = useFloatTargets

    fun ensureSize(width: Int, height: Int, levels: Int = 4) {
        if (width <= 0 || height <= 0) return
        if (width == frameWidth && height == frameHeight && prevLumaPyramid.size >= levels) return

        releasePyramids()
        frameWidth = width
        frameHeight = height

        val prevLumas = mutableListOf<FrameTarget>()
        val currLumas = mutableListOf<FrameTarget>()
        val flows = mutableListOf<FrameTarget>()

        var w = max(16, width)
        var h = max(16, height)
        for (level in 0 until levels) {
            prevLumas += createTarget(w, h, isFloat = false)
            currLumas += createTarget(w, h, isFloat = false)
            val flowW = max(4, ceil(w / 8.0).toInt())
            val flowH = max(4, ceil(h / 8.0).toInt())
            flows += createTarget(flowW, flowH, isFloat = useFloatTargets)
            w = max(16, w / 2)
            h = max(16, h / 2)
        }

        prevLumaPyramid = prevLumas
        currLumaPyramid = currLumas
        flowPyramid = flows
        motionComputedForPair = false
    }

    fun invalidateMotion() {
        motionComputedForPair = false
    }

    fun createRgbaTextureTarget(width: Int, height: Int): Pair<Int, Int> {
        val target = createTarget(width, height, isFloat = false)
        return target.texId to target.fboId
    }

    fun deleteTextureAndFbo(texId: Int, fboId: Int) {
        if (fboId != 0) GLES30.glDeleteFramebuffers(1, intArrayOf(fboId), 0)
        if (texId != 0) GLES30.glDeleteTextures(1, intArrayOf(texId), 0)
    }

    fun blitOesToTarget(
        oesTexId: Int,
        texMatrix: FloatArray,
        targetFbo: Int,
        width: Int,
        height: Int
    ) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, targetFbo)
        GLES30.glViewport(0, 0, width, height)
        GLES30.glUseProgram(oesProgram)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, oesTexId)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(oesProgram, "uOesTex"), 0)
        GLES30.glUniformMatrix4fv(
            GLES30.glGetUniformLocation(oesProgram, "uTexMatrix"),
            1,
            false,
            texMatrix,
            0
        )

        drawQuad()
    }

    fun estimateMotion(
        prevRgbaTex: Int,
        currRgbaTex: Int,
        preset: QualityPreset
    ) {
        val levels = preset.pyramidLevels.coerceIn(1, flowPyramid.size)
        if (levels == 0 || prevLumaPyramid.isEmpty()) return

        // 1. Build luma pyramids for prev & curr frames
        buildLumaPyramid(prevRgbaTex, prevLumaPyramid, levels)
        buildLumaPyramid(currRgbaTex, currLumaPyramid, levels)

        // 2. Coarse-to-fine 8x8 SAD block motion estimation
        val maxDisp = 36f
        for (level in (levels - 1) downTo 0) {
            val prevLuma = prevLumaPyramid[level]
            val currLuma = currLumaPyramid[level]
            val flowTarget = flowPyramid[level]
            val hasParent = level < levels - 1
            val parentFlow = if (hasParent) flowPyramid[level + 1] else null

            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, flowTarget.fboId)
            GLES30.glViewport(0, 0, flowTarget.width, flowTarget.height)
            GLES30.glUseProgram(motionEstProgram)

            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, prevLuma.texId)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(motionEstProgram, "uPrevLuma"), 0)

            GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, currLuma.texId)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(motionEstProgram, "uCurrLuma"), 1)

            GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, parentFlow?.texId ?: flowTarget.texId)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(motionEstProgram, "uParentFlow"), 2)

            GLES30.glUniform1i(
                GLES30.glGetUniformLocation(motionEstProgram, "uHasParent"),
                if (hasParent) 1 else 0
            )
            GLES30.glUniform1i(
                GLES30.glGetUniformLocation(motionEstProgram, "uUseFloatTarget"),
                if (useFloatTargets) 1 else 0
            )
            GLES30.glUniform2f(
                GLES30.glGetUniformLocation(motionEstProgram, "uLumaTexel"),
                1f / prevLuma.width,
                1f / prevLuma.height
            )
            GLES30.glUniform2f(
                GLES30.glGetUniformLocation(motionEstProgram, "uParentTexel"),
                if (parentFlow != null) 1f / parentFlow.width else 0f,
                if (parentFlow != null) 1f / parentFlow.height else 0f
            )
            GLES30.glUniform1i(
                GLES30.glGetUniformLocation(motionEstProgram, "uSearchRadius"),
                preset.searchRadius
            )
            GLES30.glUniform1f(
                GLES30.glGetUniformLocation(motionEstProgram, "uSmoothnessPenalty"),
                preset.smoothnessPenalty
            )
            GLES30.glUniform1f(
                GLES30.glGetUniformLocation(motionEstProgram, "uMaxDisp"),
                maxDisp
            )
            GLES30.glUniform1i(
                GLES30.glGetUniformLocation(motionEstProgram, "uSubpixelRefine"),
                if (preset.subpixelRefine && level == 0) 1 else 0
            )

            drawQuad()
        }

        motionComputedForPair = true
    }

    fun renderInterpolated(
        prevRgbaTex: Int,
        currRgbaTex: Int,
        alpha: Float,
        preset: QualityPreset,
        burnWatermark: Boolean,
        flipY: Boolean,
        targetFbo: Int,
        outWidth: Int,
        outHeight: Int
    ) {
        if (!motionComputedForPair) {
            estimateMotion(prevRgbaTex, currRgbaTex, preset)
        }

        val finestFlow = flowPyramid.firstOrNull()
        if (finestFlow == null) {
            renderPassthrough(currRgbaTex, burnWatermark, flipY, targetFbo, outWidth, outHeight)
            return
        }

        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, targetFbo)
        GLES30.glViewport(0, 0, outWidth, outHeight)
        GLES30.glUseProgram(interpolateProgram)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, prevRgbaTex)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(interpolateProgram, "uPrevTex"), 0)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, currRgbaTex)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(interpolateProgram, "uCurrTex"), 1)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE2)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, finestFlow.texId)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(interpolateProgram, "uFlowTex"), 2)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE3)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, watermarkTexId)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(interpolateProgram, "uWatermarkTex"), 3)

        GLES30.glUniform1i(
            GLES30.glGetUniformLocation(interpolateProgram, "uUseFloatTarget"),
            if (useFloatTargets) 1 else 0
        )
        GLES30.glUniform1f(GLES30.glGetUniformLocation(interpolateProgram, "uMaxDisp"), 36f)
        GLES30.glUniform2f(
            GLES30.glGetUniformLocation(interpolateProgram, "uFrameTexel"),
            1f / max(1, frameWidth),
            1f / max(1, frameHeight)
        )
        GLES30.glUniform2f(
            GLES30.glGetUniformLocation(interpolateProgram, "uFlowTexel"),
            1f / finestFlow.width,
            1f / finestFlow.height
        )
        GLES30.glUniform1f(GLES30.glGetUniformLocation(interpolateProgram, "uAlpha"), alpha.coerceIn(0f, 1f))
        GLES30.glUniform1f(
            GLES30.glGetUniformLocation(interpolateProgram, "uGhostThreshold"),
            preset.ghostThreshold
        )
        GLES30.glUniform1i(
            GLES30.glGetUniformLocation(interpolateProgram, "uFlipY"),
            if (flipY) 1 else 0
        )
        GLES30.glUniform1i(
            GLES30.glGetUniformLocation(interpolateProgram, "uBurnWatermark"),
            if (burnWatermark) 1 else 0
        )
        setWatermarkRectUniform(interpolateProgram, outWidth, outHeight)

        drawQuad()
    }

    fun renderPassthrough(
        texId: Int,
        burnWatermark: Boolean,
        flipY: Boolean,
        targetFbo: Int,
        outWidth: Int,
        outHeight: Int
    ) {
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, targetFbo)
        GLES30.glViewport(0, 0, outWidth, outHeight)
        GLES30.glUseProgram(passthroughProgram)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(passthroughProgram, "uTex"), 0)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE1)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, watermarkTexId)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(passthroughProgram, "uWatermarkTex"), 1)

        GLES30.glUniform1i(
            GLES30.glGetUniformLocation(passthroughProgram, "uFlipY"),
            if (flipY) 1 else 0
        )
        GLES30.glUniform1i(
            GLES30.glGetUniformLocation(passthroughProgram, "uBurnWatermark"),
            if (burnWatermark) 1 else 0
        )
        setWatermarkRectUniform(passthroughProgram, outWidth, outHeight)

        drawQuad()
    }

    private fun setWatermarkRectUniform(program: Int, outWidth: Int, outHeight: Int) {
        val wNorm = (outWidth * 0.42f).coerceIn(180f, outWidth * 0.65f) / max(1, outWidth).toFloat()
        val aspect = watermarkHeight.toFloat() / max(1, watermarkWidth).toFloat()
        val hNorm = wNorm * aspect * (outWidth.toFloat() / max(1, outHeight).toFloat())
        val marginX = 0.025f
        val marginY = 0.03f
        val x = (1f - wNorm - marginX).coerceAtLeast(0.05f)
        val y = marginY
        GLES30.glUniform4f(
            GLES30.glGetUniformLocation(program, "uWatermarkRect"),
            x, y, wNorm, hNorm
        )
    }

    private fun buildLumaPyramid(srcRgbaTex: Int, pyramid: List<FrameTarget>, levels: Int) {
        val level0 = pyramid[0]
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, level0.fboId)
        GLES30.glViewport(0, 0, level0.width, level0.height)
        GLES30.glUseProgram(lumaExtractProgram)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, srcRgbaTex)
        GLES30.glUniform1i(GLES30.glGetUniformLocation(lumaExtractProgram, "uSrcTex"), 0)
        GLES30.glUniform2f(
            GLES30.glGetUniformLocation(lumaExtractProgram, "uSrcTexel"),
            1f / max(1, frameWidth),
            1f / max(1, frameHeight)
        )
        drawQuad()

        for (i in 1 until levels) {
            val prev = pyramid[i - 1]
            val curr = pyramid[i]
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, curr.fboId)
            GLES30.glViewport(0, 0, curr.width, curr.height)
            GLES30.glUseProgram(downsampleLumaProgram)

            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, prev.texId)
            GLES30.glUniform1i(GLES30.glGetUniformLocation(downsampleLumaProgram, "uSrcTex"), 0)
            GLES30.glUniform2f(
                GLES30.glGetUniformLocation(downsampleLumaProgram, "uSrcTexel"),
                1f / prev.width,
                1f / prev.height
            )
            drawQuad()
        }
    }

    private fun setupQuad() {
        val vertices = floatArrayOf(
            -1f, -1f, 0f, 0f,
             1f, -1f, 1f, 0f,
            -1f,  1f, 0f, 1f,
             1f,  1f, 1f, 1f
        )
        val buffer: FloatBuffer = ByteBuffer.allocateDirect(vertices.size * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .put(vertices)
        buffer.position(0)

        val vaoArr = IntArray(1)
        val vboArr = IntArray(1)
        GLES30.glGenVertexArrays(1, vaoArr, 0)
        GLES30.glGenBuffers(1, vboArr, 0)
        quadVao = vaoArr[0]
        quadVbo = vboArr[0]

        GLES30.glBindVertexArray(quadVao)
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, quadVbo)
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, vertices.size * 4, buffer, GLES30.GL_STATIC_DRAW)

        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 16, 0)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 16, 8)
        GLES30.glBindVertexArray(0)
    }

    private fun drawQuad() {
        GLES30.glBindVertexArray(quadVao)
        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glBindVertexArray(0)
    }

    private fun createTarget(width: Int, height: Int, isFloat: Boolean): FrameTarget {
        val texArr = IntArray(1)
        GLES30.glGenTextures(1, texArr, 0)
        val texId = texArr[0]

        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

        if (isFloat) {
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA16F,
                width, height, 0, GLES30.GL_RGBA, GLES30.GL_HALF_FLOAT, null
            )
        } else {
            GLES30.glTexImage2D(
                GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8,
                width, height, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null
            )
        }

        val fboArr = IntArray(1)
        GLES30.glGenFramebuffers(1, fboArr, 0)
        val fboId = fboArr[0]
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboId)
        GLES30.glFramebufferTexture2D(
            GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0,
            GLES30.GL_TEXTURE_2D, texId, 0
        )
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0)

        return FrameTarget(texId, fboId, width, height)
    }

    private fun createWatermarkTexture(): Int {
        val w = 720
        val h = 64
        watermarkWidth = w
        watermarkHeight = h
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.TRANSPARENT)

        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 24f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            letterSpacing = 0.14f
            textAlign = Paint.Align.RIGHT
            setShadowLayer(4f, 0f, 2f, Color.argb(200, 0, 0, 0))
            shader = LinearGradient(
                140f, 0f, w.toFloat(), 0f,
                Color.argb(220, 148, 163, 184),
                Color.argb(235, 139, 92, 246),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawText(Brand.WATERMARK_FULL, w - 12f, h - 20f, textPaint)

        val texArr = IntArray(1)
        GLES30.glGenTextures(1, texArr, 0)
        val texId = texArr[0]
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texId)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)
        GLUtils.texImage2D(GLES30.GL_TEXTURE_2D, 0, bitmap, 0)
        bitmap.recycle()
        return texId
    }

    private fun buildProgram(vertexSrc: String, fragmentSrc: String): Int {
        val vs = compileShader(GLES30.GL_VERTEX_SHADER, vertexSrc)
        val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fragmentSrc)
        val prog = GLES30.glCreateProgram()
        GLES30.glAttachShader(prog, vs)
        GLES30.glAttachShader(prog, fs)
        GLES30.glLinkProgram(prog)
        val status = IntArray(1)
        GLES30.glGetProgramiv(prog, GLES30.GL_LINK_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES30.glGetProgramInfoLog(prog)
            GLES30.glDeleteProgram(prog)
            throw IllegalStateException("GL link error: $log")
        }
        GLES30.glDeleteShader(vs)
        GLES30.glDeleteShader(fs)
        return prog
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES30.glCreateShader(type)
        GLES30.glShaderSource(shader, src)
        GLES30.glCompileShader(shader)
        val status = IntArray(1)
        GLES30.glGetShaderiv(shader, GLES30.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES30.glGetShaderInfoLog(shader)
            GLES30.glDeleteShader(shader)
            throw IllegalStateException("GL shader compile error: $log")
        }
        return shader
    }

    private fun releasePyramids() {
        (prevLumaPyramid + currLumaPyramid + flowPyramid).forEach { target ->
            GLES30.glDeleteFramebuffers(1, intArrayOf(target.fboId), 0)
            GLES30.glDeleteTextures(1, intArrayOf(target.texId), 0)
        }
        prevLumaPyramid = emptyList()
        currLumaPyramid = emptyList()
        flowPyramid = emptyList()
    }

    fun release() {
        releasePyramids()
        if (watermarkTexId != 0) GLES30.glDeleteTextures(1, intArrayOf(watermarkTexId), 0)
        if (quadVbo != 0) GLES30.glDeleteBuffers(1, intArrayOf(quadVbo), 0)
        if (quadVao != 0) GLES30.glDeleteVertexArrays(1, intArrayOf(quadVao), 0)
        listOf(
            oesProgram, lumaExtractProgram, downsampleLumaProgram,
            motionEstProgram, interpolateProgram, passthroughProgram
        ).filter { it != 0 }.forEach { GLES30.glDeleteProgram(it) }
    }
}
