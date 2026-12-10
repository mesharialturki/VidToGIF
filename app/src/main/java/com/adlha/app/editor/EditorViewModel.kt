package com.adlha.app.editor

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.CompositionPlayer
import com.adlha.app.data.DraftStore
import com.adlha.app.data.MediaImport
import com.adlha.app.data.VoiceRecorder
import com.adlha.app.engine.CompositionFactory
import com.adlha.app.engine.Exporter
import com.adlha.app.engine.GallerySaver
import com.adlha.app.engine.GifExportSettings
import com.adlha.app.engine.LayerBitmaps
import com.adlha.app.engine.LiveProject
import com.adlha.app.engine.RenderSpec
import com.adlha.app.engine.Thumbnails
import com.adlha.app.engine.VideoExportSettings
import com.adlha.app.model.Adjustments
import com.adlha.app.model.AudioKind
import com.adlha.app.model.AudioTrack
import com.adlha.app.model.Canvas
import com.adlha.app.model.ChromaKey
import com.adlha.app.model.Clip
import com.adlha.app.model.History
import com.adlha.app.model.Keyframes
import com.adlha.app.model.Layer
import com.adlha.app.model.Project
import com.adlha.app.model.ProjectEdits
import com.adlha.app.model.TextLayer
import com.adlha.app.model.Transform
import com.adlha.app.model.Transition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What is selected on the timeline; decides which tools the bottom bar shows. */
sealed interface Selection {
    data object None : Selection
    data class OfClip(val id: String) : Selection
    data class OfLayer(val id: String) : Selection
    data class OfAudio(val id: String) : Selection
}

/** The tool panel open above the toolbar. */
enum class Panel { NONE, SPEED, VOLUME, FILTERS, ADJUST, TRANSITION, CANVAS, TEXT, TEXT_STYLE, STICKERS, AUDIO, FADE, GREEN_SCREEN, OPACITY }

enum class ExportFormat { VIDEO, GIF }

sealed interface ExportState {
    data object Idle : ExportState
    data class Running(val format: ExportFormat, val progress: Float) : ExportState
    data class Done(val uri: Uri, val mimeType: String, val format: ExportFormat, val width: Int, val height: Int, val sizeBytes: Long) : ExportState
    data class Failed(val message: String) : ExportState
}

data class EditorUiState(
    val project: Project,
    val selection: Selection = Selection.None,
    val panel: Panel = Panel.NONE,
    val positionUs: Long = 0,
    val isPlaying: Boolean = false,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val isRecording: Boolean = false,
    val recordingStartUs: Long = 0,
    val export: ExportState = ExportState.Idle,
    /** A short message for the user (shown as a snackbar), e.g. "Clip split". */
    val message: String? = null,
) {
    val selectedClip: Clip? get() = (selection as? Selection.OfClip)?.let { s -> project.clips.firstOrNull { it.id == s.id } }
    val selectedLayer: Layer? get() = (selection as? Selection.OfLayer)?.let { ProjectEdits.findLayer(project, it.id) }
    val selectedAudio: AudioTrack? get() = (selection as? Selection.OfAudio)?.let { s -> project.audioTracks.firstOrNull { it.id == s.id } }
}

@UnstableApi
class EditorViewModel(application: Application, projectId: String) : AndroidViewModel(application) {
    private val app = application
    private val drafts = DraftStore(application)
    private val recorder = VoiceRecorder(application)
    private val exporter = Exporter(application)

    val bitmaps = LayerBitmaps(application)
    val thumbnails = Thumbnails(application)
    private val factory = CompositionFactory(application, bitmaps)

    private val history = History(drafts.load(projectId) ?: Project(id = projectId))
    private val live = LiveProject(history.current)

    private val _state = MutableStateFlow(EditorUiState(project = history.current))
    val state: StateFlow<EditorUiState> = _state.asStateFlow()

