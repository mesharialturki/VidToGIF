package com.videoeditor.app.ui.editor

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Opacity
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PictureInPicture
import androidx.compose.material.icons.filled.RotateRight
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Title
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material.icons.filled.Edit
import androidx.compose.runtime.Composable
import androidx.media3.common.util.UnstableApi
import com.videoeditor.app.editor.EditorUiState
import com.videoeditor.app.editor.EditorViewModel
import com.videoeditor.app.editor.Panel
import com.videoeditor.app.editor.Selection
import com.videoeditor.app.model.OverlayVideo
import com.videoeditor.app.model.StickerLayer
import com.videoeditor.app.model.TextLayer
import com.videoeditor.app.ui.components.ToolButton
import com.videoeditor.app.ui.components.ToolRow
import com.videoeditor.app.ui.theme.AppColors

/** Actions that need the system pickers; provided by the editor screen. */
class EditorPickers(
    val addClips: () -> Unit,
    val addOverlay: () -> Unit,
    val addImageSticker: () -> Unit,
    val addMusic: () -> Unit,
    val recordVoiceover: () -> Unit,
)

/**
 * The bottom toolbar. Its tools change with the selection, like in big editing apps: nothing
 * selected shows "add" tools; a selected clip shows clip tools, and so on.
 */
@UnstableApi
@Composable
fun EditorToolbar(viewModel: EditorViewModel, state: EditorUiState, pickers: EditorPickers) {
    val open = { panel: Panel -> viewModel.openPanel(panel) }
    ToolRow {
        when (val selection = state.selection) {
            Selection.None -> {
                ToolButton(Icons.Default.Edit, "Edit", { viewModel.selectClipAtPlayhead() })
                ToolButton(Icons.Default.ContentCut, "Split", viewModel::splitAtPlayhead)
                ToolButton(Icons.Default.MusicNote, "Audio", { open(Panel.AUDIO) })
                ToolButton(Icons.Default.Title, "Text", viewModel::addText)
                ToolButton(Icons.Default.EmojiEmotions, "Stickers", { open(Panel.STICKERS) })
                ToolButton(Icons.Default.PictureInPicture, "Overlay", pickers.addOverlay)
                ToolButton(Icons.Default.AutoAwesome, "Filters", { viewModel.selectClipAtPlayhead(Panel.FILTERS) })
                ToolButton(Icons.Default.AspectRatio, "Canvas", { open(Panel.CANVAS) })
                ToolButton(Icons.Default.Mic, "Voiceover", pickers.recordVoiceover)
            }

            is Selection.OfClip -> {
                val index = state.project.clips.indexOfFirst { it.id == selection.id }
                ToolButton(Icons.Default.Close, "Close", { viewModel.select(Selection.None) }, tint = AppColors.TextDim)
                ToolButton(Icons.Default.ContentCut, "Split", viewModel::splitAtPlayhead)
                ToolButton(Icons.Default.Speed, "Speed", { open(Panel.SPEED) })
                ToolButton(Icons.AutoMirrored.Filled.VolumeUp, "Volume", { open(Panel.VOLUME) })
                ToolButton(Icons.Default.AutoAwesome, "Filters", { open(Panel.FILTERS) })
                ToolButton(Icons.Default.Tune, "Adjust", { open(Panel.ADJUST) })
                ToolButton(Icons.AutoMirrored.Filled.CompareArrows, "Transition", { open(Panel.TRANSITION) }, enabled = index > 0)
                ToolButton(Icons.Default.RotateRight, "Rotate", { viewModel.updateSelectedClip { it.copy(rotation = (it.rotation + 90) % 360) } })
                ToolButton(Icons.Default.Flip, "Mirror", { viewModel.updateSelectedClip { it.copy(flipHorizontal = !it.flipHorizontal) } })
                ToolButton(Icons.Default.ContentCopy, "Duplicate", viewModel::duplicateSelected)
                ToolButton(Icons.AutoMirrored.Filled.ArrowBack, "Earlier", { viewModel.moveSelectedClip(-1) }, enabled = index > 0)
                ToolButton(Icons.AutoMirrored.Filled.ArrowForward, "Later", { viewModel.moveSelectedClip(1) }, enabled = index < state.project.clips.size - 1)
                ToolButton(Icons.Default.DeleteOutline, "Delete", viewModel::deleteSelected, tint = AppColors.Danger, enabled = state.project.clips.size > 1)
            }

            is Selection.OfLayer -> {
                val layer = viewModel.selectedLayer
                ToolButton(Icons.Default.Close, "Close", { viewModel.select(Selection.None) }, tint = AppColors.TextDim)
                if (layer is TextLayer) {
                    ToolButton(Icons.Default.Keyboard, "Edit text", { open(Panel.TEXT) })
                    ToolButton(Icons.Default.Palette, "Style", { open(Panel.TEXT_STYLE) })
                }
                if (layer is OverlayVideo) {
                    ToolButton(Icons.Default.Wallpaper, "Green screen", { open(Panel.GREEN_SCREEN) }, highlighted = layer.chromaKey != null)
                    ToolButton(Icons.AutoMirrored.Filled.VolumeUp, "Volume", { open(Panel.VOLUME) })
                }
                if (layer is StickerLayer) {
                    ToolButton(Icons.Default.EmojiEmotions, "Add more", { open(Panel.STICKERS) })
                }
                ToolButton(Icons.Default.Opacity, "Opacity", { open(Panel.OPACITY) })
                ToolButton(Icons.Default.ContentCopy, "Duplicate", viewModel::duplicateSelected)
                ToolButton(Icons.Default.DeleteOutline, "Delete", viewModel::deleteSelected, tint = AppColors.Danger)
            }

            is Selection.OfAudio -> {
                ToolButton(Icons.Default.Close, "Close", { viewModel.select(Selection.None) }, tint = AppColors.TextDim)
                ToolButton(Icons.AutoMirrored.Filled.VolumeUp, "Volume", { open(Panel.VOLUME) })
                ToolButton(Icons.Default.GraphicEq, "Fade", { open(Panel.FADE) })
                ToolButton(Icons.Default.DeleteOutline, "Delete", viewModel::deleteSelected, tint = AppColors.Danger)
            }
        }
    }
}
