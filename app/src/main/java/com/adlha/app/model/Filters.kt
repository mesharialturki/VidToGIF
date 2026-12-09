package com.adlha.app.model

/**
 * Colour looks. Every filter and adjustment becomes one 4×4 colour matrix that the GPU applies to
 * each pixel: `out.rgb = M * (r, g, b, 1)`. Matrices are column-major, as OpenGL expects; the last
 * column holds a constant offset.
 *
 * Pure Kotlin (no Android types), so the maths is unit-tested on the JVM.
 */
object Filters {
    const val NONE = "none"

    /** Parameters of a look; 1 / 0 means "unchanged". */
    data class Look(
        val saturation: Float = 1f,
        val contrast: Float = 1f,
        val brightness: Float = 0f,
        val warmth: Float = 0f,
        val tint: Float = 0f,
        val sepia: Float = 0f,
        val fade: Float = 0f,
    )

    data class Preset(val id: String, val name: String, val look: Look)

    val presets: List<Preset> = listOf(
        Preset(NONE, "None", Look()),
        Preset("vivid", "Vivid", Look(saturation = 1.35f, contrast = 1.1f)),
        Preset("pop", "Pop", Look(saturation = 1.65f, contrast = 1.12f, brightness = 0.02f)),
        Preset("warm", "Warm", Look(warmth = 0.55f, saturation = 1.1f)),
        Preset("golden", "Golden", Look(warmth = 0.8f, brightness = 0.04f, contrast = 1.05f, saturation = 1.1f)),
        Preset("cool", "Cool", Look(warmth = -0.6f, saturation = 1.05f)),
        Preset("dreamy", "Dreamy", Look(brightness = 0.06f, contrast = 0.85f, saturation = 1.15f, fade = 0.25f, tint = 0.6f)),
        Preset("fade", "Fade", Look(fade = 0.55f, saturation = 0.8f)),
        Preset("vintage", "Vintage", Look(sepia = 0.35f, fade = 0.4f, contrast = 0.95f, warmth = 0.2f)),
        Preset("film", "Film", Look(fade = 0.35f, warmth = 0.25f, saturation = 0.9f)),
        Preset("sepia", "Sepia", Look(sepia = 1f, contrast = 1.05f)),
        Preset("bw", "B&W", Look(saturation = 0f, contrast = 1.15f)),
        Preset("noir", "Noir", Look(saturation = 0f, contrast = 1.5f, brightness = -0.04f)),
        Preset("drama", "Drama", Look(contrast = 1.35f, saturation = 1.2f, brightness = -0.03f)),
    )

    fun preset(id: String): Preset = presets.firstOrNull { it.id == id } ?: presets.first()

    /** True when [filterId] and [adjust] together change nothing. */
    fun isIdentity(filterId: String, strength: Float, adjust: Adjustments): Boolean =
        (filterId == NONE || strength == 0f) && adjust.isNeutral

    /**
     * The colour matrix for a clip: the filter (blended by [strength]) followed by the user's
     * adjustments.
     */
    fun matrix(filterId: String, strength: Float, adjust: Adjustments): FloatArray {
        val filter = lerp(IDENTITY, lookMatrix(preset(filterId).look), strength.coerceIn(0f, 1f))
        return multiply(lookMatrix(adjustmentLook(adjust)), filter)
    }

    /** Maps the Adjust sliders (each -1 … 1) onto look parameters. */
    fun adjustmentLook(a: Adjustments) = Look(
        brightness = a.brightness * 0.25f,
        contrast = 1f + a.contrast * 0.6f,
        saturation = (1f + a.saturation).coerceAtLeast(0f),
        warmth = a.warmth,
        tint = a.tint,
    )

    /** Builds the matrix for one look. Order: saturation → sepia → warmth/tint → contrast → fade. */
    fun lookMatrix(look: Look): FloatArray {
        // Work in row-major 3×3 + offset, then convert.
        val s = look.saturation
        val (lr, lg, lb) = Triple(0.2126f, 0.7152f, 0.0722f)
        var m = floatArrayOf(
            lr * (1 - s) + s, lg * (1 - s), lb * (1 - s),
            lr * (1 - s), lg * (1 - s) + s, lb * (1 - s),
            lr * (1 - s), lg * (1 - s), lb * (1 - s) + s,
        )
        if (look.sepia > 0f) {
            val sepia = floatArrayOf(0.393f, 0.769f, 0.189f, 0.349f, 0.686f, 0.168f, 0.272f, 0.534f, 0.131f)
            val mix = FloatArray(9) { i -> sepia[i] * look.sepia + (if (i % 4 == 0) 1f else 0f) * (1 - look.sepia) }
            m = multiply3(mix, m)
        }
        // Warmth (orange ↔ blue) and tint (magenta) scale the channels, so black stays black.
        val gains = floatArrayOf(
            1f + look.warmth * 0.18f + look.tint * 0.06f,
            1f + look.warmth * 0.03f - look.tint * 0.08f,
            1f - look.warmth * 0.18f + look.tint * 0.06f,
        )
        m = FloatArray(9) { m[it] * gains[it / 3] }
        var offset = floatArrayOf(0f, 0f, 0f)
        val c = look.contrast
        m = FloatArray(9) { m[it] * c }
        offset = FloatArray(3) { offset[it] * c + 0.5f * (1 - c) + look.brightness }
        val k = look.fade * 0.3f
        m = FloatArray(9) { m[it] * (1 - k) }
        offset = FloatArray(3) { offset[it] * (1 - k) + k * 0.45f }

        return floatArrayOf(
            m[0], m[3], m[6], 0f,
            m[1], m[4], m[7], 0f,
            m[2], m[5], m[8], 0f,
            offset[0], offset[1], offset[2], 1f,
        )
    }

    /** Applies a column-major colour matrix to one RGB colour (0 … 1), clamped. For tests and thumbnails. */
    fun apply(matrix: FloatArray, r: Float, g: Float, b: Float): FloatArray = FloatArray(3) { row ->
        (matrix[row] * r + matrix[4 + row] * g + matrix[8 + row] * b + matrix[12 + row]).coerceIn(0f, 1f)
    }

    val IDENTITY: FloatArray = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)

    /** Column-major 4×4 product a·b (apply b first, then a). */
    fun multiply(a: FloatArray, b: FloatArray): FloatArray = FloatArray(16) { i ->
        val col = i / 4
        val row = i % 4
        (0 until 4).sumOf { k -> (a[k * 4 + row] * b[col * 4 + k]).toDouble() }.toFloat()
    }

    private fun lerp(a: FloatArray, b: FloatArray, t: Float) = FloatArray(16) { a[it] + (b[it] - a[it]) * t }

    /** Row-major 3×3 product. */
    private fun multiply3(a: FloatArray, b: FloatArray) = FloatArray(9) { i ->
        val row = i / 3
        val col = i % 3
        a[row * 3] * b[col] + a[row * 3 + 1] * b[3 + col] + a[row * 3 + 2] * b[6 + col]
    }
}