    val player: CompositionPlayer = CompositionPlayer.Builder(application)
        .build().apply {
        addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _state.update { it.copy(isPlaying = isPlaying) }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                // e.g. a decoder that was slow to release on a rebuild. Build the preview again
                // rather than leaving it stuck; at most once every few seconds.
                val now = android.os.SystemClock.elapsedRealtime()
                if (now - lastRecoveryMs > 3_000) {
                    lastRecoveryMs = now
                    scheduleRebuild()
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                // After a (re)build while paused, show the frame under the playhead right away.
                if (playbackState == Player.STATE_READY && redrawWhenReady) {
                    redrawWhenReady = false
                    if (!playWhenReady) redrawIfPaused(delayMs = 150)
                }
            }
        })
    }

    private var lastStructure: Any? = null
    private var redrawWhenReady = false
    private var lastRecoveryMs = 0L
    private var scrubbing = false
    private var rebuildJob: Job? = null
    private var saveJob: Job? = null
    private var exportJob: Job? = null

    init {
        rebuildPreview()
        // Keep the playhead in sync with playback.
        viewModelScope.launch {
            while (isActive) {
                delay(33)
                if (player.isPlaying) _state.update { it.copy(positionUs = player.currentPosition * 1000) }
            }
        }
    }

    val project: Project get() = history.current

    /* ------------------------------------------------------------------------------------------
     * Applying changes
     * ---------------------------------------------------------------------------------------- */

    /** Applies a finished edit as one undo step. */
    fun commit(change: (Project) -> Project) = apply(change(history.current), record = true)

    /** Starts a continuous change (slider, drag); see [History.beginGesture]. */
    fun beginGesture() = history.beginGesture()

    /** Applies an intermediate value of a continuous change. */
    fun preview(change: (Project) -> Project) = apply(change(history.current), record = false)

    fun endGesture() {
        history.endGesture()
        syncHistoryFlags()
    }

    private fun apply(updated: Project, record: Boolean) {
        val project = updated.copy(updatedAt = System.currentTimeMillis())
        if (record) history.push(project) else history.replace(project)
        onProjectChanged()
    }

    private fun onProjectChanged() {
        val project = history.current
        live.project = project
        _state.update { state ->
            state.copy(
                project = project,
                selection = validSelection(state.selection, project),
                positionUs = state.positionUs.coerceIn(0, maxOf(0, project.durationUs - 1)),
                canUndo = history.canUndo,
                canRedo = history.canRedo,
            )
        }
        if (structureOf(project) != lastStructure) scheduleRebuild() else redrawIfPaused()
        scheduleSave()
    }

    private fun syncHistoryFlags() = _state.update { it.copy(canUndo = history.canUndo, canRedo = history.canRedo) }

    fun undo() {
        history.undo() ?: return
        onProjectChanged()
        toast("Undone")
    }

    fun redo() {
        history.redo() ?: return
        onProjectChanged()
        toast("Redone")
    }

    private fun validSelection(selection: Selection, project: Project): Selection = when (selection) {
        is Selection.OfClip -> if (project.clips.any { it.id == selection.id }) selection else Selection.None
        is Selection.OfLayer -> if (project.layers.any { it.id == selection.id }) selection else Selection.None
        is Selection.OfAudio -> if (project.audioTracks.any { it.id == selection.id }) selection else Selection.None
        Selection.None -> selection
    }

    /* ------------------------------------------------------------------------------------------
     * Preview player
     * ---------------------------------------------------------------------------------------- */

    /**
     * The parts of a project that need a new composition when they change. Everything else
     * (filters, text, positions, keyframes, transitions, green-screen settings) is read live.
     */
    private fun structureOf(p: Project): Any = listOf(
        CompositionFactory.canvasSize(p, PREVIEW_SHORT_SIDE),
        p.canvas,
        p.clips.map { it.copy(filter = "", filterStrength = 0f, adjust = Adjustments(), transitionIn = Transition.NONE) },
        p.overlayVideos.map { it.copy(transform = Transform(), keyframes = emptyList(), chromaKey = null) },
        p.textLayers.map { it.id },
        p.stickerLayers.map { it.id },
        p.audioTracks,
    )

    private fun scheduleRebuild() {
        redrawJob?.cancel()
        rebuildJob?.cancel()
        rebuildJob = viewModelScope.launch {
            delay(120) // coalesce quick successive edits
            rebuildPreview()
        }
    }

    private fun rebuildPreview() {
        val project = history.current
        lastStructure = structureOf(project)
        if (project.clips.isEmpty()) {
            player.stop()
            return
        }
        val size = CompositionFactory.canvasSize(project, PREVIEW_SHORT_SIDE)
        val composition = factory.build(project, live, RenderSpec(size.width, size.height, forPreview = true))
        val positionMs = (_state.value.positionUs / 1000).coerceIn(0, maxOf(0, project.durationUs / 1000 - 1))
        player.setComposition(composition, positionMs)
        redrawWhenReady = true
        player.prepare()
    }

    /**
     * While paused, renders the current frame again so live edits (filters, text, moves) and size
     * changes show at once. Seeking in place decodes a fresh frame at the preview's real size.
     */
    private fun redrawIfPaused(delayMs: Long = 40) {
        redrawJob?.cancel()
        redrawJob = viewModelScope.launch {
            delay(delayMs)
            if (player.isPlaying || scrubbing || player.playbackState == Player.STATE_IDLE) return@launch
            if (rebuildJob?.isActive == true) return@launch // the rebuild shows a fresh frame anyway
            // A seek to the exact same position is skipped by the player, so step 1 ms back and
            // forth: a fresh frame is decoded and the playhead doesn't drift.
            nudge = -nudge
            player.seekTo((player.currentPosition + nudge).coerceAtLeast(0))
        }
    }
    private var nudge = 1L
    private var redrawJob: kotlinx.coroutines.Job? = null

    /** The preview's size changed (e.g. a panel opened or closed). */
    fun onPreviewResized() = redrawIfPaused(delayMs = 120)

    fun togglePlay() {
        if (player.isPlaying) {
            player.pause()
            return
        }
        if (player.playbackState == Player.STATE_ENDED || _state.value.positionUs >= project.durationUs - 50_000) seekTo(0)
        player.play()
    }

    fun pause() = player.pause()

    fun seekTo(timeUs: Long) {
        val clamped = timeUs.coerceIn(0, maxOf(0, project.durationUs - 1))
        _state.update { it.copy(positionUs = clamped) }
        player.seekTo(clamped / 1000)
    }

    /** While the timeline is being dragged, seeks are made fast and approximate. */
    fun setScrubbing(scrubbing: Boolean) {
        this.scrubbing = scrubbing
        runCatching { player.setScrubbingModeEnabled(scrubbing) }
    }

    /* ------------------------------------------------------------------------------------------
     * Selection & panels
     * ---------------------------------------------------------------------------------------- */

    fun select(selection: Selection) = _state.update { it.copy(selection = selection, panel = Panel.NONE) }

    fun openPanel(panel: Panel) = _state.update { it.copy(panel = panel) }

    fun closePanel() = _state.update { it.copy(panel = Panel.NONE) }

    fun clearMessage() = _state.update { it.copy(message = null) }

    private fun toast(message: String) = _state.update { it.copy(message = message) }

    // For actions. UI code reads the same from [EditorUiState] so it redraws when they change.
    val selectedClip: Clip? get() = _state.value.selectedClip
    val selectedLayer: Layer? get() = _state.value.selectedLayer
    val selectedAudio: AudioTrack? get() = _state.value.selectedAudio

    /** Selects the clip under the playhead (the "Edit" tool) and optionally opens a panel. */
    fun selectClipAtPlayhead(panel: Panel = Panel.NONE) {
        if (project.clips.isEmpty()) return
        val clip = project.clips[ProjectEdits.clipIndexAt(project, _state.value.positionUs)]
        _state.update { it.copy(selection = Selection.OfClip(clip.id), panel = panel) }
    }

    /* ------------------------------------------------------------------------------------------
     * Clips
     * ---------------------------------------------------------------------------------------- */

    fun addClips(uris: List<Uri>) = viewModelScope.launch {
        val clips = withContext(Dispatchers.IO) { uris.mapNotNull { MediaImport.clip(app, it) } }
        if (clips.isEmpty()) return@launch toast("Couldn't open those files")
        commit { ProjectEdits.addClips(it, clips) }
        toast(if (clips.size == uris.size) "${clips.size} added" else "${clips.size} of ${uris.size} added (some files couldn't be opened)")
    }

    fun splitAtPlayhead() {
        val before = project
        commit { ProjectEdits.splitAt(it, _state.value.positionUs) }
        toast(if (project != before) "Split" else "Move the playhead inside a clip to split it")
    }

    fun updateSelectedClip(final: Boolean = true, change: (Clip) -> Clip) {
        val id = selectedClip?.id ?: return
        val edit: (Project) -> Project = { ProjectEdits.updateClip(it, id, change) }
        if (final) commit(edit) else preview(edit)
    }

    fun deleteSelected() {
        when (val s = _state.value.selection) {
            is Selection.OfClip -> {
                if (project.clips.size <= 1) return toast("A video needs at least one clip")
                commit { ProjectEdits.deleteClip(it, s.id) }
            }
            is Selection.OfLayer -> commit { ProjectEdits.deleteLayer(it, s.id) }
            is Selection.OfAudio -> commit { ProjectEdits.deleteAudio(it, s.id) }
            Selection.None -> return
        }
        select(Selection.None)
        toast("Deleted")
    }

    fun duplicateSelected() {
        when (val s = _state.value.selection) {
            is Selection.OfClip -> commit { ProjectEdits.duplicateClip(it, s.id) }
            is Selection.OfLayer -> commit { ProjectEdits.duplicateLayer(it, s.id) }
            else -> return
        }
        toast("Duplicated")
    }

    fun moveSelectedClip(offset: Int) {
        val id = selectedClip?.id ?: return
        commit { ProjectEdits.moveClip(it, id, offset) }
    }

    fun applyLookToAll() {
        val clip = selectedClip ?: return
        commit { ProjectEdits.applyLookToAll(it, clip) }
        toast("Applied to all clips")
    }

    fun setTransition(clipId: String, transition: Transition) =
        commit { p -> ProjectEdits.updateClip(p, clipId) { it.copy(transitionIn = transition) } }

    fun applyTransitionToAll(transition: Transition) {
        commit { p -> p.copy(clips = p.clips.mapIndexed { i, c -> if (i == 0) c else c.copy(transitionIn = transition) }) }
        toast("Applied to all cuts")
    }

    /** Dragging a clip's trim handle on the timeline. [deltaUs] is in timeline time. */
    fun trimClipEdge(clipId: String, startEdge: Boolean, deltaUs: Long) = preview { p ->
        ProjectEdits.updateClip(p, clipId) { c ->
            val sourceDelta = (deltaUs * c.speed).toLong()
            if (startEdge) ProjectEdits.trimClip(c, c.trimStartUs + sourceDelta, c.trimEndUs)
            else ProjectEdits.trimClip(c, c.trimStartUs, c.trimEndUs + sourceDelta)
        }
    }

    fun setCanvas(canvas: Canvas) = commit { it.copy(canvas = canvas) }

    /* ------------------------------------------------------------------------------------------
     * Layers: text, stickers, overlay videos
     * ---------------------------------------------------------------------------------------- */

    /**
     * Where a new text or sticker starts: a little before the playhead, so it is already on the
     * frame being shown (that frame's time is at or just before the playhead).
     */
    private fun layerStartUs() = (_state.value.positionUs - 100_000).coerceAtLeast(0)

    fun addText() {
        val (project, layer) = ProjectEdits.addText(project, layerStartUs(), "Your text")
        apply(project, record = true)
        _state.update { it.copy(selection = Selection.OfLayer(layer.id), panel = Panel.TEXT) }
    }

    fun updateText(final: Boolean = true, change: (TextLayer) -> TextLayer) {
        val layer = selectedLayer as? TextLayer ?: return
        val edit: (Project) -> Project = { ProjectEdits.updateLayer(it, change(layer)) }
        if (final) commit(edit) else preview(edit)
    }

    fun addEmoji(emoji: String) {
        val (project, layer) = ProjectEdits.addSticker(project, layerStartUs(), emoji = emoji)
        apply(project, record = true)
        _state.update { it.copy(selection = Selection.OfLayer(layer.id), panel = Panel.NONE) }
    }

    fun addImageSticker(uri: Uri) {
        MediaImport.keepAccess(app, uri)
        val (project, layer) = ProjectEdits.addSticker(project, layerStartUs(), imageUri = uri.toString())
        apply(project, record = true)
        _state.update { it.copy(selection = Selection.OfLayer(layer.id), panel = Panel.NONE) }
    }

    fun addOverlayVideo(uri: Uri) = viewModelScope.launch {
        val overlay = withContext(Dispatchers.IO) { MediaImport.overlay(app, uri, _state.value.positionUs) }
            ?: return@launch toast("Couldn't open that video")
        commit { ProjectEdits.addOverlayVideo(it, overlay) }
        _state.update { it.copy(selection = Selection.OfLayer(overlay.id), panel = Panel.NONE) }
        toast("Overlay added — drag it to move, pinch to resize")
    }

    fun updateSelectedLayer(final: Boolean = true, change: (Layer) -> Layer) {
        val layer = selectedLayer ?: return
        val edit: (Project) -> Project = { ProjectEdits.updateLayer(it, change(layer)) }
        if (final) commit(edit) else preview(edit)
    }

    fun setChromaKey(key: ChromaKey?, final: Boolean = true) = updateSelectedLayer(final) { layer ->
        (layer as? com.adlha.app.model.OverlayVideo)?.copy(chromaKey = key) ?: layer
    }

    /**
     * Moving / pinching a layer on the preview. [dx]/[dy] are fractions of the canvas size,
     * [zoom] multiplies the size and [rotation] adds clockwise degrees.
     */
    fun transformSelectedLayer(dx: Float, dy: Float, zoom: Float, rotation: Float) {
        val layer = selectedLayer ?: return
        val position = _state.value.positionUs
        val t = Keyframes.transformAt(layer, position)
        val updated = t.copy(
            x = (t.x + dx).coerceIn(0f, 1f),
            y = (t.y + dy).coerceIn(0f, 1f),
            width = (t.width * zoom).coerceIn(0.03f, 3f),
            rotation = t.rotation + rotation,
        )
        preview { ProjectEdits.updateLayer(it, ProjectEdits.setLayerTransform(layer, updated, position)) }
    }

    fun setSelectedLayerOpacity(opacity: Float, final: Boolean) {
        val layer = selectedLayer ?: return
        val position = _state.value.positionUs
        val t = Keyframes.transformAt(layer, position).copy(opacity = opacity)
        val edit: (Project) -> Project = { ProjectEdits.updateLayer(it, ProjectEdits.setLayerTransform(layer, t, position)) }
        if (final) commit(edit) else preview(edit)
    }

    fun toggleKeyframe() {
        val layer = selectedLayer ?: return
        val before = layer.keyframes.size
        commit { ProjectEdits.updateLayer(it, ProjectEdits.toggleKeyframe(layer, _state.value.positionUs)) }
        val after = selectedLayer?.keyframes?.size ?: 0
        toast(if (after > before) "Keyframe added — move the playhead, then move the layer" else "Keyframe removed")
    }

    /** Dragging a layer's bar on the timeline: move it, or drag one end. */
    fun dragLayerTiming(layerId: String, mode: DragMode, deltaUs: Long) = preview { p ->
        val layer = ProjectEdits.findLayer(p, layerId) ?: return@preview p
        val updated = when (mode) {
            DragMode.MOVE -> ProjectEdits.moveLayer(layer, layer.startUs + deltaUs, p.durationUs)
            DragMode.START -> ProjectEdits.setLayerTiming(layer, layer.startUs + deltaUs, layer.endUs, p.durationUs)
            DragMode.END -> ProjectEdits.setLayerTiming(layer, layer.startUs, layer.endUs + deltaUs, p.durationUs)
        }
        ProjectEdits.updateLayer(p, updated)
    }

    /* ------------------------------------------------------------------------------------------
     * Audio
     * ---------------------------------------------------------------------------------------- */

    fun addMusic(uri: Uri) = viewModelScope.launch {
        val track = withContext(Dispatchers.IO) { MediaImport.audio(app, uri, AudioKind.MUSIC, 0) }
            ?: return@launch toast("Couldn't open that audio file")
        commit { ProjectEdits.addAudio(it, track) }
        _state.update { it.copy(selection = Selection.OfAudio(track.id), panel = Panel.NONE) }
        toast("Music added")
    }

    fun updateSelectedAudio(final: Boolean = true, change: (AudioTrack) -> AudioTrack) {
        val id = selectedAudio?.id ?: return
        val edit: (Project) -> Project = { ProjectEdits.updateAudio(it, id, change) }
        if (final) commit(edit) else preview(edit)
    }

    fun dragAudioTiming(trackId: String, mode: DragMode, deltaUs: Long) = preview { p ->
        ProjectEdits.updateAudio(p, trackId) { t ->
            when (mode) {
                DragMode.MOVE -> t.copy(startUs = (t.startUs + deltaUs).coerceIn(0, maxOf(0, p.durationUs - t.durationUs)))
                DragMode.START -> {
                    val shift = deltaUs.coerceIn(-t.trimStartUs, t.durationUs - ProjectEdits.MIN_DURATION_US).coerceAtLeast(-t.startUs)
                    t.copy(startUs = t.startUs + shift, trimStartUs = t.trimStartUs + shift)
                }
                DragMode.END -> t.copy(
                    trimEndUs = (t.trimEndUs + deltaUs).coerceIn(t.trimStartUs + ProjectEdits.MIN_DURATION_US, minOf(t.sourceDurationUs, t.trimStartUs + p.durationUs - t.startUs)),
                )
            }
        }
    }

    fun startVoiceover() {
        if (recorder.isRecording) return
        runCatching { recorder.start() }.onFailure { return toast("Couldn't start the microphone") }
        player.volume = 0f // avoid recording the preview's own sound
        _state.update { it.copy(isRecording = true, recordingStartUs = it.positionUs, panel = Panel.AUDIO) }
        if (!player.isPlaying) player.play()
    }

    fun stopVoiceover() {
        if (!recorder.isRecording) return
        player.pause()
        player.volume = 1f
        val file = recorder.stop()
        val start = _state.value.recordingStartUs
        _state.update { it.copy(isRecording = false) }
        if (file == null) return toast("Recording was too short")
        viewModelScope.launch {
            val track = withContext(Dispatchers.IO) { MediaImport.audio(app, Uri.fromFile(file), AudioKind.VOICEOVER, start) }
                ?: return@launch toast("Couldn't read the recording")
            commit { ProjectEdits.addAudio(it, track.copy(name = "Voiceover")) }
            _state.update { it.copy(selection = Selection.OfAudio(track.id), panel = Panel.NONE) }
            toast("Voiceover added")
        }
    }

    /* ------------------------------------------------------------------------------------------
     * Export
     * ---------------------------------------------------------------------------------------- */

    fun estimateVideoBytes(settings: VideoExportSettings) = exporter.estimateVideoBytes(project, settings)

    fun export(format: ExportFormat, video: VideoExportSettings, gif: GifExportSettings) {
        if (project.clips.isEmpty() || exportJob?.isActive == true) return
        player.pause()
        val snapshot = project
        exportJob = viewModelScope.launch {
            _state.update { it.copy(export = ExportState.Running(format, 0f)) }
            try {
                val onProgress: (Float) -> Unit = { p -> _state.update { it.copy(export = ExportState.Running(format, p)) } }
                val exported = when (format) {
                    ExportFormat.VIDEO -> exporter.exportVideo(snapshot, video, onProgress)
                    ExportFormat.GIF -> exporter.exportGif(snapshot, gif, onProgress)
                }
                val size = exported.file.length()
                val uri = withContext(Dispatchers.IO) {
                    GallerySaver.save(app, exported.file, exported.mimeType, exported.file.name).also { exported.file.delete() }
                }
                _state.update { it.copy(export = ExportState.Done(uri, exported.mimeType, format, exported.width, exported.height, size)) }
            } catch (e: CancellationException) {
                _state.update { it.copy(export = ExportState.Idle) }
                throw e
            } catch (e: Exception) {
                _state.update { it.copy(export = ExportState.Failed(e.message ?: e.javaClass.simpleName)) }
            }
        }
    }

    fun cancelExport() {
        exportJob?.cancel()
        _state.update { it.copy(export = ExportState.Idle) }
    }

    fun dismissExport() = _state.update { it.copy(export = ExportState.Idle) }

    /* ------------------------------------------------------------------------------------------
     * Saving & cleanup
     * ---------------------------------------------------------------------------------------- */

    private fun scheduleSave() {
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(600)
            val snapshot = history.current
            withContext(Dispatchers.IO) { drafts.save(snapshot) }
        }
    }

    /** Saves right away (when leaving the editor). */
    fun saveNow() {
        saveJob?.cancel()
        if (history.current.clips.isNotEmpty()) drafts.save(history.current)
    }

    override fun onCleared() {
        recorder.stopAndDiscard()
        saveNow()
        player.release()
        thumbnails.release()
        super.onCleared()
    }

    enum class DragMode { MOVE, START, END }

    companion object {
        /** Preview resolution (short side). Export uses the resolution the user picks. */
        const val PREVIEW_SHORT_SIDE = 720

        fun factory(application: Application, projectId: String) = object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T = EditorViewModel(application, projectId) as T
        }
    }
}
