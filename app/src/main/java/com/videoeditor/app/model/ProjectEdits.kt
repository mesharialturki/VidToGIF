package com.videoeditor.app.model

import kotlin.math.max
import kotlin.math.min

/**
 * Every editing operation, as pure functions `Project → Project`. The editor applies these and keeps
 * the previous versions for undo. Unit-tested on the JVM.
 */
object ProjectEdits {
    /** Shortest a clip or layer may become. */
    const val MIN_DURATION_US = 100_000L

    /** How long a new photo, text or sticker lasts by default. */
    const val DEFAULT_ITEM_US = 3 * US_PER_SECOND

    /** Longest a photo can be shown. */
    const val MAX_PHOTO_US = 60 * US_PER_SECOND

    /* ---------------------------------- Main track ---------------------------------- */

    fun addClips(project: Project, clips: List<Clip>, atIndex: Int = project.clips.size): Project =
        project.copy(clips = project.clips.toMutableList().apply { addAll(atIndex.coerceIn(0, size), clips) })

    /** Index of the clip playing at [timeUs] (the last clip for times at/after the end). */
    fun clipIndexAt(project: Project, timeUs: Long): Int {
        val starts = project.clipStartsUs
        for (i in project.clips.indices.reversed()) if (timeUs >= starts[i]) return i
        return 0
    }

    /**
     * Splits the clip under [timeUs] into two. Returns the project unchanged when the playhead is
     * too close to either end of the clip.
     */
    fun splitAt(project: Project, timeUs: Long): Project {
        if (project.clips.isEmpty()) return project
        val index = clipIndexAt(project, timeUs)
        val clip = project.clips[index]
        val local = timeUs - project.clipStartsUs[index]
        if (local < MIN_DURATION_US || clip.durationUs - local < MIN_DURATION_US) return project
        val cut = clip.sourceTimeUs(local)
        val first = clip.copy(trimEndUs = cut)
        val second = clip.copy(id = newId(), trimStartUs = cut, transitionIn = Transition.NONE)
        return project.copy(clips = project.clips.toMutableList().apply { set(index, first); add(index + 1, second) })
    }

    fun deleteClip(project: Project, clipId: String): Project {
        val clips = project.clips.filterNot { it.id == clipId }
        return clampLayersToDuration(project.copy(clips = clips.mapIndexed { i, c -> if (i == 0) c.copy(transitionIn = Transition.NONE) else c }))
    }

    fun duplicateClip(project: Project, clipId: String): Project {
        val index = project.clips.indexOfFirst { it.id == clipId }
        if (index < 0) return project
        val copy = project.clips[index].copy(id = newId(), transitionIn = Transition.NONE)
        return project.copy(clips = project.clips.toMutableList().apply { add(index + 1, copy) })
    }

    /** Moves a clip one place earlier (-1) or later (+1). */
    fun moveClip(project: Project, clipId: String, offset: Int): Project {
        val index = project.clips.indexOfFirst { it.id == clipId }
        val target = index + offset
        if (index < 0 || target !in project.clips.indices) return project
        val clips = project.clips.toMutableList().apply { add(target, removeAt(index)) }
        return project.copy(clips = clips.mapIndexed { i, c -> if (i == 0) c.copy(transitionIn = Transition.NONE) else c })
    }

    fun updateClip(project: Project, clipId: String, change: (Clip) -> Clip): Project =
        clampLayersToDuration(project.copy(clips = project.clips.map { if (it.id == clipId) change(it) else it }))

    /** Applies the same filter/adjustments to every clip (the "Apply to all" button). */
    fun applyLookToAll(project: Project, from: Clip): Project = project.copy(
        clips = project.clips.map { it.copy(filter = from.filter, filterStrength = from.filterStrength, adjust = from.adjust) },
    )

    /** New trim points for a clip, kept inside the source and at least [MIN_DURATION_US] long. */
    fun trimClip(clip: Clip, startUs: Long, endUs: Long): Clip {
        val maxEnd = if (clip.kind == MediaKind.IMAGE) MAX_PHOTO_US else clip.sourceDurationUs
        val start = startUs.coerceIn(0, maxEnd - MIN_DURATION_US)
        val end = endUs.coerceIn(start + MIN_DURATION_US, maxEnd)
        return clip.copy(trimStartUs = start, trimEndUs = end)
    }

