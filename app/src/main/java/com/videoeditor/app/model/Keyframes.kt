package com.videoeditor.app.model

import kotlin.math.abs

/**
 * Keyframe animation for layers. A layer without keyframes always uses its base transform; with
 * keyframes it moves smoothly from one to the next (ease in-out) and holds the first/last values
 * before/after them.
 */
object Keyframes {
    /** Two keyframes closer than this count as "the same moment" (one frame at 30 fps). */
    const val SNAP_US = 33_333L

    /** The layer's transform at [timelineUs] (absolute timeline time). */
    fun transformAt(layer: Layer, timelineUs: Long): Transform =
        interpolate(layer.keyframes, layer.transform, timelineUs - layer.startUs)

    fun interpolate(keyframes: List<Keyframe>, base: Transform, localUs: Long): Transform {
        if (keyframes.isEmpty()) return base
        val sorted = keyframes.sortedBy { it.timeUs }
        if (localUs <= sorted.first().timeUs) return sorted.first().transform
        if (localUs >= sorted.last().timeUs) return sorted.last().transform
        val nextIndex = sorted.indexOfFirst { it.timeUs > localUs }
        val a = sorted[nextIndex - 1]
        val b = sorted[nextIndex]
        val t = easeInOut((localUs - a.timeUs).toFloat() / (b.timeUs - a.timeUs))
        return Transform(
            x = mix(a.transform.x, b.transform.x, t),
            y = mix(a.transform.y, b.transform.y, t),
            width = mix(a.transform.width, b.transform.width, t),
            rotation = mix(a.transform.rotation, b.transform.rotation, t),
            opacity = mix(a.transform.opacity, b.transform.opacity, t),
        )
    }

    fun keyframeNear(keyframes: List<Keyframe>, localUs: Long): Keyframe? =
        keyframes.firstOrNull { abs(it.timeUs - localUs) <= SNAP_US }

    /** Adds a keyframe at [localUs] (replacing one already there). */
    fun put(keyframes: List<Keyframe>, localUs: Long, transform: Transform): List<Keyframe> =
        (keyframes.filterNot { abs(it.timeUs - localUs) <= SNAP_US } + Keyframe(localUs, transform)).sortedBy { it.timeUs }

    fun remove(keyframes: List<Keyframe>, localUs: Long): List<Keyframe> =
        keyframes.filterNot { abs(it.timeUs - localUs) <= SNAP_US }

    private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t

    private fun easeInOut(t: Float) = if (t < 0.5f) 2 * t * t else 1 - (-2 * t + 2).let { it * it } / 2
}
