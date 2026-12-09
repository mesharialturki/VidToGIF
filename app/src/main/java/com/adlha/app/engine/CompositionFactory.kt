package com.adlha.app.engine

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.OverlaySettings
import androidx.media3.common.VideoCompositorSettings
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.GainProcessor
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.GaussianBlurWithFrameOverlaid
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.Composition
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.common.SpeedParameters
import com.adlha.app.model.Background
import com.adlha.app.model.Clip
import com.adlha.app.model.Filters
import com.adlha.app.model.Keyframes
import com.adlha.app.model.MediaKind
import com.adlha.app.model.OverlayVideo
import com.adlha.app.model.Project
import com.adlha.app.model.Transition
import kotlin.math.abs
import kotlin.math.roundToInt

/** Output frame size plus settings that only apply when exporting. */
data class RenderSpec(
    val width: Int,
    val height: Int,
    /** Drop frames down to this rate (export only); null keeps the source rate. */
    val frameRate: Int? = null,
    val includeAudio: Boolean = true,
    /** Preview keeps every effect in place so sliders work live; export leaves out no-op effects. */
    val forPreview: Boolean = true,
)

/**
 * Turns a [Project] into a Media3 [Composition]. The same composition drives the live preview
 * ([androidx.media3.transformer.CompositionPlayer]) and the export
 * ([androidx.media3.transformer.Transformer]), so what you see is exactly what you get.
 *
 * Layout of the composition:
 * - One video sequence per overlay video (picture-in-picture / green screen), top-most first.
 *   Media3 draws the first sequence on top and times the output from it, so each overlay sequence
 *   spans the whole video, with gaps before and after the overlay (hidden via alpha).
 * - The main clip sequence.
 * - One audio-only sequence per music / voiceover track.
 * - Whole-output effects: transitions, then text and sticker layers.
 */
@UnstableApi
class CompositionFactory(private val context: Context, private val bitmaps: LayerBitmaps) {