    fun setSpeed(clip: Clip, speed: Float): Clip = clip.copy(speed = speed.coerceIn(0.25f, 4f))

    fun rotateClockwise(clip: Clip): Clip = clip.copy(rotation = (clip.rotation + 90) % 360)

    /* ---------------------------------- Layers ---------------------------------- */

    fun addText(project: Project, atUs: Long, text: String): Pair<Project, TextLayer> {
        val (start, end) = spanAt(project, atUs, DEFAULT_ITEM_US)
        val layer = TextLayer(startUs = start, endUs = end, text = text)
        return project.copy(textLayers = project.textLayers + layer) to layer
    }

    fun addSticker(project: Project, atUs: Long, emoji: String? = null, imageUri: String? = null): Pair<Project, StickerLayer> {
        val (start, end) = spanAt(project, atUs, DEFAULT_ITEM_US)
        val layer = StickerLayer(startUs = start, endUs = end, emoji = emoji, imageUri = imageUri)
        return project.copy(stickerLayers = project.stickerLayers + layer) to layer
    }

    fun addOverlayVideo(project: Project, overlay: OverlayVideo): Project {
        val start = overlay.startUs.coerceIn(0, max(0, project.durationUs - MIN_DURATION_US))
        val maxLength = project.durationUs - start
        val trimEnd = min(overlay.trimEndUs, overlay.trimStartUs + maxLength)
        return project.copy(overlayVideos = project.overlayVideos + overlay.copy(startUs = start, trimEndUs = trimEnd))
    }

    fun findLayer(project: Project, id: String): Layer? = project.layers.firstOrNull { it.id == id }

    /** Replaces a layer (of any kind) with the same id. */
    fun updateLayer(project: Project, layer: Layer): Project = when (layer) {
        is TextLayer -> project.copy(textLayers = project.textLayers.map { if (it.id == layer.id) layer else it })
        is StickerLayer -> project.copy(stickerLayers = project.stickerLayers.map { if (it.id == layer.id) layer else it })
        is OverlayVideo -> project.copy(overlayVideos = project.overlayVideos.map { if (it.id == layer.id) layer else it })
    }

    fun deleteLayer(project: Project, id: String): Project = project.copy(
        textLayers = project.textLayers.filterNot { it.id == id },
        stickerLayers = project.stickerLayers.filterNot { it.id == id },
        overlayVideos = project.overlayVideos.filterNot { it.id == id },
    )

    fun duplicateLayer(project: Project, id: String): Project {
        val offset = Transform(x = 0.04f, y = 0.04f)
        fun Transform.shifted() = copy(x = (x + offset.x).coerceAtMost(1f), y = (y + offset.y).coerceAtMost(1f))
        return when (val layer = findLayer(project, id)) {
            is TextLayer -> project.copy(textLayers = project.textLayers + layer.copy(id = newId(), transform = layer.transform.shifted()))
            is StickerLayer -> project.copy(stickerLayers = project.stickerLayers + layer.copy(id = newId(), transform = layer.transform.shifted()))
            is OverlayVideo -> project.copy(overlayVideos = project.overlayVideos + layer.copy(id = newId(), transform = layer.transform.shifted()))
            null -> project
        }
    }

    /**
     * Sets a layer's start/end. Text and stickers can be any length; an overlay video's length comes
     * from its trim, so moving its end trims the video instead.
     */
    fun setLayerTiming(layer: Layer, startUs: Long, endUs: Long, projectDurationUs: Long): Layer {
        val start = startUs.coerceIn(0, max(0, projectDurationUs - MIN_DURATION_US))
        val end = endUs.coerceIn(start + MIN_DURATION_US, max(start + MIN_DURATION_US, projectDurationUs))
        return when (layer) {
            is TextLayer -> layer.copy(startUs = start, endUs = end)
            is StickerLayer -> layer.copy(startUs = start, endUs = end)
            is OverlayVideo -> {
                val length = (end - start).coerceAtMost(layer.sourceDurationUs - layer.trimStartUs)
                layer.copy(startUs = start, trimEndUs = layer.trimStartUs + length)
            }
        }
    }

    /** Moves a layer in time, keeping its length. */
    fun moveLayer(layer: Layer, newStartUs: Long, projectDurationUs: Long): Layer {
        val start = newStartUs.coerceIn(0, max(0, projectDurationUs - layer.durationUs))
        return when (layer) {
            is TextLayer -> layer.copy(startUs = start, endUs = start + layer.durationUs)
            is StickerLayer -> layer.copy(startUs = start, endUs = start + layer.durationUs)
            is OverlayVideo -> layer.copy(startUs = start)
        }
    }

