package com.mirage.android.page.character

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.mirage.android.app.MirageContainer
import com.mirage.android.data.StoryResourcesRepository
import com.mirage.engine.prompt.SharedNarrativePreset
import com.mirage.engine.prompt.SharedWorldBook
import com.mirage.engine.prompt.StoryResourceBinding
import com.mirage.engine.prompt.StoryResourceLibrary
import com.mirage.engine.store.ChatStore
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** 公共资源库页面的状态持有者。 */
class StoryResourcesViewModel(
    private val repository: StoryResourcesRepository,
    private val chatStore: ChatStore,
) : ViewModel() {

    /** 直接共享仓库里的那一份，页面和开局逻辑不会再看到两份不同步的数据。 */
    val library: StateFlow<StoryResourceLibrary> = repository.library

    /** 保存公共世界书。使用它的旧故事继续用开局时那一份。 */
    fun saveSharedBook(book: SharedWorldBook) = repository.saveBook(book)

    /** 保存可以给角色卡复用的正文预设。 */
    fun saveSharedPreset(preset: SharedNarrativePreset) = repository.savePreset(preset)

    fun deleteSharedBook(id: String) = repository.deleteBook(id)

    fun deleteSharedPreset(id: String) = repository.deletePreset(id)

    /** 记下这张卡以后开局时要使用的公共资源。 */
    fun bindStoryResources(cardId: Long, binding: StoryResourceBinding) {
        viewModelScope.launch {
            // 页面关闭或卡被删除后，晚到的回调不应给一张不存在的卡留下绑定。
            if (chatStore.loadCard(cardId) == null) return@launch
            repository.bind(cardId, binding)
        }
    }

    class Factory(private val container: MirageContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = StoryResourcesViewModel(
            repository = container.storyResources,
            chatStore = container.chatStore,
        ) as T
    }
}
