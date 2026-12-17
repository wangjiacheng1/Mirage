package com.mirage.android.data

import com.mirage.engine.store.SessionSummary
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 故事目录列表的唯一发布处，不负责打开或删除当前会话。 */
class StoryCatalogRepository {
    private val _sessions = MutableStateFlow<List<SessionSummary>>(emptyList())

    /** 给故事页观察的目录。当前打开的局是聊天自己的状态，不混在这里。 */
    val sessions: StateFlow<List<SessionSummary>> = _sessions.asStateFlow()

    /** 用数据库刚读出的完整目录替换旧目录，保持原有顺序和预览内容。 */
    fun replace(sessions: List<SessionSummary>) {
        _sessions.value = sessions
    }
}
