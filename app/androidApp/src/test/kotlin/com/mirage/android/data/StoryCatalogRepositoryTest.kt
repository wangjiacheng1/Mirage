package com.mirage.android.data

import com.mirage.engine.store.SessionSummary
import kotlin.test.Test
import kotlin.test.assertEquals

/** 故事目录仓库的发布行为。 */
class StoryCatalogRepositoryTest {

    @Test
    fun `初始目录为空`() {
        assertEquals(emptyList(), StoryCatalogRepository().sessions.value)
    }

    @Test
    fun `替换目录保留数据库顺序和内容`() {
        val repository = StoryCatalogRepository()
        val database = listOf(
            SessionSummary(id = 2L, title = "最近玩", updatedAt = 20L, messageCount = 8, preview = "最新一段"),
            SessionSummary(id = 1L, title = "更早玩", updatedAt = 10L, messageCount = 3),
        )

        repository.replace(database)
        assertEquals(database, repository.sessions.value)

        repository.replace(emptyList())
        assertEquals(emptyList(), repository.sessions.value)
    }
}