    fun build(project: Project, live: LiveProject, spec: RenderSpec): Composition {
        require(project.clips.isNotEmpty()) { "A project needs at least one clip" }
        val total = project.durationUs
        val sequences = mutableListOf<EditedMediaItemSequence>()

        // 1. Overlay videos (top-most = last added = first in the list).
        val overlays = project.overlayVideos.reversed()
        overlays.forEach { sequences += overlaySequence(it, live, total, spec) }

        // 2. Main clips.
        val mainTracks = if (spec.includeAudio) setOf(C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_VIDEO) else setOf(C.TRACK_TYPE_VIDEO)
        val main = EditedMediaItemSequence.Builder(mainTracks)
        project.clips.forEach { main.addItem(clipItem(it, project, live, spec)) }
        sequences += main.build()

        // 3. Music and voiceovers.
        if (spec.includeAudio) {
            project.audioTracks.filter { it.durationUs > 0 && it.startUs < total }.forEach { track ->
                val item = MediaItem.Builder()
                    .setUri(Uri.parse(track.uri))
                    .setClippingConfiguration(clipping(track.trimStartUs, track.trimEndUs))
                    .build()
                val processors = listOf<AudioProcessor>(
                    GainProcessor(VolumeEnvelope(track.volume, track.fadeInUs, track.fadeOutUs, track.durationUs)),
                )
                val sequence = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO))
                if (track.startUs > 0) sequence.addGap(track.startUs)
                sequence.addItem(
                    EditedMediaItem.Builder(item).setRemoveVideo(true).setDurationUs(track.sourceDurationUs)
                        .setEffects(Effects(processors, emptyList())).build(),
                )
                sequences += sequence.build()
            }
        }

        val builder = Composition.Builder(sequences).setEffects(Effects(emptyList(), outputEffects(project, live, spec)))
        if (overlays.isNotEmpty()) builder.setVideoCompositorSettings(compositorSettings(overlays.map { it.id }, live, spec))
        return builder.build()
    }

    /* ------------------------------------------------------------------------------------------ */

    private fun clipItem(clip: Clip, project: Project, live: LiveProject, spec: RenderSpec): EditedMediaItem {
        val uri = Uri.parse(clip.uri)
        val isImage = clip.kind == MediaKind.IMAGE
        val photoDurationUs = clip.trimEndUs - clip.trimStartUs
        val mediaItem = if (isImage) {
            MediaItem.Builder().setUri(uri).setImageDurationMs(photoDurationUs / 1000).build()
        } else {
            MediaItem.Builder().setUri(uri).setClippingConfiguration(clipping(clip.trimStartUs, clip.trimEndUs)).build()
        }

        val video = mutableListOf<Effect>()
        // Rotate / flip (Media3 rotates counter-clockwise, ours is clockwise).
        if (clip.rotation != 0 || clip.flipHorizontal || clip.flipVertical) {
            video += ScaleAndRotateTransformation.Builder()
                .setScale(if (clip.flipHorizontal) -1f else 1f, if (clip.flipVertical) -1f else 1f)
                .setRotationDegrees(((360 - clip.rotation) % 360).toFloat())
                .build()
        }
        // Colour: in preview always present so sliders work live.
        if (spec.forPreview || !Filters.isIdentity(clip.filter, clip.filterStrength, clip.adjust)) {
            video += ColorEffect(live, clip.id)
        }
        video += canvasEffects(clip.outputWidth, clip.outputHeight, project, spec)

        val audio = mutableListOf<AudioProcessor>()
        if (spec.includeAudio && VolumeEnvelope.isNeeded(clip.volume)) audio += GainProcessor(VolumeEnvelope(clip.volume))

        // The preview player needs every item's full source length up front.
        val builder = EditedMediaItem.Builder(mediaItem).setEffects(Effects(audio, video))
        if (isImage) {
            builder.setDurationUs(photoDurationUs).setFrameRate(PHOTO_FRAME_RATE)
        } else {
            builder.setDurationUs(clip.sourceDurationUs)
            if (clip.speed != 1f) builder.setSpeed(SpeedParameters(ConstantSpeed(clip.speed), /* shouldMaintainPitch= */ true))
        }
        if (!spec.includeAudio) builder.setRemoveAudio(true)
        return builder.build()
    }

    /** Fits a clip of the given size into the canvas: blurred background, black bars or crop. */
    private fun canvasEffects(clipWidth: Int, clipHeight: Int, project: Project, spec: RenderSpec): List<Effect> {
        val canvas = project.canvas
        val clipAspect = clipWidth.toFloat() / clipHeight
        val canvasAspect = spec.width.toFloat() / spec.height
        val sameShape = abs(clipAspect - canvasAspect) < 0.01f
        return when {
            canvas.fill || sameShape -> listOf(Presentation.createForWidthAndHeight(spec.width, spec.height, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP))
            canvas.background == Background.BLACK -> listOf(Presentation.createForWidthAndHeight(spec.width, spec.height, Presentation.LAYOUT_SCALE_TO_FIT))
            else -> {
                // Scale the clip to the size it takes inside the canvas; the blur effect then
                // grows the frame to the full canvas (input ÷ sharp scale), filling the new space
                // with a blurred copy. A final exact resize guards against 1-pixel rounding.
                val (sharpX, sharpY) = if (clipAspect > canvasAspect) 1f to canvasAspect / clipAspect else clipAspect / canvasAspect to 1f
                val sharpWidth = (spec.width * sharpX).roundToInt().coerceAtLeast(2)
                val sharpHeight = (spec.height * sharpY).roundToInt().coerceAtLeast(2)
                val sigma = minOf(spec.width, spec.height) * 0.03f
                listOf(
                    Presentation.createForWidthAndHeight(sharpWidth, sharpHeight, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP),
                    GaussianBlurWithFrameOverlaid(sigma, sharpWidth.toFloat() / spec.width, sharpHeight.toFloat() / spec.height),
                    Presentation.createForWidthAndHeight(spec.width, spec.height, Presentation.LAYOUT_STRETCH_TO_FIT),
                )
            }
        }
    }

    private fun overlaySequence(overlay: OverlayVideo, live: LiveProject, totalUs: Long, spec: RenderSpec): EditedMediaItemSequence {
        val withAudio = spec.includeAudio && overlay.hasAudio
        val tracks = if (withAudio) setOf(C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_VIDEO) else setOf(C.TRACK_TYPE_VIDEO)
        val item = MediaItem.Builder()
            .setUri(Uri.parse(overlay.uri))
            .setClippingConfiguration(clipping(overlay.trimStartUs, overlay.trimEndUs))
            .build()
        val video = mutableListOf<Effect>()
        if (spec.forPreview || overlay.chromaKey != null) video += ChromaKeyEffect(live, overlay.id)
        val audio = mutableListOf<AudioProcessor>()
        if (withAudio && VolumeEnvelope.isNeeded(overlay.volume)) audio += GainProcessor(VolumeEnvelope(overlay.volume))

        val sequence = EditedMediaItemSequence.Builder(tracks)
        val start = overlay.startUs.coerceIn(0, totalUs)
        val end = overlay.endUs.coerceAtMost(totalUs)
        if (start > 0) sequence.addGap(start)
        sequence.addItem(
            EditedMediaItem.Builder(item)
                .setDurationUs(overlay.sourceDurationUs)
                .setRemoveAudio(!withAudio)
                .setEffects(Effects(audio, video))
                .build(),
        )
        // The top sequence sets the output's timing, so it must last as long as the whole video.
        if (totalUs - end > 1000) sequence.addGap(totalUs - end)
        return sequence.build()
    }

    /** Positions overlay videos (inputs 0 … n-1); the main video (input n) fills the frame. */
    private fun compositorSettings(overlayIds: List<String>, live: LiveProject, spec: RenderSpec) =
        object : VideoCompositorSettings {
            override fun getOutputSize(inputSizes: List<Size>) = Size(spec.width, spec.height)

            override fun getOverlaySettings(inputId: Int, presentationTimeUs: Long): OverlaySettings {
                val id = overlayIds.getOrNull(inputId) ?: return StaticOverlaySettings.Builder().build()
                val overlay = live.project.overlayVideos.firstOrNull { it.id == id }
                    ?: return StaticOverlaySettings.Builder().setAlphaScale(0f).build()
                return overlaySettingsFor(
                    Keyframes.transformAt(overlay, presentationTimeUs),
                    overlay.width,
                    spec.width,
                    visible = overlay.isVisibleAt(presentationTimeUs),
                )
            }
        }

    /** Effects on the whole finished frame: transitions, then text and stickers. */
    private fun outputEffects(project: Project, live: LiveProject, spec: RenderSpec): List<Effect> {
        val effects = mutableListOf<Effect>()
        val transitions = project.clips.map { it.transitionIn }.toSet()
        if (spec.forPreview || transitions.any { it == Transition.FADE_BLACK || it == Transition.FADE_WHITE }) {
            effects += FadeTransitionEffect(live)
        }
        if (spec.forPreview || transitions.any { it != Transition.NONE && it != Transition.FADE_BLACK && it != Transition.FADE_WHITE }) {
            effects += MotionTransitionEffect(live)
        }
        val layers: List<TextureOverlay> = (project.stickerLayers + project.textLayers).map { LayerOverlay(live, it.id, bitmaps) }
        if (layers.isNotEmpty()) effects += OverlayEffect(layers)
        spec.frameRate?.let { effects += FrameDropEffect.createDefaultFrameDropEffect(it.toFloat()) }
        return effects
    }

    private fun clipping(startUs: Long, endUs: Long) = MediaItem.ClippingConfiguration.Builder()
        .setStartPositionUs(startUs)
        .setEndPositionUs(endUs)
        .build()

    companion object {
        const val PHOTO_FRAME_RATE = 30

        /**
         * Output size for a project at a given short side, in even numbers (video encoders need
         * that). "Original" follows the first clip's shape.
         */
        fun canvasSize(project: Project, shortSide: Int): Size {
            val first = project.clips.firstOrNull()
            val aspect = project.canvas.aspect.ratio
                ?: first?.let { snapToStandard(it.outputWidth.toFloat() / it.outputHeight) }
                ?: (9f / 16f)
            val (w, h) = if (aspect >= 1f) (shortSide * aspect).roundToInt() to shortSide else shortSide to (shortSide / aspect).roundToInt()
            return Size(w - w % 2, h - h % 2)
        }

        private val STANDARD_ASPECTS = listOf(9f / 16f, 16f / 9f, 1f, 4f / 5f, 3f / 4f, 4f / 3f)

        /**
         * Phone videos are often a few pixels off a standard shape (e.g. 1072×1920). Snapping to
         * the exact shape (1080×1920) avoids odd sizes that some video encoders reject or shrink.
         */
        fun snapToStandard(aspect: Float): Float =
            STANDARD_ASPECTS.firstOrNull { abs(aspect - it) / it < 0.02f } ?: aspect
    }
}

/** A clip playing at a fixed speed. */
@UnstableApi
private class ConstantSpeed(private val speed: Float) : SpeedProvider {
    override fun getSpeed(timeUs: Long) = speed
    override fun getNextSpeedChangeTimeUs(timeUs: Long) = C.TIME_UNSET
}
