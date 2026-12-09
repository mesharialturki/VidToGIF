package com.videoeditor.app

import android.app.Application
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import com.videoeditor.app.editor.EditorViewModel
import com.videoeditor.app.ui.editor.EditorScreen
import com.videoeditor.app.ui.home.HomeScreen
import com.videoeditor.app.ui.home.HomeViewModel
import com.videoeditor.app.ui.theme.VideoEditorTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { VideoEditorTheme { VideoEditorApp() } }
    }
}

/** Two screens: Home (new project + drafts) and the editor for one project. */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun VideoEditorApp() {
    var openProjectId by rememberSaveable { mutableStateOf<String?>(null) }
    val home: HomeViewModel = viewModel()
    val projectId = openProjectId
    if (projectId == null) {
        HomeScreen(home, onOpenProject = { openProjectId = it })
    } else {
        EditorSession(projectId) {
            openProjectId = null
            home.refresh()
        }
    }
}

/**
 * Gives each opened project its own [EditorViewModel], released (player, files) when the user goes
 * back to Home.
 */
@UnstableApi
@Composable
private fun EditorSession(projectId: String, onHome: () -> Unit) {
    val owner = remember(projectId) {
        object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }
    }
    DisposableEffect(owner) { onDispose { owner.viewModelStore.clear() } }
    val application = LocalContext.current.applicationContext as Application
    CompositionLocalProvider(LocalViewModelStoreOwner provides owner) {
        val editor: EditorViewModel = viewModel(factory = EditorViewModel.factory(application, projectId))
        EditorScreen(editor, onHome)
    }
}
