package com.mirage.android.page.character

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mirage.android.R
import com.mirage.android.page.chat.ChatViewModel
import com.mirage.android.ui.theme.MirageColors
import com.mirage.engine.prompt.SharedNarrativePreset
import com.mirage.engine.prompt.SharedWorldBook
import com.mirage.engine.prompt.SharedWorldEntry
import com.mirage.engine.prompt.StoryResourceBinding
import com.mirage.engine.prompt.StoryResourceLibrary
import java.util.UUID

/** 公共资源库，跟角色卡分开创建、修改和删除。 */
@Composable
internal fun StoryResourceLibraryDialog(
    library: StoryResourceLibrary,
    viewModel: ChatViewModel,
    onClose: () -> Unit,
) {
    var book by remember { mutableStateOf<SharedWorldBook?>(null) }
    var preset by remember { mutableStateOf<SharedNarrativePreset?>(null) }
    val editingBook = book
    val editingPreset = preset
    when {
        editingBook != null -> BookEditorDialog(
            original = editingBook,
            onClose = { book = null },
            onSave = { viewModel.saveSharedBook(it); book = null },
            onDelete = if (library.books.any { it.id == editingBook.id }) {
                { viewModel.deleteSharedBook(editingBook.id); book = null }
            } else null,
        )
        editingPreset != null -> PresetEditorDialog(
            original = editingPreset,
            onClose = { preset = null },
            onSave = { viewModel.saveSharedPreset(it); preset = null },
            onDelete = if (library.presets.any { it.id == editingPreset.id }) {
                { viewModel.deleteSharedPreset(editingPreset.id); preset = null }
            } else null,
        )
        else -> AlertDialog(
            onDismissRequest = onClose,
            title = { Text(stringResource(R.string.story_resource_library)) },
            text = {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    Text(stringResource(R.string.story_resource_library_hint))
                    TextButton(onClick = { book = SharedWorldBook(UUID.randomUUID().toString(), "") }) {
                        Text(stringResource(R.string.story_resource_new_book))
                    }
                    library.books.forEach { item ->
                        ResourceRow(item.name, onClick = { book = item })
                    }
                    HorizontalDivider()
                    TextButton(onClick = { preset = SharedNarrativePreset(UUID.randomUUID().toString(), "", "") }) {
                        Text(stringResource(R.string.story_resource_new_preset))
                    }
                    library.presets.forEach { item ->
                        ResourceRow(item.name, onClick = { preset = item })
                    }
                }
            },
            confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.card_dialog_ok)) } },
        )
    }
}

/** 为以后使用这张卡开的故事选公共资源。 */
@Composable
internal fun StoryResourceBindingDialog(
    library: StoryResourceLibrary,
    binding: StoryResourceBinding,
    onClose: () -> Unit,
    onSave: (StoryResourceBinding) -> Unit,
) {
    var books by remember { mutableStateOf(binding.bookIds) }
    var preset by remember { mutableStateOf(binding.presetId) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.story_resource_binding)) },
        text = {
            Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState())) {
                Text(stringResource(R.string.story_resource_binding_hint))
                if (library.books.isEmpty() && library.presets.isEmpty()) {
                    Text(stringResource(R.string.story_resource_empty))
                } else {
                    Text(stringResource(R.string.story_resource_books), style = MaterialTheme.typography.titleSmall)
                    library.books.forEach { book ->
                        val selected = book.id in books
                        ResourceRow(book.name, onClick = { books = if (selected) books - book.id else books + book.id }) {
                            Checkbox(checked = selected, onCheckedChange = null)
                        }
                    }
                    HorizontalDivider()
                    Text(stringResource(R.string.story_resource_preset), style = MaterialTheme.typography.titleSmall)
                    ResourceRow(stringResource(R.string.story_resource_inherit), onClick = { preset = null }) {
                        RadioButton(selected = preset == null, onClick = null)
                    }
                    library.presets.forEach { item ->
                        ResourceRow(item.name, onClick = { preset = item.id }) {
                            RadioButton(selected = preset == item.id, onClick = null)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(StoryResourceBinding(books, preset)) }) { Text(stringResource(R.string.story_resource_save)) } },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.card_cancel)) } },
    )
}

