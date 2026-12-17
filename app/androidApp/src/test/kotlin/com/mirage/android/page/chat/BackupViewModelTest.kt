package com.mirage.android.page.chat

import com.mirage.android.data.StoryCatalogRepository
import com.mirage.engine.store.BackupImportSummary
import com.mirage.engine.store.BackupReadFailure
import com.mirage.engine.store.SessionSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs

/** 备份结果与故事目录刷新之间的协调。 */
@OptIn(ExperimentalCoroutinesApi::class)
class BackupViewModelTest {

    @BeforeTest
    fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @AfterTest
    fun resetMain() = Dispatchers.resetMain()

    @Test
    fun `导出发布后回调交给系统保存并提供同一份文本`() = runTest {
        val received = mutableListOf<String>()
        val model = BackupViewModel(
            exportOperation = { BackupExport("backup-content", sessionCount = 3) },
            importOperation = { error("本用例不导入") },
            onImported = {},
        )

        model.exportBackup(received::add)
        runCurrent()

        assertEquals(listOf("backup-content"), received)
        assertEquals(
            BackupNotice.Exported(sessionCount = 3, byteCount = "backup-content".length),
            model.state.value.notice,
        )
    }

    @Test
    fun `导入成功先刷新故事目录再发布成功提示`() = runTest {
        val storyCatalog = StoryCatalogRepository()
        val order = mutableListOf<String>()
        val session = SessionSummary(id = 101L, title = "导入的故事", updatedAt = 20L, messageCount = 9)
        val model = BackupViewModel(
            exportOperation = { error("本用例不导出") },
            importOperation = {
                order += "import"
                BackupImportOutcome.Success(BackupImportSummary(sessionCount = 1, messageCount = 9))
            },
            onImported = {
                storyCatalog.replace(listOf(session))
                order += "refresh"
            },
        )

        model.importBackup("backup.json")
        runCurrent()

        assertEquals(listOf("import", "refresh"), order)
        assertEquals(listOf(session), storyCatalog.sessions.value)
        assertIs<BackupNotice.Imported>(model.state.value.notice)
    }

    @Test
    fun `导入失败不刷新故事目录但提示错误`() = runTest {
        val storyCatalog = StoryCatalogRepository()
        var refreshCount = 0
        val model = BackupViewModel(
            exportOperation = { error("本用例不导出") },
            importOperation = { BackupImportOutcome.Failure(BackupReadFailure.UnsupportedVersion) },
            onImported = { refreshCount++ },
        )

        model.importBackup("newer.json")
        runCurrent()

        assertEquals(0, refreshCount)
        assertEquals(emptyList(), storyCatalog.sessions.value)
        assertEquals(BackupNotice.Failed(BackupReadFailure.UnsupportedVersion), model.state.value.notice)
    }
}
