package com.mirage.android.page.story

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.mirage.android.app.MirageContainer
import com.mirage.android.data.StoryCatalogRepository
import com.mirage.engine.store.SessionSummary
import kotlinx.coroutines.flow.StateFlow

/** 故事目录页的状态入口。打开和删除会话仍交给当前故事的状态持有者。 */
class StoryViewModel(repository: StoryCatalogRepository) : ViewModel() {
    val sessions: StateFlow<List<SessionSummary>> = repository.sessions

    class Factory(private val container: MirageContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            StoryViewModel(container.storyCatalog) as T
    }
}
