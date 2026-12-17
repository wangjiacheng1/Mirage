package com.mirage.android.data

import com.mirage.android.config.AppSwitches
import com.mirage.android.ui.theme.ThemeMode
import com.mirage.engine.credential.CredentialPreview
import com.mirage.engine.credential.CredentialStore
import com.mirage.engine.llm.ProviderCatalog
import com.mirage.engine.llm.ProviderProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/** 配置不全时的阻塞项。只给分类，文案由界面决定。 */
enum class ConfigIssue {
    MissingCredential,
    MissingModel,
}

/** 全局模型、凭据显示、叙事要求与外观设置。 */
data class AppSettingsState(
    val providerId: String,
    val modelId: String,
    val credentialPreview: String = "",
    val hasCredential: Boolean = false,
    val issue: ConfigIssue? = null,
    val narrativePreset: String,
    val narrativePresetEnabled: Boolean,
    val narrativePresetIsDefault: Boolean,
    val themeMode: ThemeMode,
) {
    val profile: ProviderProfile?
        get() = ProviderCatalog.findById(providerId)

    /** 换来源时用这个来源自己保存过的模型；没有记录时才用来源的默认值。 */
    internal fun withProvider(profile: ProviderProfile, storedModelId: String?) = copy(
        providerId = profile.id,
        modelId = storedModelId ?: profile.defaultModelId.orEmpty(),
        // 上一个来源的密钥摘要和错误提示都不能拿到新来源继续显示。
        credentialPreview = "",
        issue = null,
    )
}

/**
 * 全局设置的唯一当前值来源。
 *
 * 设置页修改和聊天、结算、建卡读取都走这里，不再各留一份 Provider 或叙事预设副本。
 * 这个类不持有 Compose 或 ViewModel，主题只是自己要保存和发布的一项设置。
 */
class AppSettingsRepository(
    private val selectionStore: SelectionStore,
    private val credentialStore: CredentialStore,
) {
    private val _state: MutableStateFlow<AppSettingsState>
    val state: StateFlow<AppSettingsState>

    init {
        val restoredId = selectionStore.readProviderId()
        val profile = restoredId?.let { ProviderCatalog.findById(it) }
            ?: ProviderCatalog.verified.first()
        val customPreset = selectionStore.readNarrativePreset()
        _state = MutableStateFlow(
            AppSettingsState(
                providerId = profile.id,
                modelId = selectionStore.readModelId(profile.id)
                    ?: profile.defaultModelId.orEmpty(),
                // 空串也算改过：它表示用户故意不要求发送任何通用叙事内容。
                narrativePreset = customPreset ?: AppSwitches.GLOBAL_NARRATIVE_PRESET,
                narrativePresetEnabled = selectionStore.readPresetEnabled(
                    AppSwitches.USE_GLOBAL_NARRATIVE_PRESET,
                ),
                narrativePresetIsDefault = customPreset == null,
                themeMode = selectionStore.readThemeMode(),
            ),
        )
        state = _state.asStateFlow()
    }

    /** 返回给聊天的配置错误，文案仍由界面按分类决定。 */
    fun reportIssue(issue: ConfigIssue) = _state.update { it.copy(issue = issue) }

    fun dismissIssue() = _state.update { it.copy(issue = null) }

    /** 切换接入点，并恢复这个接入点自己的模型记录和凭据存在状态。 */
    suspend fun selectProvider(providerId: String) {
        val profile = ProviderCatalog.findById(providerId) ?: return
        val storedModelId = selectionStore.readModelId(providerId)
        selectionStore.writeProviderId(providerId)
        _state.update { it.withProvider(profile, storedModelId) }
        refreshCredentialPresence()
    }

    fun updateModelId(value: String) {
        selectionStore.writeModelId(_state.value.providerId, value)
        _state.update { it.copy(modelId = value, issue = null) }
    }

    /** 保存新 Key。空输入保持原状，避免误删已经配好的 Key。 */
    suspend fun saveCredential(secret: String) {
        val trimmed = secret.trim()
        if (trimmed.isEmpty()) return
        credentialStore.write(_state.value.providerId, trimmed)
        // 摘要用刚输入的值现算，不再为它多解密一次。
        _state.update {
            it.copy(
                credentialPreview = CredentialPreview.of(trimmed),
                hasCredential = true,
                issue = null,
            )
        }
    }

    suspend fun clearCredential() {
        credentialStore.delete(_state.value.providerId)
        _state.update { it.copy(credentialPreview = "", hasCredential = false) }
    }

    /** 只检查有没有 Key，不为显示一个已配置标记去解密。 */
    suspend fun refreshCredentialPresence() {
        val present = credentialStore.contains(_state.value.providerId)
        _state.update { it.copy(hasCredential = present) }
    }

    /** 改写通用叙事要求。空串照存，表示这段一个字也不要发。 */
    fun updateNarrativePreset(text: String) {
        selectionStore.writeNarrativePreset(text)
        _state.update { it.copy(narrativePreset = text, narrativePresetIsDefault = false) }
    }

    fun resetNarrativePreset() {
        selectionStore.clearNarrativePreset()
        _state.update {
            it.copy(
                narrativePreset = AppSwitches.GLOBAL_NARRATIVE_PRESET,
                narrativePresetIsDefault = true,
            )
        }
    }

    fun setNarrativePresetEnabled(enabled: Boolean) {
        selectionStore.writePresetEnabled(enabled)
        _state.update { it.copy(narrativePresetEnabled = enabled) }
    }

    fun setThemeMode(mode: ThemeMode) {
        selectionStore.writeThemeMode(mode)
        _state.update { it.copy(themeMode = mode) }
    }
}
