package com.videoeditor.app.engine

import android.graphics.Bitmap
import androidx.media3.common.OverlaySettings
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.StaticOverlaySettings
import com.videoeditor.app.model.Keyframes
import com.videoeditor.app.model.Layer
import com.videoeditor.app.model.Transform

/**
 * Converts a layer [Transform] (0 … 1 canvas fractions, y down, clockwise degrees) into Media3
 * overlay settings (-1 … 1 anchors, y up, counter-clockwise degrees).
 *
 * @param contentWidth width of the overlay picture/video frame in pixels
 * @param canvasWidth width of the output frame in pixels
 */
@UnstableApi
fun overlaySettingsFor(transform: Transform, contentWidth: Int, canvasWidth: Int, visible: Boolean): OverlaySettings {
    val scale = transform.width * canvasWidth / contentWidth.coerceAtLeast(1)
    return StaticOverlaySettings.Builder()
        .setAlphaScale(if (visible) transform.opacity.coerceIn(0f, 1f) else 0f)
        .setBackgroundFrameAnchor(transform.x * 2f - 1f, 1f - transform.y * 2f)
        .setOverlayFrameAnchor(0f, 0f)
        .setScale(scale, scale)
        .setRotationDegrees(-transform.rotation)
        .build()
}

/**
 * A text or sticker layer drawn over the video. Everything (content, timing, keyframes) is read
 * live from [LiveProject] on each frame.
 */
@UnstableApi
class LayerOverlay(
    private val live: LiveProject,
    private val layerId: String,
    private val bitmaps: LayerBitmaps,
) : BitmapOverlay() {
    private var canvasSize = Size(1, 1)

    override fun configure(videoSize: Size) {
        super.configure(videoSize)
        canvasSize = videoSize
    }

    private fun layer(): Layer? = live.project.layers.firstOrNull { it.id == layerId }

    override fun getBitmap(presentationTimeUs: Long): Bitmap = layer()?.let(bitmaps::bitmapFor) ?: EMPTY

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
        val layer = layer() ?: return HIDDEN
        val bitmap = getBitmap(presentationTimeUs)
        return overlaySettingsFor(
            Keyframes.transformAt(layer, presentationTimeUs),
            bitmap.width,
            canvasSize.width,
            visible = layer.isVisibleAt(presentationTimeUs),
        )
    }

    companion object {
        private val EMPTY: Bitmap = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
        private val HIDDEN: OverlaySettings = StaticOverlaySettings.Builder().setAlphaScale(0f).build()
    }
}
