package com.mirage.android.data

import android.content.Context
import com.mirage.android.ui.theme.ThemeMode

/**
 * 记住使用者选过的接入点和模型名。
 *
 * 这些不是机密，所以用普通的键值存储即可，不必走加密通道 ——
 * 把非机密数据也塞进加密存储，只会让每次读写都多一次无谓的解密，
 * 还会模糊「什么才是真正需要保护的」这条界线。
 *
 * 之所以要持久化：密钥是存住了，但重启后接入点和模型名回到默认值，
 * 使用者得重新选一遍、重新输一遍模型标识。密钥还在、却不能直接用，
 * 这种「配了一半」的状态比完全没配更让人困惑。
 */
class SelectionStore(context: Context) {

    private val preferences = context.applicationContext
        .getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    /** 上次选中的接入点标识。没有记录时返回 null。 */
    fun readProviderId(): String? = preferences.getString(KEY_PROVIDER, null)

    /**
     * 上次使用的模型标识。
     *
     * 按接入点分开记录：不同接入点的模型命名完全不同，
     * 共用一个会导致换了接入点之后带着一个必然无效的模型名去请求，
     * 而服务端的回应是「模型不存在」—— 指向完全错误的排查方向。
     */
    fun readModelId(providerId: String): String? =
        preferences.getString(KEY_MODEL_PREFIX + providerId, null)

    fun writeProviderId(providerId: String) {
        preferences.edit().putString(KEY_PROVIDER, providerId).apply()
    }

    fun writeModelId(providerId: String, modelId: String) {
        preferences.edit().putString(KEY_MODEL_PREFIX + providerId, modelId).apply()
    }

    /**
     * 自己改过的通用叙事要求。没改过时返回 null，那时用内置那一份。
     *
     * 返回 null 和返回空串是两件事：null 是「没改过」，空串是
     * 「我故意把它清空了，一个字都不要发」。所以清空必须存成空串存着，
     * 不能当成「没改过」而又把默认那份发回去。
     */
    fun readNarrativePreset(): String? = preferences.getString(KEY_PRESET, null)

    fun writeNarrativePreset(text: String) {
        preferences.edit().putString(KEY_PRESET, text).apply()
    }

    /** 清掉自己改的那份，回到内置默认。 */
    fun clearNarrativePreset() {
        preferences.edit().remove(KEY_PRESET).apply()
    }

    /** 要不要在卡设定前面加这一段。没设置过时跟着内置开关走。 */
    fun readPresetEnabled(default: Boolean): Boolean =
        preferences.getBoolean(KEY_PRESET_ENABLED, default)

    fun writePresetEnabled(enabled: Boolean) {
        preferences.edit().putBoolean(KEY_PRESET_ENABLED, enabled).apply()
    }

    /**
     * 状态栏上各项的排列顺序。没排过时返回空表。
     *
     * **按卡分开存**：每张卡的状态栏项都不一样，共用一份的话，
     * 换一张卡就会拿着上一张卡的项名去排，等于没排过。
     *
     * 存在本地而不写进卡：这纯属「我习惯先看哪几项」的偏好，
     * 写进卡会让所有正在玩的局都提示「卡改过了」。
     */
    fun readHudOrder(cardId: Long): List<String> =
        preferences.getString(KEY_HUD_ORDER_PREFIX + cardId, null)
            ?.split(SEPARATOR)
            ?.filter { it.isNotBlank() }
            ?: emptyList()

    fun writeHudOrder(cardId: Long, paths: List<String>) {
        preferences.edit()
            .putString(KEY_HUD_ORDER_PREFIX + cardId, paths.joinToString(SEPARATOR))
            .apply()
    }

    /**
     * 这一局的聊天页背景图文件名。没设过时返回 null。
     *
     * **按存档分开存**:同一张卡开几局,各自可以有不同的氛围。
     * 存文件名不存完整路径 —— 私有目录的路径换台设备就变了。
     */
    fun readChatBackground(sessionId: Long): String? =
        preferences.getString(KEY_BACKGROUND_PREFIX + sessionId, null)

    /** 传 null 表示去掉背景,回到默认的那几团色晕。 */
    fun writeChatBackground(sessionId: Long, fileName: String?) {
        preferences.edit().apply {
            if (fileName == null) {
                remove(KEY_BACKGROUND_PREFIX + sessionId)
            } else {
                putString(KEY_BACKGROUND_PREFIX + sessionId, fileName)
            }
        }.apply()
    }

    /**
     * 用哪套配色：跟随系统 / 浅色 / 深色。没设过时跟随系统。
     *
     * 存枚举的名字而不是序号：以后在中间插一个新选项，序号会整体错位，
     * 老用户的设置就变成了别的值。
     */
    fun readThemeMode(): ThemeMode {
        val saved = preferences.getString(KEY_THEME, null) ?: return ThemeMode.System
        return ThemeMode.entries.firstOrNull { it.name == saved } ?: ThemeMode.System
    }

    fun writeThemeMode(mode: ThemeMode) {
        preferences.edit().putString(KEY_THEME, mode.name).apply()
    }

    private companion object {
        const val FILE_NAME = "mirage_selection"
        const val KEY_PROVIDER = "provider"
        const val KEY_MODEL_PREFIX = "model."
        const val KEY_PRESET = "narrative_preset"
        const val KEY_PRESET_ENABLED = "narrative_preset_enabled"
        const val KEY_HUD_ORDER_PREFIX = "hud_order."
        const val KEY_BACKGROUND_PREFIX = "chat_bg."
        const val KEY_THEME = "theme_mode"

        /**
         * 几项之间的分隔符。
         *
         * 用换行而不是逗号或斜杠：项的路径里本来就带斜杠（分组/项名），
         * 名字里也可能有逗号，而换行不会出现在路径里。
         */
        const val SEPARATOR = "\n"
    }
}
