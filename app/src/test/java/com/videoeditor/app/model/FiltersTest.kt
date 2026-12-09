package com.videoeditor.app.model

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Every filter is checked against what it should do to real colours. */
class FiltersTest {
    private val skin = floatArrayOf(0.85f, 0.62f, 0.5f)
    private val sky = floatArrayOf(0.35f, 0.55f, 0.9f)
    private val grey = floatArrayOf(0.5f, 0.5f, 0.5f)
    private val black = floatArrayOf(0f, 0f, 0f)

    private fun apply(id: String, c: FloatArray, strength: Float = 1f, adjust: Adjustments = Adjustments()) =
        Filters.apply(Filters.matrix(id, strength, adjust), c[0], c[1], c[2])

    private fun saturation(c: FloatArray) = c.max() - c.min()
    private fun luma(c: FloatArray) = 0.2126f * c[0] + 0.7152f * c[1] + 0.0722f * c[2]

    @Test fun noneChangesNothing() {
        for (c in listOf(skin, sky, grey, black)) assertArrayEquals(c, apply(Filters.NONE, c), 1e-5f)
        assertTrue(Filters.isIdentity(Filters.NONE, 1f, Adjustments()))
    }

    @Test fun everyPresetActuallyChangesTheImage() {
        Filters.presets.filter { it.id != Filters.NONE }.forEach { preset ->
            val changed = listOf(skin, sky, grey).any { c -> apply(preset.id, c).zip(c.toList()).any { (a, b) -> abs(a - b) > 0.01f } }
            assertTrue("${preset.name} should change colours", changed)
        }
    }

    @Test fun blackAndWhiteAndNoirRemoveColour() {
        for (id in listOf("bw", "noir")) for (c in listOf(skin, sky)) assertTrue(id, saturation(apply(id, c)) < 0.001f)
    }

    @Test fun vividAndPopIncreaseSaturation() {
        for (id in listOf("vivid", "pop", "drama")) assertTrue(id, saturation(apply(id, sky)) > saturation(sky))
    }

    @Test fun warmAndGoldenShiftTowardsOrange_coolTowardsBlue() {
        fun warmth(c: FloatArray) = c[0] - c[2]
        for (id in listOf("warm", "golden")) assertTrue(id, warmth(apply(id, grey)) > 0.05f)
        assertTrue(warmth(apply("cool", grey)) < -0.05f)
    }

    @Test fun sepiaTintsGreyBrown() {
        val c = apply("sepia", grey)
        assertTrue(c[0] > c[1] && c[1] > c[2])
    }

    @Test fun fadeLiftsBlacks() {
        for (id in listOf("fade", "vintage", "film", "dreamy")) assertTrue(id, luma(apply(id, black)) > 0.03f)
    }

    @Test fun strengthBlendsTowardsOriginal() {
        val full = apply("bw", sky)
        val half = apply("bw", sky, 0.5f)
        for (i in 0..2) assertEquals((sky[i] + full[i]) / 2, half[i], 1e-4f)
    }

    @Test fun adjustmentsMoveInTheRightDirection() {
        assertTrue(luma(apply(Filters.NONE, grey, adjust = Adjustments(brightness = 0.5f))) > luma(grey))
        assertTrue(luma(apply(Filters.NONE, grey, adjust = Adjustments(brightness = -0.5f))) < luma(grey))
        assertTrue(saturation(apply(Filters.NONE, sky, adjust = Adjustments(saturation = -1f))) < 0.001f)
        val warmSkin = floatArrayOf(0.85f, 0.62f, 0.3f)
        val contrast = apply(Filters.NONE, warmSkin, adjust = Adjustments(contrast = 0.5f))
        assertTrue(contrast[0] > warmSkin[0] && contrast[2] < warmSkin[2]) // brights brighter, darks darker
        assertTrue(apply(Filters.NONE, grey, adjust = Adjustments(warmth = 1f)).let { it[0] > it[2] })
        assertTrue(apply(Filters.NONE, grey, adjust = Adjustments(tint = 1f)).let { it[1] < it[0] })
    }

    @Test fun matrixMultiplyAppliesRightThenLeft() {
        val brighter = Filters.lookMatrix(Filters.Look(brightness = 0.1f))
        val gray = Filters.lookMatrix(Filters.Look(saturation = 0f))
        val both = Filters.multiply(brighter, gray)
        val step = Filters.apply(gray, sky[0], sky[1], sky[2]).let { Filters.apply(brighter, it[0], it[1], it[2]) }
        assertArrayEquals(step, Filters.apply(both, sky[0], sky[1], sky[2]), 1e-5f)
    }
}
