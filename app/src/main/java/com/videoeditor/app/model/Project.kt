package com.videoeditor.app.model

import androidx.compose.runtime.Immutable
import java.util.UUID

/** Microseconds per second. All times in the model are in microseconds. */
const val US_PER_SECOND = 1_000_000L

fun newId(): String = UUID.randomUUID().toString()

/**
 * A whole editing project: the main clip track, layers on top, audio tracks and output settings.
 *
 * Everything is immutable; edits create new copies (see [ProjectEdits]), which makes undo/redo and
 * saving drafts simple and safe.
 */
@Immutable
data class Project(
    val id: String = newId(),
    val name: String = "My video",
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    val clips: List<Clip> = emptyList(),
    val textLayers: List<TextLayer> = emptyList(),
    val stickerLayers: List<StickerLayer> = emptyList(),
    val overlayVideos: List<OverlayVideo> = emptyList(),
    val audioTracks: List<AudioTrack> = emptyList(),
    val canvas: Canvas = Canvas(),
) {
    /** Length of the edited video: the main clips played back to back. */
    val durationUs: Long get() = clips.sumOf { it.durationUs }

    /** Where each clip starts on the timeline. */
    val clipStartsUs: List<Long>
        get() {
            var start = 0L
            return clips.map { clip -> start.also { start += clip.durationUs } }
        }

    val layers: List<Layer> get() = overlayVideos + stickerLayers + textLayers
}

enum class MediaKind { VIDEO, IMAGE }

/** One piece of video (or a photo) on the main track. */
@Immutable
data class Clip(
    val id: String = newId(),
    val uri: String,
    val kind: MediaKind = MediaKind.VIDEO,
    val name: String = "",
    /** Full length of the source file (for photos: how long it may be shown at most). */
    val sourceDurationUs: Long,
    /** Size as displayed, i.e. after the file's rotation metadata is applied. */
    val width: Int,
    val height: Int,
    val hasAudio: Boolean = kind == MediaKind.VIDEO,
    val trimStartUs: Long = 0,
    val trimEndUs: Long = sourceDurationUs,
    val speed: Float = 1f,
    /** 0 … 1 */
    val volume: Float = 1f,
    /** Extra clockwise rotation chosen by the user: 0, 90, 180 or 270. */
    val rotation: Int = 0,
    val flipHorizontal: Boolean = false,
    val flipVertical: Boolean = false,
    val filter: String = Filters.NONE,
    val filterStrength: Float = 1f,
    val adjust: Adjustments = Adjustments(),
    /** Transition played when the previous clip changes into this one. */
    val transitionIn: Transition = Transition.NONE,
) {
    /** Length on the timeline, after trimming and speed. */
    val durationUs: Long get() = ((trimEndUs - trimStartUs) / speed).toLong()

    /** Size after the user's rotation. */
    val outputWidth: Int get() = if (rotation % 180 == 0) width else height
    val outputHeight: Int get() = if (rotation % 180 == 0) height else width

    /** Converts a time inside this clip's timeline span (0 = clip start) to a time in the source file. */
    fun sourceTimeUs(localTimelineUs: Long): Long =
        (trimStartUs + localTimelineUs * speed).toLong().coerceIn(trimStartUs, trimEndUs)
}

/** Colour adjustments, each from -1 to 1 (0 = unchanged). */
@Immutable
data class Adjustments(
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val warmth: Float = 0f,
    val tint: Float = 0f,
) {
    val isNeutral: Boolean get() = this == Adjustments()
}

enum class Transition(val label: String) {
    NONE("None"),
    FADE_BLACK("Fade"),
    FADE_WHITE("Flash"),
    ZOOM_IN("Zoom in"),
    ZOOM_OUT("Zoom out"),
    SLIDE_LEFT("Slide left"),
    SLIDE_RIGHT("Slide right"),
    SLIDE_UP("Slide up"),
    SPIN("Spin"),
    ;

    companion object {
        /** Each transition takes this long on each side of the cut. */
        const val HALF_DURATION_US = 400_000L
    }
}

/** Output shape and what fills empty space around clips of a different shape. */
@Immutable
data class Canvas(
    val aspect: Aspect = Aspect.ORIGINAL,
    val background: Background = Background.BLUR,
    /** Fill the frame (cropping) instead of fitting the whole clip. */
    val fill: Boolean = false,
)

enum class Aspect(val label: String, val ratio: Float?) {
    ORIGINAL("Original", null),
    PORTRAIT_9_16("9:16", 9f / 16f),
    SQUARE("1:1", 1f),
    PORTRAIT_4_5("4:5", 4f / 5f),
    LANDSCAPE_16_9("16:9", 16f / 9f),
    LANDSCAPE_4_3("4:3", 4f / 3f),
    PORTRAIT_3_4("3:4", 3f / 4f),
}

