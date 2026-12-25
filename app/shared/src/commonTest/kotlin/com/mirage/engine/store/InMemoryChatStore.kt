package com.mirage.engine.store

import com.mirage.engine.history.StoredMessage
import com.mirage.engine.state.StateEvent
import com.mirage.engine.summary.StoryVolume

/**
 * 存在内存里的存档，专供测试用。
 *
 * 有了它，导出导入的逻辑可以完全离开数据库来测 —— 而「备份对不对」
 * 恰恰是最该测透的：它出错时用户手上那份文件已经写出去了，救不回来。
 */
class InMemoryChatStore : ChatStore {

    private data class Row(
        var title: String,
        var cardJson: String?,
        var cardId: Long? = null,
        var cardRevision: Long? = null,
        var storyResourcesJson: String? = null,
        var headMessageId: Long?,
        var updatedAt: Long,
        val messages: MutableList<StoredMessage> = mutableListOf(),
        val events: MutableList<StateEvent> = mutableListOf(),
        val receipts: MutableMap<Long, StoredReceipt> = mutableMapOf(),
        val volumes: MutableList<StoredVolume> = mutableListOf(),
    )

    private val sessions = linkedMapOf<Long, Row>()
    private var nextSessionId = 1L
    private var nextMessageId = 1L
    private var nextVolumeId = 1L

    /** 卡库。和存档分开 —— 一张卡可以开好几局，删掉存档也不该把卡弄丢 */
    private val cards = linkedMapOf<Long, StoredCard>()
    private var nextCardId = 1L

    override suspend fun createSession(title: String, cardJson: String?, createdAt: Long, storyResourcesJson: String?): Long {
        val id = nextSessionId++
        sessions[id] = Row(title = title, cardJson = cardJson, headMessageId = null, updatedAt = createdAt, storyResourcesJson = storyResourcesJson)
        return id
    }

    override suspend fun loadLatestSession(): SessionRecord? =
        sessions.entries.maxByOrNull { it.value.updatedAt }?.let { recordOf(it.key, it.value) }

    override suspend fun loadSession(sessionId: Long): SessionRecord? =
        sessions[sessionId]?.let { recordOf(sessionId, it) }

    override suspend fun listSessions(): List<SessionSummary> = sessions.entries
        .sortedByDescending { it.value.updatedAt }
        .map { (id, row) ->
            SessionSummary(
                id = id,
                title = row.title,
                updatedAt = row.updatedAt,
                messageCount = row.messages.size,
                // 最后一条 AI 回复的开头一小段，给故事页当预览
                preview = row.messages.lastOrNull { !it.fromUser }?.text?.take(60),
            )
        }

    override suspend fun updateSessionCard(sessionId: Long, cardJson: String, updatedAt: Long) {
        sessions[sessionId]?.apply {
            this.cardJson = cardJson
            this.updatedAt = updatedAt
        }
    }

    override suspend fun renameSession(sessionId: Long, title: String) {
        sessions[sessionId]?.title = title
    }

    override suspend fun updateHead(sessionId: Long, headMessageId: Long, updatedAt: Long) {
        sessions[sessionId]?.apply {
            this.headMessageId = headMessageId
            this.updatedAt = updatedAt
        }
    }

    override suspend fun appendMessage(
        sessionId: Long,
        parentId: Long?,
        fromUser: Boolean,
        text: String,
        turn: Int?,
        createdAt: Long,
    ): Long {
        val id = nextMessageId++
        sessions[sessionId]?.messages?.add(
            StoredMessage(id, parentId, fromUser, text, turn, createdAt),
        )
        return id
    }

    override suspend fun updateMessageText(messageId: Long, text: String) {
        sessions.values.forEach { row ->
            val index = row.messages.indexOfFirst { it.id == messageId }
            if (index >= 0) row.messages[index] = row.messages[index].copy(text = text)
        }
    }

    override suspend fun deleteMessages(messageIds: List<Long>) {
        sessions.values.forEach { row ->
            row.messages.removeAll { it.id in messageIds }
            row.events.removeAll { it.messageId in messageIds }
            messageIds.forEach { row.receipts.remove(it) }
        }
    }