    /**
     * Changes where a layer is drawn. With keyframes, the change is recorded as a keyframe at the
     * playhead (like big editors do); without, it moves the layer for its whole duration.
     */
    fun setLayerTransform(layer: Layer, transform: Transform, playheadUs: Long): Layer {
        val local = (playheadUs - layer.startUs).coerceIn(0, layer.durationUs)
        return if (layer.keyframes.isEmpty()) withTransform(layer, transform)
        else withKeyframes(layer, Keyframes.put(layer.keyframes, local, transform))
    }

    /** Adds a keyframe at the playhead, or removes the one already there. */
    fun toggleKeyframe(layer: Layer, playheadUs: Long): Layer {
        val local = (playheadUs - layer.startUs).coerceIn(0, layer.durationUs)
        val existing = Keyframes.keyframeNear(layer.keyframes, local)
        return if (existing != null) {
            val remaining = Keyframes.remove(layer.keyframes, local)
            // When the last keyframe goes, the layer keeps the pose it had there.
            if (remaining.isEmpty()) withKeyframes(withTransform(layer, existing.transform), emptyList()) else withKeyframes(layer, remaining)
        } else {
            withKeyframes(layer, Keyframes.put(layer.keyframes, local, Keyframes.transformAt(layer, playheadUs)))
        }
    }

    fun withTransform(layer: Layer, transform: Transform): Layer = when (layer) {
        is TextLayer -> layer.copy(transform = transform)
        is StickerLayer -> layer.copy(transform = transform)
        is OverlayVideo -> layer.copy(transform = transform)
    }

    fun withKeyframes(layer: Layer, keyframes: List<Keyframe>): Layer = when (layer) {
        is TextLayer -> layer.copy(keyframes = keyframes)
        is StickerLayer -> layer.copy(keyframes = keyframes)
        is OverlayVideo -> layer.copy(keyframes = keyframes)
    }

    /* ---------------------------------- Audio ---------------------------------- */

    fun addAudio(project: Project, track: AudioTrack): Project {
        val start = track.startUs.coerceIn(0, max(0, project.durationUs - MIN_DURATION_US))
        val maxLength = project.durationUs - start
        val trimEnd = min(track.trimEndUs, track.trimStartUs + maxLength)
        return project.copy(audioTracks = project.audioTracks + track.copy(startUs = start, trimEndUs = trimEnd))
    }

    fun updateAudio(project: Project, id: String, change: (AudioTrack) -> AudioTrack): Project =
        project.copy(audioTracks = project.audioTracks.map { if (it.id == id) change(it) else it })

    fun deleteAudio(project: Project, id: String): Project =
        project.copy(audioTracks = project.audioTracks.filterNot { it.id == id })

    /* ---------------------------------- Helpers ---------------------------------- */

    /** A span of up to [lengthUs] starting at [atUs], kept inside the video. */
    private fun spanAt(project: Project, atUs: Long, lengthUs: Long): Pair<Long, Long> {
        val total = max(project.durationUs, MIN_DURATION_US)
        val start = atUs.coerceIn(0, max(0, total - MIN_DURATION_US))
        return start to min(total, start + lengthUs)
    }

    /**
     * After the video gets shorter, layers and audio that now run past the end are shortened, and
     * those that start after the end are removed.
     */
    fun clampLayersToDuration(project: Project): Project {
        val total = project.durationUs
        fun fits(start: Long) = start < total - MIN_DURATION_US / 2
        return project.copy(
            textLayers = project.textLayers.filter { fits(it.startUs) }.map { it.copy(endUs = min(it.endUs, total)) },
            stickerLayers = project.stickerLayers.filter { fits(it.startUs) }.map { it.copy(endUs = min(it.endUs, total)) },
            overlayVideos = project.overlayVideos.filter { fits(it.startUs) }
                .map { it.copy(trimEndUs = min(it.trimEndUs, it.trimStartUs + (total - it.startUs))) },
            audioTracks = project.audioTracks.filter { fits(it.startUs) }
                .map { it.copy(trimEndUs = min(it.trimEndUs, it.trimStartUs + (total - it.startUs))) },
        )
    }
}
