package com.videoeditor.app.engine

import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.RgbMatrix
import com.videoeditor.app.model.Filters

/** A clip's filter + adjustments, read live so sliders update the preview instantly. */
@UnstableApi
class ColorEffect(private val live: LiveProject, private val clipId: String) : RgbMatrix {
    private var lastKey: Any? = null
    private var lastMatrix: FloatArray = Filters.IDENTITY

    override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray {
        val clip = live.project.clips.firstOrNull { it.id == clipId } ?: return Filters.IDENTITY
        val key = Triple(clip.filter, clip.filterStrength, clip.adjust)
        if (key != lastKey) {
            lastKey = key
            lastMatrix = Filters.matrix(clip.filter, clip.filterStrength, clip.adjust)
        }
        return lastMatrix
    }
}
