package com.mirage.android.page.story

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.mirage.android.data.StoryCatalogRepository
import com.mirage.engine.store.SessionSummary
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 故事页长按删除的交互回归。 */
@RunWith(AndroidJUnit4::class)
class StoryDeletionTest {

    @get:Rule
    val rule = createComposeRule()

    private val recent = SessionSummary(id = 101L, title = "最近测试存档", updatedAt = 20L, messageCount = 4)
    private val other = SessionSummary(id = 102L, title = "普通测试存档", updatedAt = 10L, messageCount = 2)

    private fun showStories(): Pair<StoryCatalogRepository, MutableList<Long>> {
        val catalog = StoryCatalogRepository().apply { replace(listOf(recent, other)) }
        val deleted = mutableListOf<Long>()
        rule.setContent {
            StoryScreen(
                viewModel = StoryViewModel(catalog),
                currentSessionId = other.id,
                onOpenSession = {},
                onDeleteSession = { id ->
                    deleted += id
                    // 模拟真实删除完成后的目录刷新，不接触设备上的实际数据库。
                    catalog.replace(catalog.sessions.value.filterNot { it.id == id })
                },
                onNewStory = {},
            )
        }
        return catalog to deleted
    }

    @Test
    fun 长按最近阅读后确认删除() {
        val (_, deleted) = showStories()

        rule.onNodeWithText(recent.title).performTouchInput { longClick() }
        rule.onNodeWithText("永久删除").assertIsDisplayed().performClick()

        assertEquals(listOf(recent.id), deleted)
        rule.onNodeWithText(recent.title).assertDoesNotExist()
        rule.onNodeWithText(other.title).assertIsDisplayed()
    }

    @Test
    fun 长按普通存档行后确认删除() {
        val (_, deleted) = showStories()

        rule.onNodeWithText(other.title).performTouchInput { longClick() }
        rule.onNodeWithText("永久删除").assertIsDisplayed().performClick()

        assertEquals(listOf(other.id), deleted)
        rule.onNodeWithText(other.title).assertDoesNotExist()
        rule.onNodeWithText(recent.title).assertIsDisplayed()
    }

    @Test
    fun 取消确认不会删除存档() {
        val (_, deleted) = showStories()

        rule.onNodeWithText(other.title).performTouchInput { longClick() }
        rule.onNodeWithText("删除存档").assertIsDisplayed()
        rule.onNodeWithText("取消").performClick()

        assertEquals(emptyList<Long>(), deleted)
        rule.onNodeWithText(other.title).assertIsDisplayed()
    }
}
