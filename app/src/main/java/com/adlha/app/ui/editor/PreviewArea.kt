package com.adlha.app.ui.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import android.view.SurfaceView
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import com.adlha.app.editor.EditorUiState
import com.adlha.app.editor.EditorViewModel
import com.adlha.app.editor.Selection
import com.adlha.app.engine.CompositionFactory
import com.adlha.app.model.Keyframes
import com.adlha.app.model.Layer
import com.adlha.app.model.OverlayVideo
import com.adlha.app.ui.theme.AppColors
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * The video preview. Tap a text, sticker or overlay to select it; drag to move it and pinch to
 * resize and rotate. Tapping empty space plays/pauses.
 */
@UnstableApi
@Composable
fun PreviewArea(viewModel: EditorViewModel, state: EditorUiState, modifier: Modifier = Modifier) {
    val project = state.project
    val canvas = CompositionFactory.canvasSize(project, EditorViewModel.PREVIEW_SHORT_SIDE)
    val aspect = canvas.width.toFloat() / canvas.height
    val currentState = rememberUpdatedState(state)
    val touchSlop = LocalViewConfiguration.current.touchSlop

    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        Box(Modifier.aspectRatio(aspect).background(Color.Black).onSizeChanged { viewModel.onPreviewResized() }.testTag("preview")) {
            if (project.clips.isNotEmpty()) VideoSurface(viewModel, canvas.width, canvas.height)

            Canvas(
                Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        awaitEachGesture {
                            val down = awaitFirstDown(requireUnconsumed = false)
                            val s = currentState.value
                            val area = Size(size.width.toFloat(), size.height.toFloat())
                            val hit = layerAt(viewModel, s, down.position, area)
                            val selected = s.selectedLayer
                            // Dragging works on the selected layer, or on a layer the finger lands on.
                            val target = when {
                                selected != null && hit?.id == selected.id -> selected
                                hit != null -> hit
                                else -> selected?.takeIf { s.selection is Selection.OfLayer }
                            }
                            var moved = false
                            var transforming = false
                            var totalMove = Offset.Zero
                            do {
                                val event = awaitPointerEvent()
                                val pan = event.calculatePan()
                                val zoom = event.calculateZoom()
                                val rotation = event.calculateRotation()
                                totalMove += pan
                                if (!moved && (abs(totalMove.x) + abs(totalMove.y) > touchSlop || event.changes.size > 1)) moved = true
                                if (moved && target != null) {
                                    if (!transforming) {
                                        transforming = true
                                        if (s.selectedLayer?.id != target.id) viewModel.select(Selection.OfLayer(target.id))
                                        viewModel.pause()
                                        viewModel.beginGesture()
                                    }
                                    viewModel.transformSelectedLayer(pan.x / area.width, pan.y / area.height, zoom, rotation)
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                }
                            } while (event.changes.any { it.pressed })

                            if (transforming) {
                                viewModel.endGesture()
                            } else if (!moved) {
                                when {
                                    hit != null -> viewModel.select(Selection.OfLayer(hit.id))
                                    s.selection is Selection.OfLayer -> viewModel.select(Selection.None)
                                    else -> viewModel.togglePlay()
                                }
                            }
                        }
                    },
            ) {
                val layer = state.selectedLayer ?: return@Canvas
                if (!layer.isVisibleAt(state.positionUs)) return@Canvas
                val box = layerBox(viewModel, layer, state.positionUs, size) ?: return@Canvas
                rotate(box.rotation, pivot = box.center) {
                    val topLeft = Offset(box.center.x - box.width / 2, box.center.y - box.height / 2)
                    drawRect(
                        color = AppColors.Accent,
                        topLeft = topLeft,
                        size = Size(box.width, box.height),
                        style = Stroke(width = 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))),
                    )
                    val r = 5.dp.toPx()
                    listOf(topLeft, topLeft + Offset(box.width, 0f), topLeft + Offset(0f, box.height), topLeft + Offset(box.width, box.height))
                        .forEach { drawCircle(Color.White, r, it) }
                }
            }
        }
    }
}

/** A layer's on-screen rectangle (centre, size, clockwise rotation in degrees). */
private data class LayerBox(val center: Offset, val width: Float, val height: Float, val rotation: Float)

private fun layerBox(viewModel: EditorViewModel, layer: Layer, timeUs: Long, area: Size): LayerBox? {
    val (contentW, contentH) = when (layer) {
        is OverlayVideo -> layer.width to layer.height
        else -> viewModel.bitmaps.bitmapFor(layer)?.let { it.width to it.height } ?: return null
    }
    val t = Keyframes.transformAt(layer, timeUs)
    val w = t.width * area.width
    val h = w * contentH / contentW.coerceAtLeast(1)
    return LayerBox(Offset(t.x * area.width, t.y * area.height), w, h, t.rotation)
}

/** The top-most visible layer under [point], if any. */
private fun layerAt(viewModel: EditorViewModel, state: EditorUiState, point: Offset, area: Size): Layer? {
    val p = state.project
    val topFirst: List<Layer> = p.textLayers.reversed() + p.stickerLayers.reversed() + p.overlayVideos.reversed()
    val slack = 12f
    return topFirst.firstOrNull { layer ->
        if (!layer.isVisibleAt(state.positionUs)) return@firstOrNull false
        val box = layerBox(viewModel, layer, state.positionUs, area) ?: return@firstOrNull false
        // Rotate the touch point into the layer's own (unrotated) frame.
        val angle = Math.toRadians(-box.rotation.toDouble())
        val dx = point.x - box.center.x
        val dy = point.y - box.center.y
        val rx = dx * cos(angle) - dy * sin(angle)
        val ry = dx * sin(angle) + dy * cos(angle)
        abs(rx) <= box.width / 2 + slack && abs(ry) <= box.height / 2 + slack
    }
}

/**
 * The player's output. The surface keeps a fixed buffer size (the preview canvas) and Android
 * scales it to fit the view, so opening a panel or the keyboard never leaves a stale or
 * wrongly-sized frame on screen.
 */
@UnstableApi
@Composable
private fun VideoSurface(viewModel: EditorViewModel, width: Int, height: Int) {
    val context = LocalContext.current
    val view = remember { SurfaceView(context) }
    DisposableEffect(view) {
        viewModel.player.setVideoSurfaceView(view)
        onDispose { viewModel.player.clearVideoSurfaceView(view) }
    }
    AndroidView(
        factory = { view },
        modifier = Modifier.fillMaxSize(),
        update = { it.holder.setFixedSize(width, height) },
    )
}
