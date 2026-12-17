package com.mirage.android.page.chat

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.mirage.android.app.MirageContainer
import com.mirage.engine.store.BackupImportSummary
import com.mirage.engine.store.BackupReadFailure
import com.mirage.engine.store.BackupReadResult
import com.mirage.engine.store.BackupService
import com.mirage.engine.store.ChatStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * 备份操作的结果。
 *
 * 只给分类和数字，具体说什么由界面决定。
 */
sealed interface BackupNotice {
    /** 导出成功，带上写出去的内容有多大，让用户对文件大小有个预期。 */
    data class Exported(val sessionCount: Int, val byteCount: Int) : BackupNotice

    data class Imported(val summary: BackupImportSummary) : BackupNotice

    data class Failed(val code: BackupReadFailure?) : BackupNotice
}

/** 备份页面当前要显示的结果。 */
data class BackupUiState(
    /** 导入或导出后待显示的结果；为 null 表示现在没有提示。 */
    val notice: BackupNotice? = null,
)

/** 备份导入导出的状态持有者。 */
class BackupViewModel(
    private val chatStore: ChatStore,
    private val onImported: suspend () -> Unit,
) : ViewModel() {

    private val _state = MutableStateFlow(BackupUiState())
    val state: StateFlow<BackupUiState> = _state.asStateFlow()

    /**
     * 把全部存档打包成一段文本，交给界面写进文件。
     *
     * 文本在这里生成、由界面负责落盘：挑文件位置是 Android 的事，
     * 打包是引擎的事，两者分开，打包逻辑就能脱离系统完整测试。
     */
    fun exportBackup(onReady: (String) -> Unit) {
        viewModelScope.launch {
            val document = BackupService.export(chatStore, System.currentTimeMillis())
            val text = BackupService.encode(document)
            _state.update {
                it.copy(
                    notice = BackupNotice.Exported(
                        sessionCount = document.sessions.size,
                        byteCount = text.length,
                    ),
                )
            }
            onReady(text)
        }
    }

    /** 读一份备份文件，把里面的存档加进来。 */
    fun importBackup(text: String) {
        viewModelScope.launch {
            when (val result = BackupService.decode(text)) {
                is BackupReadResult.Failure ->
                    _state.update { it.copy(notice = BackupNotice.Failed(result.code)) }

                is BackupReadResult.Success -> {
                    val summary = BackupService.import(chatStore, result.document)
                    // 数据已经进库，由 App 根节点让故事列表重新读取，不让两个 ViewModel 互相持有。
                    onImported()
                    _state.update { it.copy(notice = BackupNotice.Imported(summary)) }
                }
            }
        }
    }

    /** 读文件本身就失败了（权限、文件被移走）。和「内容不是备份」分开报。 */
    fun reportBackupUnreadable() = _state.update { it.copy(notice = BackupNotice.Failed(null)) }

    fun dismissBackupNotice() = _state.update { it.copy(notice = null) }

    class Factory(
        private val container: MirageContainer,
        private val onImported: suspend () -> Unit,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = BackupViewModel(
            chatStore = container.chatStore,
            onImported = onImported,
        ) as T
    }
}