    override suspend fun messagesOf(sessionId: Long): List<StoredMessage> =
        sessions[sessionId]?.messages?.toList() ?: emptyList()

    override suspend fun appendStateEvents(sessionId: Long, events: List<StateEvent>) {
        sessions[sessionId]?.events?.addAll(events)
    }

    override suspend fun stateEventsOf(sessionId: Long): List<StateEvent> =
        sessions[sessionId]?.events?.sortedBy { it.sequence } ?: emptyList()

    override suspend fun saveReceipt(sessionId: Long, receipt: StoredReceipt) {
        sessions[sessionId]?.receipts?.put(receipt.messageId, receipt)
    }

    override suspend fun receiptsOf(sessionId: Long): List<StoredReceipt> =
        sessions[sessionId]?.receipts?.values?.toList() ?: emptyList()

    override suspend fun nextEventSequence(sessionId: Long): Long =
        (sessions[sessionId]?.events?.maxOfOrNull { it.sequence } ?: 0L) + 1

    override suspend fun saveVolume(sessionId: Long, volume: StoryVolume, createdAt: Long): Long {
        val id = nextVolumeId++
        sessions[sessionId]?.volumes?.add(StoredVolume(id = id, volume = volume, createdAt = createdAt))
        return id
    }

    override suspend fun volumesOf(sessionId: Long): List<StoredVolume> =
        sessions[sessionId]?.volumes?.sortedBy { it.volume.fromTurn } ?: emptyList()

    override suspend fun deleteVolumes(volumeIds: List<Long>) {
        sessions.values.forEach { row -> row.volumes.removeAll { it.id in volumeIds } }
    }

    override suspend fun saveCard(name: String, rawJson: String, now: Long): Long {
        // 同名就覆盖，沿用原来的编号和最早那次导入时间
        val existing = cards.values.firstOrNull { it.name == name }
        val id = existing?.id ?: nextCardId++
        cards[id] = StoredCard(
            id = id,
            name = name,
            rawJson = rawJson,
            importedAt = existing?.importedAt ?: now,
            lastUsedAt = now,
            // 重新导入同一份内容不改版本号 —— 只有真的改过卡才算新的一版
            revision = existing?.revision ?: 1,
        )
        return id
    }

    override suspend fun insertNewCard(name: String, rawJson: String, now: Long): Long? {
        if (cards.values.any { it.name == name }) return null
        return saveCard(name, rawJson, now)
    }

    override suspend fun listCards(): List<StoredCard> =
        cards.values.sortedWith(compareByDescending<StoredCard> { it.lastUsedAt }.thenByDescending { it.importedAt })

    override suspend fun loadCard(cardId: Long): StoredCard? = cards[cardId]

    override suspend fun touchCard(cardId: Long, now: Long) {
        cards[cardId]?.let { cards[cardId] = it.copy(lastUsedAt = now) }
    }

    override suspend fun deleteCard(cardId: Long) {
        cards.remove(cardId)
    }

    override suspend fun updateCard(cardId: Long, name: String, rawJson: String, now: Long) {
        cards[cardId]?.let {
            cards[cardId] = it.copy(
                name = name,
                rawJson = rawJson,
                lastUsedAt = now,
                revision = it.revision + 1,
            )
        }
    }

    override suspend fun syncSessionCard(
        sessionId: Long,
        cardJson: String,
        cardId: Long?,
        cardRevision: Long?,
        updatedAt: Long,
    ) {
        sessions[sessionId]?.apply {
            this.cardJson = cardJson
            this.cardId = cardId
            this.cardRevision = cardRevision
            this.updatedAt = updatedAt
        }
    }

    override suspend fun deleteSession(sessionId: Long) {
        sessions.remove(sessionId)
    }

    private fun recordOf(id: Long, row: Row) = SessionRecord(
        id = id,
        title = row.title,
        cardJson = row.cardJson,
        headMessageId = row.headMessageId,
        updatedAt = row.updatedAt,
        cardId = row.cardId,
        cardRevision = row.cardRevision,
        storyResourcesJson = row.storyResourcesJson,
    )
}
