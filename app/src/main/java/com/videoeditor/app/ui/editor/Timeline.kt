package com.videoeditor.app.ui.editor

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import com.videoeditor.app.editor.EditorUiState
import com.videoeditor.app.editor.EditorViewModel
import com.videoeditor.app.editor.EditorViewModel.DragMode
import com.videoeditor.app.editor.Panel
import com.videoeditor.app.editor.Selection
import com.videoeditor.app.model.AudioKind
import com.videoeditor.app.model.Clip
import com.videoeditor.app.model.Layer
import com.videoeditor.app.model.OverlayVideo
import com.videoeditor.app.model.StickerLayer
import com.videoeditor.app.model.TextLayer
import com.videoeditor.app.model.Transition
import com.videoeditor.app.ui.theme.AppColors
import kotlin.math.roundToInt

private val CLIP_TRACK_HEIGHT = 56.dp
private val LAYER_TRACK_HEIGHT = 30.dp
private val HANDLE_WIDTH = 14.dp

/**
 * The timeline. The white line in the middle is the playhead: scroll to move through the video.
 * Pinch with two fingers to zoom. Tap a clip or bar to select it; drag the handles of a selected
 * item to trim it, or drag a bar to move it in time.
 */
@UnstableApi
@Composable
fun Timeline(viewModel: EditorViewModel, state: EditorUiState, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    var pxPerSecond by remember { mutableFloatStateOf(with(density) { 72.dp.toPx() }) }
    val project = state.project
    val scroll = rememberScrollState()
    val isDragged by scroll.interactionSource.collectIsDraggedAsState()
    var userScrolling by remember { mutableStateOf(false) }
    val latestPps by rememberUpdatedState(pxPerSecond)

    // The user scrolling the timeline moves the playhead …
    LaunchedEffect(isDragged) {
        if (isDragged) {
            userScrolling = true
            viewModel.pause()
            viewModel.setScrubbing(true)
        }
    }
    LaunchedEffect(scroll.isScrollInProgress) {
        if (!scroll.isScrollInProgress && userScrolling) {
            userScrolling = false
            viewModel.setScrubbing(false)
        }
    }
    LaunchedEffect(scroll) {
        snapshotFlow { scroll.value }.collect { value ->
            if (userScrolling) viewModel.seekTo((value / latestPps * 1_000_000).toLong())
        }
    }
    // … and playback (or any other seek) scrolls the timeline.
    LaunchedEffect(state.positionUs, pxPerSecond) {
        if (!userScrolling) scroll.scrollTo((state.positionUs / 1_000_000f * pxPerSecond).roundToInt())
    }

    BoxWithConstraints(
        modifier
            .fillMaxWidth()
            .background(AppColors.Background)
            .pointerInput(Unit) {
                // Two-finger pinch zooms the timeline (one finger still scrolls).
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        if (event.changes.size >= 2) {
                            val zoom = event.calculateZoom()
                            if (zoom != 1f) {
                                pxPerSecond = (pxPerSecond * zoom).coerceIn(with(density) { 8.dp.toPx() }, with(density) { 400.dp.toPx() })
                                event.changes.forEach { it.consume() }
                            }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .testTag("timeline"),
    ) {
        val halfWidth = maxWidth / 2
        val pps = pxPerSecond
        fun usToDp(us: Long): Dp = with(density) { (us / 1_000_000f * pps).toDp() }
        val totalWidth = usToDp(project.durationUs)

        Row(Modifier.fillMaxSize().horizontalScroll(scroll)) {
            Spacer(Modifier.width(halfWidth))
            Column(Modifier.width(totalWidth).padding(vertical = 6.dp)) {
                Ruler(project.durationUs, pps, Modifier.fillMaxWidth().height(16.dp))
                Spacer(Modifier.height(4.dp))
                ClipTrack(viewModel, state, pps, ::usToDp)
                LayerTracks(viewModel, state, pps, ::usToDp)
            }
            Spacer(Modifier.width(halfWidth))
        }

        // Playhead
        Box(
            Modifier
                .align(Alignment.TopCenter)
                .width(2.dp)
                .fillMaxHeight()
                .background(Color.White),
        )
    }
}

@Composable
private fun Ruler(durationUs: Long, pxPerSecond: Float, modifier: Modifier) {
    val density = LocalDensity.current
    val step = when {
        pxPerSecond > with(density) { 120.dp.toPx() } -> 1
        pxPerSecond > with(density) { 40.dp.toPx() } -> 2
        pxPerSecond > with(density) { 16.dp.toPx() } -> 5
        else -> 15
    }
    Box(modifier) {
        val seconds = (durationUs / 1_000_000).toInt()
        for (s in 0..seconds step step) {
            Text(
                "%d:%02d".format(s / 60, s % 60),
                style = MaterialTheme.typography.labelSmall,
                color = AppColors.TextDim,
                modifier = Modifier.offset(x = with(density) { (s * pxPerSecond).toDp() }),
            )
        }
    }
}

/* ------------------------------------------------------------------------------------------------
 * Main clip track
 * ---------------------------------------------------------------------------------------------- */

@UnstableApi
@Composable
private fun ClipTrack(viewModel: EditorViewModel, state: EditorUiState, pps: Float, usToDp: (Long) -> Dp) {
    val project = state.project
    val starts = project.clipStartsUs
    Box(Modifier.height(CLIP_TRACK_HEIGHT)) {
        project.clips.forEachIndexed { index, clip ->
            val selected = (state.selection as? Selection.OfClip)?.id == clip.id
            ClipItem(
                viewModel = viewModel,
                clip = clip,
                selected = selected,
                pps = pps,
                modifier = Modifier.offset(x = usToDp(starts[index])).width(usToDp(clip.durationUs)),
            )
        }
        // Transition buttons sit on each cut between two clips.
        for (index in 1 until project.clips.size) {
            val clip = project.clips[index]
            val active = clip.transitionIn != Transition.NONE
            Box(
                Modifier
                    .offset(x = usToDp(starts[index]) - 12.dp, y = CLIP_TRACK_HEIGHT / 2 - 12.dp)
                    .size(24.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (active) AppColors.Accent else Color.White)
                    .clickable(role = Role.Button) {
                        viewModel.select(Selection.OfClip(clip.id))
                        viewModel.openPanel(Panel.TRANSITION)
                    }
                    .testTag("transition:$index"),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (active) Icons.AutoMirrored.Filled.CompareArrows else Icons.Default.Add,
                    contentDescription = "Transition before clip ${index + 1}",
                    tint = Color(0xFF04122B),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@UnstableApi
@Composable
private fun ClipItem(viewModel: EditorViewModel, clip: Clip, selected: Boolean, pps: Float, modifier: Modifier) {
    val density = LocalDensity.current
    val tileWidth = 40.dp
    Box(
        modifier
            .fillMaxHeight()
            .padding(horizontal = 1.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(AppColors.SurfaceHigh)
            .border(if (selected) 2.dp else 0.dp, if (selected) AppColors.Accent else Color.Transparent, RoundedCornerShape(8.dp))
            .clickable(role = Role.Button) { viewModel.select(if (selected) Selection.None else Selection.OfClip(clip.id)) }
            .testTag("clip:${clip.id}"),
    ) {
        // Film strip of thumbnails.
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val tiles = (maxWidth / tileWidth).toInt() + 1
            Row {
                repeat(tiles) { tile ->
                    val timelineUs = (with(density) { (tileWidth * tile).toPx() } / pps * 1_000_000).toLong()
                    val sourceUs = clip.sourceTimeUs(timelineUs)
                    val bitmap by produceState<Bitmap?>(null, clip.uri, sourceUs / 250_000) {
                        value = viewModel.thumbnails.frame(clip.uri, clip.kind, sourceUs, 120)
                    }
                    Box(Modifier.width(tileWidth).fillMaxHeight()) {
                        bitmap?.let { Image(it.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
                    }
                }
            }
        }
        if (clip.speed != 1f) {
            Text(
                "${"%.2g".format(clip.speed)}×",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                modifier = Modifier.align(Alignment.BottomStart).padding(4.dp).background(Color(0x99000000), RoundedCornerShape(4.dp)).padding(horizontal = 4.dp),
            )
        }
        if (selected) {
            TrimHandle(viewModel, Modifier.align(Alignment.CenterStart), "trim:start") { dx ->
                viewModel.trimClipEdge(clip.id, startEdge = true, deltaUs = (dx / pps * 1_000_000).toLong())
            }
            TrimHandle(viewModel, Modifier.align(Alignment.CenterEnd), "trim:end") { dx ->
                viewModel.trimClipEdge(clip.id, startEdge = false, deltaUs = (dx / pps * 1_000_000).toLong())
            }
        }
    }
}

/** A draggable handle on the edge of a selected item; one drag is one undo step. */
@UnstableApi
@Composable
private fun TrimHandle(viewModel: EditorViewModel, modifier: Modifier, tag: String, onDrag: (Float) -> Unit) {
    val latestOnDrag by rememberUpdatedState(onDrag)
    Box(
        modifier
            .width(HANDLE_WIDTH)
            .fillMaxHeight()
            .background(AppColors.Accent)
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { viewModel.beginGesture() },
                    onDragEnd = { viewModel.endGesture() },
                    onDragCancel = { viewModel.endGesture() },
                ) { change, dragAmount ->
                    change.consume()
                    latestOnDrag(dragAmount)
                }
            }
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.width(3.dp).height(18.dp).background(Color(0xFF04122B), RoundedCornerShape(2.dp)))
    }
}

/* ------------------------------------------------------------------------------------------------
 * Layer and audio tracks
 * ---------------------------------------------------------------------------------------------- */

@UnstableApi
@Composable
private fun LayerTracks(viewModel: EditorViewModel, state: EditorUiState, pps: Float, usToDp: (Long) -> Dp) {
    val p = state.project
    val rows = listOf(
        p.overlayVideos to AppColors.OverlayTrack,
        p.stickerLayers to AppColors.StickerTrack,
        p.textLayers to AppColors.TextTrack,
    )
    rows.forEach { (layers, color) ->
        layers.forEach { layer ->
            Spacer(Modifier.height(4.dp))
            TimedBar(
                viewModel = viewModel,
                startUs = layer.startUs,
                durationUs = layer.durationUs,
                label = layerLabel(layer),
                color = color,
                selected = (state.selection as? Selection.OfLayer)?.id == layer.id,
                keyframeTimesUs = layer.keyframes.map { it.timeUs },
                pps = pps,
                usToDp = usToDp,
                tag = "layer:${layer.id}",
                onSelect = { selected -> viewModel.select(if (selected) Selection.None else Selection.OfLayer(layer.id)) },
                onDrag = { mode, deltaUs -> viewModel.dragLayerTiming(layer.id, mode, deltaUs) },
            )
        }
    }
    p.audioTracks.forEach { track ->
        Spacer(Modifier.height(4.dp))
        TimedBar(
            viewModel = viewModel,
            startUs = track.startUs,
            durationUs = track.durationUs,
            label = (if (track.kind == AudioKind.MUSIC) "♪ " else "🎙 ") + track.name.ifBlank { if (track.kind == AudioKind.MUSIC) "Music" else "Voiceover" },
            color = if (track.kind == AudioKind.MUSIC) AppColors.MusicTrack else AppColors.VoiceTrack,
            selected = (state.selection as? Selection.OfAudio)?.id == track.id,
            keyframeTimesUs = emptyList(),
            pps = pps,
            usToDp = usToDp,
            tag = "audio:${track.id}",
            onSelect = { selected -> viewModel.select(if (selected) Selection.None else Selection.OfAudio(track.id)) },
            onDrag = { mode, deltaUs -> viewModel.dragAudioTiming(track.id, mode, deltaUs) },
        )
    }
}

private fun layerLabel(layer: Layer) = when (layer) {
    is TextLayer -> "T  " + layer.text.replace('\n', ' ')
    is StickerLayer -> layer.emoji ?: "🖼 Image"
    is OverlayVideo -> (if (layer.chromaKey != null) "🟩 " else "▣ ") + layer.name.ifBlank { "Overlay" }
}

@UnstableApi
@Composable
private fun TimedBar(
    viewModel: EditorViewModel,
    startUs: Long,
    durationUs: Long,
    label: String,
    color: Color,
    selected: Boolean,
    keyframeTimesUs: List<Long>,
    pps: Float,
    usToDp: (Long) -> Dp,
    tag: String,
    onSelect: (wasSelected: Boolean) -> Unit,
    onDrag: (DragMode, Long) -> Unit,
) {
    val toUs = { px: Float -> (px / pps * 1_000_000).toLong() }
    Box(
        Modifier
            .offset(x = usToDp(startUs))
            .width(usToDp(durationUs))
            .height(LAYER_TRACK_HEIGHT)
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) color else color.copy(alpha = 0.55f))
            .border(if (selected) 2.dp else 0.dp, if (selected) Color.White else Color.Transparent, RoundedCornerShape(6.dp))
            .then(
                if (selected) {
                    Modifier.pointerInput(pps) {
                        detectHorizontalDragGestures(
                            onDragStart = { viewModel.beginGesture() },
                            onDragEnd = { viewModel.endGesture() },
                            onDragCancel = { viewModel.endGesture() },
                        ) { change, dx ->
                            change.consume()
                            onDrag(DragMode.MOVE, toUs(dx))
                        }
                    }
                } else {
                    Modifier
                },
            )
            .clickable(role = Role.Button) { onSelect(selected) }
            .testTag(tag),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.CenterStart).padding(horizontal = if (selected) HANDLE_WIDTH + 4.dp else 8.dp),
        )
        // Keyframe diamonds.
        Canvas(Modifier.fillMaxSize()) {
            keyframeTimesUs.forEach { t ->
                val x = t / 1_000_000f * pps
                rotate(45f, pivot = Offset(x, size.height / 2)) {
                    drawRect(Color.White, topLeft = Offset(x - 5f, size.height / 2 - 5f), size = androidx.compose.ui.geometry.Size(10f, 10f))
                }
            }
        }
        if (selected) {
            TrimHandle(viewModel, Modifier.align(Alignment.CenterStart), "$tag:start") { dx -> onDrag(DragMode.START, toUs(dx)) }
            TrimHandle(viewModel, Modifier.align(Alignment.CenterEnd), "$tag:end") { dx -> onDrag(DragMode.END, toUs(dx)) }
        }
    }
}
