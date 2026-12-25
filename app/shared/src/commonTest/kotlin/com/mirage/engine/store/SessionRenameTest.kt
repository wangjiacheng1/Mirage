package com.mirage.engine.store

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.test.runTest

/** 存档改名只动标题，不改剧情和游玩时间。 */
class SessionRenameTest {

    @Test
    fun 改名后重新读取和列表都返回新标题() = runTest {
        val store = InMemoryChatStore()
        val id = store.createSession("旧标题", """{"name":"角色"}""", createdAt = 100L)

        store.renameSession(id, "新的故事")

        assertEquals("新的故事", store.loadSession(id)?.title)
        assertEquals(listOf("新的故事"), store.listSessions().map { it.title })
    }

    @Test
    fun 改名不改时间排序或其它保存的数据() = runTest {
        val store = InMemoryChatStore()
        val newer = store.createSession("其它存档", "other", createdAt = 200L)
        val id = store.createSession("旧标题", "card-original", createdAt = 100L, storyResourcesJson = "resources")
        store.appendMessage(
            sessionId = id,
            parentId = null,
            fromUser = false,
            text = "开场",
            turn = null,
            createdAt = 100L,
        )

        store.renameSession(id, "改名之后")

        assertEquals("card-original", store.loadSession(id)?.cardJson)
        assertEquals("resources", store.loadSession(id)?.storyResourcesJson)
        assertEquals(100L, store.loadSession(id)?.updatedAt)
        assertEquals(1, store.loadSession(id)?.let { store.messagesOf(it.id).size })
        assertEquals(listOf(newer, id), store.listSessions().map { it.id })
    }
}
