package com.mirage.android.app

import kotlin.test.Test
import androidx.compose.runtime.saveable.SaverScope
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** App 页面跳转和返回规则。 */
class AppNavigationStateTest {

    private val saverScope = object : SaverScope {
        override fun canBeSaved(value: Any): Boolean = true
    }

    private fun roundTrip(state: AppNavigationState): AppNavigationState {
        val saved = with(AppNavigationState.Saver) { saverScope.save(state) }
        return AppNavigationState.Saver.restore(requireNotNull(saved))!!
    }

    @Test
    fun `第一次打开显示故事 Tab`() {
        val state = AppNavigationState()

        assertEquals(MainTab.Story, state.tab)
        assertNull(state.fullScreen)
        assertNull(state.editingCardId)
    }

    @Test
    fun `从故事进入聊天后逐层返回`() {
        val chat = AppNavigationState().openChat()
        val settings = chat.openChatSettings()
        val backToChat = settings.backFromChat()
        val backToStories = backToChat.backFromChat()

        assertEquals(FullScreenPage.Chat, chat.fullScreen)
        assertEquals(FullScreenPage.ChatSettings, settings.fullScreen)
        assertEquals(FullScreenPage.Chat, backToChat.fullScreen)
        assertNull(backToStories.fullScreen)
        assertEquals(MainTab.Story, backToStories.tab)
    }

    @Test
    fun `从角色开新局后退出聊天仍回角色`() {
        val state = AppNavigationState()
            .selectTab(MainTab.Character)
            .openChat()
            .openChatSettings()
            .backFromChat()
            .backFromChat()

        assertEquals(MainTab.Character, state.tab)
        assertNull(state.fullScreen)
    }

    @Test
    fun `聊天返回不会清掉角色编辑进度`() {
        val state = AppNavigationState(tab = MainTab.Character, editingCardId = 42L)
            .openChat()
            .backFromChat()

        assertEquals(42L, state.editingCardId)
    }

    @Test
    fun `创建角色关闭后回到原来的 Tab`() {
        val opening = AppNavigationState().selectTab(MainTab.Character).openCreateCharacter()
        val closed = opening.closeCreateCharacter()

        assertEquals(FullScreenPage.CreateCharacter, opening.fullScreen)
        assertEquals(MainTab.Character, closed.tab)
        assertNull(closed.fullScreen)
    }

    @Test
    fun `切换 Tab 保留角色编辑页`() {
        val editing = AppNavigationState(tab = MainTab.Character).openCardEditor(7L)
        val readingStories = editing.selectTab(MainTab.Story)
        val backToCharacter = readingStories.selectTab(MainTab.Character)
        val closed = backToCharacter.closeCardEditor()

        assertEquals(7L, readingStories.editingCardId)
        assertEquals(7L, backToCharacter.editingCardId)
        assertNull(closed.editingCardId)
    }

    @Test
    fun `聊天返回不影响创建角色流程`() {
        val state = AppNavigationState(fullScreen = FullScreenPage.CreateCharacter)

        assertEquals(state, state.backFromChat())
    }

    @Test
    fun `不在聊天流程时聊天返回保持原状`() {
        val state = AppNavigationState(tab = MainTab.Settings)

        assertEquals(state, state.backFromChat())
    }

    @Test
    fun `页面重建后恢复聊天设置与来源 Tab`() {
        val before = AppNavigationState(
            tab = MainTab.Character,
            fullScreen = FullScreenPage.ChatSettings,
            editingCardId = 42L,
        )

        assertEquals(before, roundTrip(before))
    }

    @Test
    fun `页面重建后都能恢复三种全屏页`() {
        val pages = listOf(
            FullScreenPage.Chat,
            FullScreenPage.ChatSettings,
            FullScreenPage.CreateCharacter,
        )

        pages.forEach { page ->
            assertEquals(page, roundTrip(AppNavigationState(fullScreen = page)).fullScreen)
        }
    }

    @Test
    fun `未知旧页面记录安全回到故事页`() {
        val restored = AppNavigationState.Saver.restore(listOf("removed_tab", "removed_page", -1L))

        assertEquals(AppNavigationState(), restored)
    }
}
