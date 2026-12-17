package com.mirage.android.app

import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver

/** 底部三个页签。 */
enum class MainTab {
    /** 故事：全部存档。点某一局后进入独立的全屏聊天页。 */
    Story,

    /** 角色：角色卡导入、查看、改写。 */
    Character,

    /** 我的：接入点与密钥、备份、压缩、叙事要求。 */
    Settings,
}

/** 盖在主 Tab 上面的全屏页面。 */
sealed interface FullScreenPage {
    /** 聊天：正文、状态栏、输入框。 */
    data object Chat : FullScreenPage

    /** 本局设置。从聊天页右上角进来，返回时回到聊天。 */
    data object ChatSettings : FullScreenPage

    /** 创建角色。由创建流程自己处理内部的问答、编辑和返回。 */
    data object CreateCharacter : FullScreenPage
}

/**
 * App 的页面位置和页面跳转规则。
 *
 * 这里只决定「显示哪一页」，不读取存档、不发请求，也不依赖 Android 和 Compose。
 * 所以页面跳转可以直接用 JVM 单测验证，不需要启动模拟器。
 */
data class AppNavigationState(
    /** 当前选中的主 Tab。 */
    val tab: MainTab = MainTab.Story,

    /**
     * 当前盖在主 Tab 上面的全屏页面；为 null 时显示底部导航。
     *
     * 聊天和本局设置都放在主 Tab 容器外面，所以这两页不会显示底部导航。
     * 原先选中的主 Tab 保持不变，退出全屏页后仍回到进来之前的那一页。
     */
    val fullScreen: FullScreenPage? = null,

    /**
     * 「角色」页签里正在编辑哪张卡。为 null 表示停在卡片网格那一层。
     *
     * 存卡编号而不是整张卡：卡被改过之后，界面状态里那份会更新，
     * 存着旧对象的话编辑页里显示的还是改之前的内容。
     */
    val editingCardId: Long? = null,
) {
    /** 切换主 Tab，保留各页签里原来的编辑进度。 */
    fun selectTab(target: MainTab): AppNavigationState = copy(tab = target)

    /** 打开全屏聊天页。 */
    fun openChat(): AppNavigationState = copy(fullScreen = FullScreenPage.Chat)

    /** 从聊天页打开本局设置。 */
    fun openChatSettings(): AppNavigationState = copy(fullScreen = FullScreenPage.ChatSettings)

    /** 打开创建角色流程。 */
    fun openCreateCharacter(): AppNavigationState = copy(fullScreen = FullScreenPage.CreateCharacter)

    /** 关闭创建角色流程，回到创建前的页面。 */
    fun closeCreateCharacter(): AppNavigationState = copy(fullScreen = null)

    /** 打开一张卡的编辑页。 */
    fun openCardEditor(cardId: Long): AppNavigationState = copy(editingCardId = cardId)

    /** 关闭角色卡编辑页，回到角色库。 */
    fun closeCardEditor(): AppNavigationState = copy(editingCardId = null)

    /**
     * 处理聊天流程里的返回：本局设置 → 聊天 → 进入前的页面。
     *
     * 创建角色流程有自己的内部返回规则，不在这里处理。当前不在聊天流程时保持原状。
     */
    fun backFromChat(): AppNavigationState = when (fullScreen) {
        FullScreenPage.ChatSettings -> copy(fullScreen = FullScreenPage.Chat)
        FullScreenPage.Chat -> copy(fullScreen = null)
        else -> this
    }

    /** 将页面位置转成 Bundle 能保存的字符串和数字，旋转屏幕后按原位置恢复。 */
    companion object {
        private const val NO_PAGE = ""
        private const val CHAT_PAGE = "chat"
        private const val CHAT_SETTINGS_PAGE = "chat_settings"
        private const val CREATE_CHARACTER_PAGE = "create_character"
        private const val NO_CARD = -1L

        val Saver: Saver<AppNavigationState, Any> = listSaver<AppNavigationState, Any>(
            save = { state ->
                listOf(
                    state.tab.name,
                    when (state.fullScreen) {
                        FullScreenPage.Chat -> CHAT_PAGE
                        FullScreenPage.ChatSettings -> CHAT_SETTINGS_PAGE
                        FullScreenPage.CreateCharacter -> CREATE_CHARACTER_PAGE
                        null -> NO_PAGE
                    },
                    state.editingCardId ?: NO_CARD,
                )
            },
            restore = { saved ->
                AppNavigationState(
                    tab = MainTab.entries.firstOrNull { it.name == saved.getOrNull(0) }
                        ?: MainTab.Story,
                    fullScreen = when (saved.getOrNull(1)) {
                        CHAT_PAGE -> FullScreenPage.Chat
                        CHAT_SETTINGS_PAGE -> FullScreenPage.ChatSettings
                        CREATE_CHARACTER_PAGE -> FullScreenPage.CreateCharacter
                        else -> null
                    },
                    editingCardId = (saved.getOrNull(2) as? Long)?.takeIf { it > 0L },
                )
            },
        )
    }
}
