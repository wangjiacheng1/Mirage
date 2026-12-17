package com.mirage.android.page.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.mirage.android.app.MirageContainer
import com.mirage.android.data.AppSettingsRepository
import com.mirage.android.data.AppSettingsState
import com.mirage.android.ui.theme.ThemeMode
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** 全局设置页的状态入口。 */
class SettingsViewModel(
    private val repository: AppSettingsRepository,
    private val onNarrativeChanged: () -> Unit,
) : ViewModel() {

    /** 与聊天共用同一份设置，不把模型或叙事预设再复制进聊天状态。 */
    val state: StateFlow<AppSettingsState> = repository.state

    init {
        viewModelScope.launch { repository.refreshCredentialPresence() }
    }

    fun selectProvider(providerId: String) {
        viewModelScope.launch { repository.selectProvider(providerId) }
    }

    fun updateModelId(value: String) = repository.updateModelId(value)

    fun saveCredential(secret: String) {
        viewModelScope.launch { repository.saveCredential(secret) }
    }

    fun clearCredential() {
        viewModelScope.launch { repository.clearCredential() }
    }

    fun updateNarrativePreset(text: String) {
        repository.updateNarrativePreset(text)
        onNarrativeChanged()
    }

    fun resetNarrativePreset() {
        repository.resetNarrativePreset()
        onNarrativeChanged()
    }

    fun setNarrativePresetEnabled(enabled: Boolean) {
        repository.setNarrativePresetEnabled(enabled)
        onNarrativeChanged()
    }

    fun setThemeMode(mode: ThemeMode) = repository.setThemeMode(mode)

    fun dismissIssue() = repository.dismissIssue()

    class Factory(
        private val container: MirageContainer,
        private val onNarrativeChanged: () -> Unit,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = SettingsViewModel(
            repository = container.appSettings,
            onNarrativeChanged = onNarrativeChanged,
        ) as T
    }
}
