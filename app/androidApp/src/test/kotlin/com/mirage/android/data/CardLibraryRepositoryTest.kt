package com.mirage.android.data

import com.mirage.android.page.chat.CardSummary
import com.mirage.android.page.chat.CardSyncState
import com.mirage.android.page.chat.ChatUiState
import com.mirage.engine.store.StoredCard
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** 卡库刷新与聊天的版本同步判断。 */
class CardLibraryRepositoryTest {

    @Test
    fun `卡库升版后聊天从最新变为落后并开放同步`() = runTest {
        val card = StoredCard(id = 7L, name = "角色", rawJson = "v1", importedAt = 1L, lastUsedAt = 1L, revision = 1L)
        var current = listOf(card)
        val repository = CardLibraryRepository(refreshSource = { current })
        val chat = ChatUiState(
            currentCardId = card.id,
            currentCardRevision = 1L,
            cardSummary = CardSummary(card.name, 0, 0, 0, false),
        )

        repository.refresh()
        assertEquals(CardSyncState.Latest, chat.copy(cards = repository.cards.value).cardSyncState)

        current = listOf(card.copy(rawJson = "v2", revision = 2L))
        repository.refresh()
        val synchronizedChat = chat.copy(cards = repository.cards.value)

        assertEquals(CardSyncState.Behind, synchronizedChat.cardSyncState)
        assertTrue(synchronizedChat.cardSyncAvailable)
    }
}
