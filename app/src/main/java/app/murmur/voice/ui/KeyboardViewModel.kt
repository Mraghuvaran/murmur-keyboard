package app.murmur.voice.ui

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.murmur.voice.AppContainer
import app.murmur.voice.asr.ModelRepository
import app.murmur.voice.data.KeyboardSettings
import app.murmur.voice.data.ModelPack
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

class KeyboardViewModel(
    private val context: Context,
    val settings: KeyboardSettings,
    private val models: ModelRepository,
) : ViewModel() {
    val packs: StateFlow<List<ModelPack>> get() = models.packs
    val installed get() = models.installed
    val downloads get() = models.downloads
    val errors get() = models.errors

    init { viewModelScope.launch { models.initialize() } }

    fun download(pack: ModelPack) { viewModelScope.launch { models.download(pack) } }
    fun delete(pack: ModelPack) { viewModelScope.launch { models.delete(pack) } }

    class Factory(private val context: Context, private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            KeyboardViewModel(context, container.settingsKeyboard, container.models) as T
    }
}