enum class Background(val label: String) { BLUR("Blur"), BLACK("Black") }

/* ------------------------------------------------------------------------------------------------
 * Layers: things placed on top of the video for a span of time.
 * ---------------------------------------------------------------------------------------------- */

/**
 * Position, size and rotation of a layer on the canvas.
 *
 * @property x horizontal centre, 0 = left edge, 1 = right edge
 * @property y vertical centre, 0 = top edge, 1 = bottom edge
 * @property width layer width as a fraction of the canvas width
 * @property rotation clockwise, in degrees
 * @property opacity 0 … 1
 */
@Immutable
data class Transform(
    val x: Float = 0.5f,
    val y: Float = 0.5f,
    val width: Float = 0.5f,
    val rotation: Float = 0f,
    val opacity: Float = 1f,
)

/** A saved [Transform] at a moment, measured from the layer's start. */
@Immutable
data class Keyframe(val timeUs: Long, val transform: Transform)

sealed interface Layer {
    val id: String
    val startUs: Long
    val endUs: Long
    val transform: Transform
    val keyframes: List<Keyframe>
    val durationUs: Long get() = endUs - startUs

    fun isVisibleAt(timeUs: Long): Boolean = timeUs in startUs until endUs
}

enum class FontStyle(val label: String) {
    SANS("Sans"),
    BOLD("Bold"),
    SERIF("Serif"),
    MONO("Mono"),
    CONDENSED("Condensed"),
    HANDWRITING("Script"),
}

enum class TextEffect(val label: String) {
    PLAIN("Plain"),
    OUTLINE("Outline"),
    SHADOW("Shadow"),
    BOX("Box"),
    NEON("Neon"),
}

@Immutable
data class TextLayer(
    override val id: String = newId(),
    override val startUs: Long,
    override val endUs: Long,
    override val transform: Transform = Transform(y = 0.75f, width = 0.8f),
    override val keyframes: List<Keyframe> = emptyList(),
    val text: String,
    val font: FontStyle = FontStyle.BOLD,
    val effect: TextEffect = TextEffect.OUTLINE,
    /** ARGB */
    val color: Int = 0xFFFFFFFF.toInt(),
    /** Box / outline / glow colour, ARGB */
    val accentColor: Int = 0xFF000000.toInt(),
) : Layer

@Immutable
data class StickerLayer(
    override val id: String = newId(),
    override val startUs: Long,
    override val endUs: Long,
    override val transform: Transform = Transform(width = 0.3f),
    override val keyframes: List<Keyframe> = emptyList(),
    /** Either an emoji … */
    val emoji: String? = null,
    /** … or a picture from the gallery. */
    val imageUri: String? = null,
) : Layer

/** Green-screen settings: [color] is made transparent. */
@Immutable
data class ChromaKey(
    val color: Int = 0xFF00FF00.toInt(),
    /** How far from the key colour is still removed, 0 … 1 */
    val strength: Float = 0.4f,
    /** Edge softness, 0 … 1 */
    val softness: Float = 0.1f,
)

/** A second video on top of the main one (picture-in-picture or green screen). */
@Immutable
data class OverlayVideo(
    override val id: String = newId(),
    override val startUs: Long,
    override val transform: Transform = Transform(width = 0.5f),
    override val keyframes: List<Keyframe> = emptyList(),
    val uri: String,
    val name: String = "",
    val sourceDurationUs: Long,
    val width: Int,
    val height: Int,
    val hasAudio: Boolean = true,
    val trimStartUs: Long = 0,
    val trimEndUs: Long = sourceDurationUs,
    val volume: Float = 1f,
    val chromaKey: ChromaKey? = null,
) : Layer {
    override val endUs: Long get() = startUs + (trimEndUs - trimStartUs)
}

/* ------------------------------------------------------------------------------------------------
 * Audio
 * ---------------------------------------------------------------------------------------------- */

enum class AudioKind { MUSIC, VOICEOVER }

@Immutable
data class AudioTrack(
    val id: String = newId(),
    val kind: AudioKind,
    val uri: String,
    val name: String = "",
    val sourceDurationUs: Long,
    /** Where it starts on the timeline. */
    val startUs: Long = 0,
    val trimStartUs: Long = 0,
    val trimEndUs: Long = sourceDurationUs,
    val volume: Float = 1f,
    val fadeInUs: Long = 0,
    val fadeOutUs: Long = 0,
) {
    val durationUs: Long get() = trimEndUs - trimStartUs
    val endUs: Long get() = startUs + durationUs
}
