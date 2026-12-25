package com.mirage.android.page.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.mirage.android.app.MirageContainer
import com.mirage.android.data.AppSettingsRepository
import com.mirage.android.data.AppSettingsState
import com.mirage.android.data.ConfigIssue
import com.mirage.android.data.ModelCatalogStore
import com.mirage.android.ui.theme.ThemeMode
import com.mirage.engine.credential.CredentialStore
import com.mirage.engine.llm.ModelCatalogClient
import com.mirage.engine.llm.ModelCatalogResult
import com.mirage.engine.llm.ModelInfo
import com.mirage.engine.llm.ProviderCatalog
import com.mirage.engine.llm.StreamError
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** 设置页可展示的模型目录、刷新进度和收藏。 */
data class ModelCatalogUiState(
    val models: List<ModelInfo> = emptyList(),
    val favorites: Set<String> = emptySet(),
    val loading: Boolean = false,
    val error: StreamError? = null,
)

/** 全局设置页的状态入口。 */
class SettingsViewModel(
    private val repository: AppSettingsRepository,
    private val credentialStore: CredentialStore,
    private val modelCatalogClient: ModelCatalogClient,
    private val modelCatalogStore: ModelCatalogStore,
    private val onNarrativeChanged: () -> Unit,
) : ViewModel() {

    /** 与聊天共用同一份设置，不把模型或叙事预设再复制进聊天状态。 */
    val state: StateFlow<AppSettingsState> = repository.state

    private val _catalog = MutableStateFlow(ModelCatalogUiState())
    val catalog: StateFlow<ModelCatalogUiState> = _catalog.asStateFlow()
    private var catalogJob: Job? = null

    init {
        viewModelScope.launch { repository.refreshCredentialPresence() }
        // 开设置页先读缓存。没有缓存才访问一次模型目录接口，不会强迫用户反复等待。
        loadCatalog(forceRefresh = false)
    }

    fun selectProvider(providerId: String) {
        viewModelScope.launch {
            repository.selectProvider(providerId)
            loadCatalog(forceRefresh = false)
        }
    }

    /** 手动刷新模型目录，不生成任何正文。 */
    fun refreshModels() = loadCatalog(forceRefresh = true)

    /** 选中模型只在用户明确点选时生效，不因拉取列表完成而自动替换。 */
    fun updateModelId(value: String) = repository.updateModelId(value)

    fun toggleModelFavorite(modelId: String) {
        val favorites = modelCatalogStore.toggleFavorite(state.value.providerId, modelId)
        _catalog.update { it.copy(favorites = favorites) }
    }

    fun saveCredential(secret: String) {
        viewModelScope.launch {
            repository.saveCredential(secret)
            loadCatalog(forceRefresh = false)
        }
    }

    fun clearCredential() {
        viewModelScope.launch {
            repository.clearCredential()
            catalogJob?.cancel()
            _catalog.value = ModelCatalogUiState()
        }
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

    /**
     * 为当前供应商读取目录。加载中取消上一份任务，旧供应商的响应不得回写。
     */
    private fun loadCatalog(forceRefresh: Boolean) {
        catalogJob?.cancel()
        catalogJob = viewModelScope.launch {
            val providerId = state.value.providerId
            val cached = modelCatalogStore.read(providerId)
            _catalog.value = ModelCatalogUiState(
                models = cached.models,
                favorites = cached.favorites,
            )
            if (!forceRefresh && cached.models.isNotEmpty()) return@launch
            val profile = ProviderCatalog.findById(providerId) ?: return@launch
            if (!credentialStore.contains(providerId)) return@launch

            _catalog.update { it.copy(loading = true, error = null) }
            val credential = credentialStore.read(providerId)
            if (credential.isNullOrBlank()) {
                _catalog.update { it.copy(loading = false) }
                return@launch
            }
            when (val result = modelCatalogClient.list(profile, credential)) {
                is ModelCatalogResult.Success -> {
                    // 手动选来源时上一个请求可能仍在等响应，不能直接覆盖新目录。
                    if (state.value.providerId != providerId) return@launch
                    modelCatalogStore.write(providerId, result.models)
                    _catalog.update {
                        it.copy(models = result.models, loading = false, error = null)
                    }
                }
                is ModelCatalogResult.Failure -> {
                    if (state.value.providerId != providerId) return@launch
                    _catalog.update { it.copy(loading = false, error = result.error) }
                }
            }
        }
    }

    class Factory(
        private val container: MirageContainer,
        private val onNarrativeChanged: () -> Unit,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = SettingsViewModel(
            repository = container.appSettings,
            credentialStore = container.credentialStore,
            modelCatalogClient = container.modelCatalogClient,
            modelCatalogStore = container.modelCatalogStore,
            onNarrativeChanged = onNarrativeChanged,
        ) as T
    }
}
