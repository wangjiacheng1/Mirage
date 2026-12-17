package com.mirage.android.page.character

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.mirage.android.R
import com.mirage.android.app.MirageContainer
import com.mirage.android.data.AppSettingsRepository
import com.mirage.android.data.CardLibraryRepository
import com.mirage.android.data.ImageStore
import com.mirage.android.data.SelectionStore
import com.mirage.android.data.StoryResourcesRepository
import com.mirage.engine.card.CardCreation
import com.mirage.engine.card.CardEditor
import com.mirage.engine.card.CardExtras
import com.mirage.engine.card.CardField
import com.mirage.engine.card.CardInterview
import com.mirage.engine.card.CardInterviewDraft
import com.mirage.engine.card.CardInterviewResult
import com.mirage.engine.card.CardParseFailure
import com.mirage.engine.card.CardParseResult
import com.mirage.engine.card.CardStateEditor
import com.mirage.engine.card.CharacterCard
import com.mirage.engine.card.CharacterCardParser
import com.mirage.engine.card.EditableStateField
import com.mirage.engine.card.rawJsonText
import com.mirage.engine.credential.CredentialStore
import com.mirage.engine.llm.ChatCompletionClient
import com.mirage.engine.llm.ChatMessage
import com.mirage.engine.store.ChatStore
import com.mirage.engine.store.StoredCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 角色库、角色编辑与 AI 建卡的状态持有者。 */
class CharacterViewModel(
    private val cardLibrary: CardLibraryRepository,
    private val chatStore: ChatStore,
    private val imageStore: ImageStore,
    private val storyResources: StoryResourcesRepository,
    private val selectionStore: SelectionStore,
    private val chatClient: ChatCompletionClient,
    private val credentialStore: CredentialStore,
    private val appSettings: AppSettingsRepository,
) : ViewModel() {

    /** 角色页和聊天卡同步共享同一份卡库。 */
    val cards: StateFlow<List<StoredCard>> = cardLibrary.cards

    private val _cardImportFailure = MutableStateFlow<CardParseFailure?>(null)
    val cardImportFailure: StateFlow<CardParseFailure?> = _cardImportFailure.asStateFlow()

    /** 外部入口读卡失败时显示在角色页；读取或解析本身不涉及当前故事。 */
    fun reportCardImportFailure(code: CardParseFailure) {
        _cardImportFailure.value = code
    }

    fun dismissCardImportFailure() {
        _cardImportFailure.value = null
    }

    /** 先验证文件；合法内容再交给聊天开新局。解析失败不会动当前故事。 */
    fun importCard(text: String, onValid: (String) -> Unit) {
        when (val result = CharacterCardParser.parse(text)) {
            is CardParseResult.Failure -> reportCardImportFailure(result.code)
            is CardParseResult.Success -> {
                dismissCardImportFailure()
                onValid(text)
            }
        }
    }

    /** 用当前模型跑一轮建卡对话，不读写故事消息。 */
    suspend fun askCardInterview(
        messages: List<ChatMessage>,
        draft: CardInterviewDraft,
        finalize: Boolean,
    ): CardInterviewResult? {
        val settings = appSettings.state.value
        val profile = settings.profile ?: return null
        if (settings.modelId.isBlank()) return null
        val secret = credentialStore.read(settings.providerId)?.takeIf { it.isNotBlank() } ?: return null
        return CardInterview(chatClient).ask(profile, secret, settings.modelId, messages, draft, finalize)
    }

    /** 复制一张卡时，把它已经排好的状态栏顺序一起带给草稿。 */
    fun readHudOrder(cardId: Long): List<String> = selectionStore.readHudOrder(cardId)

    /** 只保存新建卡；成功后刷新共享卡库，不切当前故事。 */
    suspend fun saveCreatedCard(
        draft: CharacterCard,
        edits: Map<CardField, String>,
        fields: List<EditableStateField>?,
        order: List<String>?,
    ): Int? {
        val card = CardCreation.finish(draft, edits, fields) ?: return R.string.card_create_invalid
        return try {
            // 复制卡的头像必须独立保存，两张卡不能共享一个将来可能被删除的文件。
            val source = CardExtras.avatarOf(card)
            val avatar = imageStore.copyAvatar(source)
            val raw = if (source == null) card.rawJsonText() else CardExtras.withAvatar(card, avatar)
            val id = try {
                chatStore.insertNewCard(card.name, raw, currentTimeMillis())
            } catch (error: CancellationException) {
                // 写库可能已经完成，取消时不能再删头像。
                throw error
            } catch (error: Exception) {
                imageStore.delete(avatar)
                throw error
            }
            if (id == null) {
                imageStore.delete(avatar)
                R.string.card_create_duplicate
            } else {
                if (order != null) selectionStore.writeHudOrder(id, order)
                cardLibrary.refresh()
                null
            }
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            R.string.card_create_save_failed
        }
    }

    /** 改卡库里的这张卡，不改任何已开局保存的卡快照。 */
    fun editCard(
        cardId: Long,
        edits: Map<CardField, String>,
        stateFields: List<EditableStateField>? = null,
    ) {
        if (edits.isEmpty() && stateFields == null) return
        viewModelScope.launch {
            val stored = chatStore.loadCard(cardId) ?: return@launch
            // 两类编辑必须叠加在同一份原文上，不能分别生成后互相覆盖。
            var text = if (edits.isEmpty()) {
                stored.rawJson
            } else {
                CardEditor.applyEdits(stored.rawJson, edits) ?: return@launch
            }
            if (stateFields != null) {
                val mid = CharacterCardParser.parse(text) as? CardParseResult.Success ?: return@launch
                text = CardStateEditor.apply(mid.card, stateFields) ?: return@launch
            }
            val parsed = CharacterCardParser.parse(text)
            if (parsed !is CardParseResult.Success) {
                reportCardImportFailure((parsed as CardParseResult.Failure).code)
                return@launch
            }
            // 重名时保留库里的旧名字，避免把另一张同名卡顶掉。
            val taken = chatStore.listCards().any { it.id != cardId && it.name == parsed.card.name }
            val name = if (taken) stored.name else parsed.card.name
            chatStore.updateCard(cardId, name, text, currentTimeMillis())
            cardLibrary.refresh()
        }
    }

    /** 换卡库头像，并把新头像回传给正在使用这张卡的聊天页。 */
    fun changeAvatar(cardId: Long, fileName: String?, onChanged: (String?) -> Unit = {}) {
        viewModelScope.launch {
            val stored = chatStore.loadCard(cardId) ?: return@launch
            val parsed = CharacterCardParser.parse(stored.rawJson) as? CardParseResult.Success
                ?: return@launch
            val previous = CardExtras.avatarOf(parsed.card)
            val text = CardExtras.withAvatar(parsed.card, fileName)
            chatStore.updateCard(cardId, stored.name, text, currentTimeMillis())
            if (previous != fileName) imageStore.delete(previous)
            cardLibrary.refresh()
            onChanged(fileName)
        }
    }

    /** 从卡库删卡。旧故事不受影响，但它以后开局的资源绑定要一并清掉。 */
    fun deleteCardFromLibrary(cardId: Long) {
        viewModelScope.launch {
            // 先读头像再删卡，否则之后再也找不到应清理的图片文件。
            chatStore.loadCard(cardId)?.let { stored ->
                CharacterCardParser.parse(stored.rawJson)
                    .let { it as? CardParseResult.Success }
                    ?.let { imageStore.delete(CardExtras.avatarOf(it.card)) }
            }
            chatStore.deleteCard(cardId)
            storyResources.unbind(cardId)
            cardLibrary.refresh()
        }
    }

    private fun currentTimeMillis(): Long = System.currentTimeMillis()

    class Factory(private val container: MirageContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = CharacterViewModel(
            cardLibrary = container.cardLibrary,
            chatStore = container.chatStore,
            imageStore = container.imageStore,
            storyResources = container.storyResources,
            selectionStore = container.selectionStore,
            chatClient = container.chatClient,
            credentialStore = container.credentialStore,
            appSettings = container.appSettings,
        ) as T
    }
}
