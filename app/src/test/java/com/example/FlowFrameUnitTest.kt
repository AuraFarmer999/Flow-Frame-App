package com.example

import com.example.brand.Brand
import com.example.model.QualityPreset
import com.example.model.WorkflowStage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FlowFrameUnitTest {

    @Test
    fun `brand watermark constant matches specification`() {
        assertEquals("MADE BY ABDUL RAHMAN SHAKEEL AHMAD", Brand.WATERMARK_FULL)
    }

    @Test
    fun `quality presets progress in pyramid depth and anti-ghosting strictness`() {
        assertTrue(QualityPreset.FAST.pyramidLevels < QualityPreset.BALANCED.pyramidLevels)
        assertTrue(QualityPreset.BALANCED.pyramidLevels < QualityPreset.HIGH.pyramidLevels)
        assertTrue(QualityPreset.HIGH.ghostThreshold < QualityPreset.FAST.ghostThreshold)
    }

    @Test
    fun `workflow contains all five stages in order`() {
        val names = WorkflowStage.entries.map { it.shortTitle }
        assertEquals(listOf("Load", "Decode", "Interpolate", "Encode", "Save"), names)
    }
}