/** 编辑一本公共书，条目和书名一起保存。 */
@Composable
private fun BookEditorDialog(original: SharedWorldBook, onClose: () -> Unit, onSave: (SharedWorldBook) -> Unit, onDelete: (() -> Unit)?) {
    var name by remember(original.id) { mutableStateOf(original.name) }
    var entries by remember(original.id) { mutableStateOf(original.entries) }
    var scanDepthText by remember(original.id) { mutableStateOf(original.scanDepth?.toString().orEmpty()) }
    // -1 是新的条目；已有条目按当前草稿里的位置修改。
    var editingEntry by remember(original.id) { mutableStateOf<Int?>(null) }
    val index = editingEntry
    if (index != null) {
        WorldEntryEditorDialog(
            entry = entries.getOrNull(index) ?: SharedWorldEntry(),
            onClose = { editingEntry = null },
            onSave = { entry ->
                entries = if (index < 0) entries + entry else entries.mapIndexed { i, old -> if (i == index) entry else old }
                editingEntry = null
            },
            onDelete = if (index < 0) null else {
                { entries = entries.filterIndexed { i, _ -> i != index }; editingEntry = null }
            },
        )
    } else {
        ResourceEditorDialog(
            title = R.string.story_resource_books,
            onClose = onClose,
            onSave = { onSave(original.copy(name = name.trim(), entries = entries, scanDepth = scanDepthText.trim().toIntOrNull()?.coerceAtLeast(0))) },
            canSave = name.isNotBlank() && (scanDepthText.isBlank() || scanDepthText.trim().toIntOrNull()?.let { it >= 0 } == true),
            onDelete = onDelete,
        ) {
            ResourceInput(name, { name = it }, R.string.story_resource_name, singleLine = true)
            ResourceInput(scanDepthText, { scanDepthText = it }, R.string.story_resource_scan_depth, singleLine = true)
            TextButton(onClick = { editingEntry = -1 }) { Text(stringResource(R.string.story_resource_add_entry)) }
            entries.forEachIndexed { i, entry -> ResourceRow(entry.title, onClick = { editingEntry = i }) }
        }
    }
}

/** 编辑普通世界书条目，不涉及状态初值和结算。 */
@Composable
private fun WorldEntryEditorDialog(entry: SharedWorldEntry, onClose: () -> Unit, onSave: (SharedWorldEntry) -> Unit, onDelete: (() -> Unit)?) {
    var title by remember { mutableStateOf(entry.title) }
    var keysText by remember { mutableStateOf(entry.keys.joinToString("，")) }
    var content by remember { mutableStateOf(entry.content) }
    var constant by remember { mutableStateOf(entry.constant) }
    var secondaryText by remember { mutableStateOf(entry.secondaryKeys.joinToString("，")) }
    var selectiveLogic by remember { mutableStateOf(entry.selectiveLogic) }
    var logicMenu by remember { mutableStateOf(false) }
    var enabled by remember { mutableStateOf(entry.enabled) }
    val keys = keysText.split(',', '，').map(String::trim).filter(String::isNotEmpty).distinct()
    val secondaryKeys = secondaryText.split(',', '，').map(String::trim).filter(String::isNotEmpty).distinct()
    ResourceEditorDialog(
        title = R.string.story_resource_entry,
        onClose = onClose,
        canSave = title.isNotBlank() && content.isNotBlank() && (constant || (keys.isNotEmpty() && (secondaryKeys.isEmpty() || selectiveLogic != 1 || secondaryKeys.size > 1))),
        onSave = { onSave(SharedWorldEntry(title.trim(), content.trim(), keys, constant, enabled, secondaryKeys,
            if (secondaryKeys.isEmpty()) 0 else selectiveLogic)) },
        onDelete = onDelete,
    ) {
        ResourceInput(title, { title = it }, R.string.story_resource_name, singleLine = true)
        ResourceInput(content, { content = it }, R.string.story_resource_content)
        ResourceInput(keysText, { keysText = it }, R.string.story_resource_keys, singleLine = true)
        ResourceInput(secondaryText, { secondaryText = it }, R.string.story_resource_secondary_keys, singleLine = true)
        ResourceRow(stringResource(R.string.story_resource_selective_condition, stringResource(selectiveLogicText(selectiveLogic))), onClick = { logicMenu = true }) {
            Text(stringResource(R.string.story_resource_choose))
            DropdownMenu(expanded = logicMenu, onDismissRequest = { logicMenu = false }) {
                listOf(0, 1, 2, 3).forEach { logic ->
                    DropdownMenuItem(text = { Text(stringResource(selectiveLogicText(logic))) }, onClick = {
                        selectiveLogic = logic
                        logicMenu = false
                    })
                }
            }
        }
        ResourceRow(stringResource(R.string.story_resource_constant), onClick = { constant = !constant }) {
            Checkbox(constant, onCheckedChange = null)
        }
        ResourceRow(stringResource(R.string.story_resource_enabled), onClick = { enabled = !enabled }) {
            Checkbox(enabled, onCheckedChange = null)
        }
    }
}

