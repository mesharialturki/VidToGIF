package com.videoeditor.app.ui.home

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.videoeditor.app.data.DraftStore
import com.videoeditor.app.data.MediaImport
import com.videoeditor.app.engine.Thumbnails
import com.videoeditor.app.model.Project
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class HomeUiState(
    val drafts: List<Project> = emptyList(),
    val isCreating: Boolean = false,
    val message: String? = null,
)

class HomeViewModel(application: Application) : AndroidViewModel(application) {
    private val store = DraftStore(application)
    val thumbnails = Thumbnails(application)

    private val _state = MutableStateFlow(HomeUiState())
    val state: StateFlow<HomeUiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() = viewModelScope.launch {
        val drafts = withContext(Dispatchers.IO) { store.list() }
        _state.update { it.copy(drafts = drafts) }
    }

    /** Builds a project from picked files, saves it and reports its id. */
    fun create(uris: List<Uri>, onCreated: (String) -> Unit) = viewModelScope.launch {
        if (uris.isEmpty()) return@launch
        _state.update { it.copy(isCreating = true) }
        val project = withContext(Dispatchers.IO) {
            val app = getApplication<Application>()
            val clips = MediaImport.chronological(app, uris).mapNotNull { MediaImport.clip(app, it) }
            if (clips.isEmpty()) null else Project(clips = clips).also(store::save)
        }
        _state.update {
            it.copy(
                isCreating = false,
                message = when {
                    project == null -> "Sorry, those files couldn't be opened."
                    project.clips.size < uris.size -> "${uris.size - project.clips.size} file(s) couldn't be opened and were skipped."
                    else -> null
                },
            )
        }
        if (project != null) onCreated(project.id)
    }

    fun delete(id: String) = viewModelScope.launch {
        withContext(Dispatchers.IO) { store.delete(id) }
        refresh()
    }

    fun clearMessage() = _state.update { it.copy(message = null) }

    override fun onCleared() {
        thumbnails.release()
        super.onCleared()
    }
}
