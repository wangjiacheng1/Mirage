package com.mirage.android.data

import com.mirage.engine.llm.ProviderCatalog
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** 全局模型设置中切换接入点的规则。 */
class AppSettingsStateTest {

    private val first = ProviderCatalog.verified.first()
    private val second = ProviderCatalog.verified[1]
    private val state = AppSettingsState(
        providerId = first.id,
        modelId = "first-custom-model",
        credentialPreview = "old-key",
        issue = ConfigIssue.MissingCredential,
        narrativePreset = "通用要求",
        narrativePresetEnabled = true,
        narrativePresetIsDefault = false,
        themeMode = com.mirage.android.ui.theme.ThemeMode.System,
    )

    @Test
    fun `切换来源恢复这个来源自己的模型`() {
        val changed = state.withProvider(second, "second-custom-model")

        assertEquals(second.id, changed.providerId)
        assertEquals("second-custom-model", changed.modelId)
    }

    @Test
    fun `没有历史模型时才用来源默认值且不沿用旧来源模型`() {
        val changed = state.withProvider(second, null)

        assertEquals(second.defaultModelId.orEmpty(), changed.modelId)
        assertEquals(state.modelId == changed.modelId, false)
    }

    @Test
    fun `切换来源清掉旧密钥摘要和错误`() {
        val changed = state.withProvider(second, "model")

        assertEquals("", changed.credentialPreview)
        assertNull(changed.issue)
        assertEquals(state.narrativePreset, changed.narrativePreset)
        assertEquals(state.themeMode, changed.themeMode)
    }
}