/** 编辑一份正文预设。 */
@Composable
private fun PresetEditorDialog(original: SharedNarrativePreset, onClose: () -> Unit, onSave: (SharedNarrativePreset) -> Unit, onDelete: (() -> Unit)?) {
    var name by remember(original.id) { mutableStateOf(original.name) }
    var text by remember(original.id) { mutableStateOf(original.text) }
    var trailingText by remember(original.id) { mutableStateOf(original.trailingText) }
    ResourceEditorDialog(
        title = R.string.story_resource_preset,
        onClose = onClose,
        canSave = name.isNotBlank() && text.isNotBlank(),
        onSave = { onSave(original.copy(name = name.trim(), text = text.trim(), trailingText = trailingText.trim())) },
        onDelete = onDelete,
    ) {
        ResourceInput(name, { name = it }, R.string.story_resource_name, singleLine = true)
        ResourceInput(text, { text = it }, R.string.story_resource_content)
        ResourceInput(trailingText, { trailingText = it }, R.string.story_resource_trailing_content)
    }
}

/** 带保存与删除确认的资源编辑窗口。 */
@Composable
private fun ResourceEditorDialog(
    title: Int,
    onClose: () -> Unit,
    onSave: () -> Unit,
    canSave: Boolean,
    onDelete: (() -> Unit)?,
    content: @Composable () -> Unit,
) {
    var confirmRemoval by remember { mutableStateOf(false) }
    BackHandler(enabled = confirmRemoval) { confirmRemoval = false }
    if (confirmRemoval && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmRemoval = false },
            title = { Text(stringResource(R.string.story_resource_delete)) },
            text = { Text(stringResource(R.string.story_resource_delete_hint)) },
            confirmButton = { TextButton(onClick = onDelete) { Text(stringResource(R.string.story_resource_delete), color = MirageColors.Error) } },
            dismissButton = { TextButton(onClick = { confirmRemoval = false }) { Text(stringResource(R.string.card_cancel)) } },
        )
        return
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(title)) },
        text = {
            Column(Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                content()
                if (onDelete != null) TextButton(onClick = { confirmRemoval = true }) {
                    Text(stringResource(R.string.story_resource_delete), color = MirageColors.Error)
                }
            }
        },
        confirmButton = { TextButton(enabled = canSave, onClick = onSave) { Text(stringResource(R.string.story_resource_save)) } },
        dismissButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.card_cancel)) } },
    )
}

@Composable
private fun ResourceInput(value: String, onChange: (String) -> Unit, label: Int, singleLine: Boolean = false) {
    OutlinedTextField(value, onChange, modifier = Modifier.fillMaxWidth(), label = { Text(stringResource(label)) },
        singleLine = singleLine, minLines = if (singleLine) 1 else 3, maxLines = if (singleLine) 1 else 8)
}

@Composable
private fun ResourceRow(text: String, onClick: () -> Unit, control: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, modifier = Modifier.weight(1f))
        control()
    }
}


/** 次关键词需要的组合方式。 */
private fun selectiveLogicText(logic: Int): Int = when (logic) {
    1 -> R.string.story_resource_logic_not_all
    2 -> R.string.story_resource_logic_none
    3 -> R.string.story_resource_logic_all
    else -> R.string.story_resource_logic_any
}
