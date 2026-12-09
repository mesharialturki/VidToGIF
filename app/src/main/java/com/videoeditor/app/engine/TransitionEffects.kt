package com.videoeditor.app.engine

import android.graphics.Matrix
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.RgbMatrix
import com.videoeditor.app.model.Filters
import com.videoeditor.app.model.Transition
import com.videoeditor.app.model.TransitionTiming

/** Fade-through-black and flash (fade-through-white) transitions. Applied to the whole output. */
@UnstableApi
class FadeTransitionEffect(private val live: LiveProject) : RgbMatrix {
    override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray {
        val active = TransitionTiming.activeAt(live.project, presentationTimeUs) ?: return Filters.IDENTITY
        val k = active.strength
        return when (active.transition) {
            Transition.FADE_BLACK -> scaled(1f - k, 0f)
            Transition.FADE_WHITE -> scaled(1f - k, k)
            else -> Filters.IDENTITY
        }
    }

    private fun scaled(gain: Float, lift: Float) = floatArrayOf(
        gain, 0f, 0f, 0f,
        0f, gain, 0f, 0f,
        0f, 0f, gain, 0f,
        lift, lift, lift, 1f,
    )
}

/** Zoom, slide and spin transitions. Works in normalised device coordinates (-1 … 1). */
@UnstableApi
class MotionTransitionEffect(private val live: LiveProject) : MatrixTransformation {
    private var aspect = 1f

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        aspect = inputWidth.toFloat() / inputHeight
        return Size(inputWidth, inputHeight)
    }

    override fun getMatrix(presentationTimeUs: Long): Matrix {
        val matrix = Matrix()
        val active = TransitionTiming.activeAt(live.project, presentationTimeUs) ?: return matrix
        val k = active.strength
        val direction = if (active.incoming) -1f else 1f
        when (active.transition) {
            Transition.ZOOM_IN -> (1f + 0.5f * k).let { matrix.postScale(it, it) }
            Transition.ZOOM_OUT -> (1f - 0.35f * k).let { matrix.postScale(it, it) }
            Transition.SLIDE_LEFT -> matrix.postTranslate(-2f * k * direction, 0f)
            Transition.SLIDE_RIGHT -> matrix.postTranslate(2f * k * direction, 0f)
            Transition.SLIDE_UP -> matrix.postTranslate(0f, 2f * k * direction)
            Transition.SPIN -> {
                // Undo the frame's aspect ratio while rotating, so the picture isn't skewed.
                matrix.postScale(aspect, 1f)
                matrix.postRotate(180f * k * direction)
                matrix.postScale(1f / aspect, 1f)
                (1f - 0.5f * k).let { matrix.postScale(it, it) }
            }
            else -> Unit
        }
        return matrix
    }
}
