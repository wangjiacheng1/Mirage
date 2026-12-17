package com.mirage.android.data

import com.mirage.engine.store.ChatStore
import com.mirage.engine.store.StoredCard
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 卡库的共享刷新入口。
 *
 * 角色页展示和聊天判断当前卡是否落后都读这里，不各自到数据库读一份卡列表。
 */
class CardLibraryRepository private constructor(
    private val chatStore: ChatStore?,
    private val refreshSource: (suspend () -> List<StoredCard>)?,
) {
    constructor(chatStore: ChatStore) : this(chatStore, null)

    /** 注入卡片来源，便于在本地 JVM 上验证卡库刷新如何影响聊天同步。 */
    internal constructor(refreshSource: suspend () -> List<StoredCard>) : this(null, refreshSource)

    private val _cards = MutableStateFlow<List<StoredCard>>(emptyList())
    val cards: StateFlow<List<StoredCard>> = _cards.asStateFlow()

    /** 先补齐老存档与备份里的卡，再发布一次一致的卡库内容。 */
    suspend fun refresh() {
        refreshSource?.let { refresh ->
            _cards.value = refresh()
            return
        }
        backfillCardLibrary()
        _cards.value = requireNotNull(chatStore).listCards()
    }

    /**
     * 把「存档里有卡、卡库里没有」的卡补回来，并记清楚存档用的是哪一版。
     *
     * 旧版本只有存档里的卡；备份也只带存档不带独立卡库。这里不能覆盖已有卡：
     * 卡库里可能是用户刚改过的新内容，存档里的反而只是旧快照。
     */
    private suspend fun backfillCardLibrary() {
        val store = requireNotNull(chatStore)
        val library = store.listCards()
        val byId = library.associateBy { it.id }.toMutableMap()
        // 边补边更新查找表，同一张卡的第二局要能看到第一局刚补回来的卡。
        val byName = library.associateBy { it.name }.toMutableMap()

        store.listSessions().forEach { summary ->
            val session = store.loadSession(summary.id) ?: return@forEach
            if (session.cardId != null && byId.containsKey(session.cardId)) return@forEach
            val cardJson = session.cardJson?.takeIf { it.isNotBlank() } ?: return@forEach

            val card = byName[session.title]
                ?: store.saveCard(session.title, cardJson, session.updatedAt)
                    .let { store.loadCard(it) }
                ?: return@forEach
            byName[card.name] = card
            byId[card.id] = card

            // 原文相同才是当前版本；不同则说明存档用的是更早的版本，记 0 等待手动同步。
            val revision = if (cardJson == card.rawJson) card.revision else 0L
            store.syncSessionCard(
                sessionId = summary.id,
                // 卡原文原样写回，不把存档自己的快照改成卡库版本。
                cardJson = cardJson,
                cardId = card.id,
                cardRevision = revision,
                // 不改变故事最近活动时间，避免补卡把老故事顶到列表最前面。
                updatedAt = session.updatedAt,
            )
        }
    }
}
