package com.videoeditor.app.model

import kotlin.math.min

/**
 * Where transitions happen on the timeline. A transition plays across a cut: the outgoing clip
 * animates out just before it and the incoming clip animates in just after it.
 */
object TransitionTiming {
    /**
     * @property strength 0 at the edges of the transition, 1 exactly at the cut (eased)
     * @property incoming true after the cut (the new clip is animating in)
     */
    data class Active(val transition: Transition, val strength: Float, val incoming: Boolean)

    fun activeAt(project: Project, timeUs: Long): Active? {
        val starts = project.clipStartsUs
        for (i in 1 until project.clips.size) {
            val transition = project.clips[i].transitionIn
            if (transition == Transition.NONE) continue
            val cut = starts[i]
            val half = halfDurationUs(project, i)
            if (half <= 0) continue
            if (timeUs in (cut - half) until cut) return Active(transition, ease(1f - (cut - timeUs).toFloat() / half), incoming = false)
            if (timeUs in cut until (cut + half)) return Active(transition, ease(1f - (timeUs - cut).toFloat() / half), incoming = true)
        }
        return null
    }

    /** Half-length of the transition into clip [index], shortened for very short clips. */
    fun halfDurationUs(project: Project, index: Int): Long = min(
        Transition.HALF_DURATION_US,
        min(project.clips[index - 1].durationUs, project.clips[index].durationUs) / 2,
    )

    private fun ease(t: Float): Float {
        val x = t.coerceIn(0f, 1f)
        return x * x * (3 - 2 * x)
    }
}
