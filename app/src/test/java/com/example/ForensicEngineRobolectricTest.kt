package com.example

import android.graphics.Bitmap
import android.graphics.Color
import com.example.engine.ForensicImageProcessor
import com.example.model.DvrPreset
import com.example.model.OutputResolution
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ForensicEngineRobolectricTest {

    @Test
    fun `target dimensions match 360p 760p and 1080p aspect ratio`() {
        val (w360, h360) = ForensicImageProcessor.computeTargetDimensions(1600, 900, OutputResolution.R360P)
        assertEquals(640, w360)
        assertEquals(360, h360)

        val (w760, h760) = ForensicImageProcessor.computeTargetDimensions(1600, 900, OutputResolution.R760P)
        assertEquals(760, h760)
        assertTrue(w760 in 1340..1360)

        val (w1080, h1080) = ForensicImageProcessor.computeTargetDimensions(1600, 900, OutputResolution.R1080P)
        assertEquals(1920, w1080)
        assertEquals(1080, h1080)
    }

    @Test
    fun `enhanceBitmap processes synthetic DVR bitmap with deinterlace and sharpen`() = runTest {
        val src = Bitmap.createBitmap(120, 90, Bitmap.Config.ARGB_8888)
        for (y in 0 until 90) {
            for (x in 0 until 120) {
                val base = if ((x in 30..80) && (y in 20..60)) 180 else 45
                val comb = if (y % 2 == 0) 15 else -15
                val v = (base + comb).coerceIn(0, 255)
                src.setPixel(x, y, Color.rgb(v, v, v))
            }
        }

        val (enhanced, pixels) = ForensicImageProcessor.enhanceBitmap(
            source = src,
            resolution = OutputResolution.R360P,
            params = DvrPreset.DVR_DEINTERLACE.defaultParams
        )

        assertEquals(360, enhanced.height)
        assertEquals(480, enhanced.width)
        assertEquals(480 * 360, pixels.size)
        src.recycle()
        enhanced.recycle()
    }

    @Test
    fun `fuseReferenceImages combines multiple frames cleanly`() = runTest {
        val primary = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)
        primary.eraseColor(Color.rgb(90, 100, 110))
        val ref1 = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)
        ref1.eraseColor(Color.rgb(94, 102, 112))
        val ref2 = Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888)
        ref2.eraseColor(Color.rgb(88, 98, 108))

        val fused = ForensicImageProcessor.fuseReferenceImages(primary, listOf(ref1, ref2))
        assertEquals(64, fused.width)
        assertEquals(48, fused.height)
        primary.recycle()
        ref1.recycle()
        ref2.recycle()
        fused.recycle()
    }

    @Test
    fun `estimateImageDurationMs scales with resolution and references`() {
        val estLow = ForensicImageProcessor.estimateImageDurationMs(640, 360, 1, DvrPreset.BALANCED.defaultParams)
        val estHigh = ForensicImageProcessor.estimateImageDurationMs(3840, 2160, 4, DvrPreset.DVR_DEINTERLACE.defaultParams)
        assertTrue(estLow >= 350L)
        assertTrue(estHigh > estLow)
    }
}
