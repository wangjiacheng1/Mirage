package com.mirage.android.page.chat

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mirage.android.R
import com.mirage.android.data.ImageStore
import com.mirage.android.ui.CellDivider
import com.mirage.android.ui.SettingsCell
import com.mirage.android.ui.SettingsGroup
import com.mirage.android.ui.theme.MirageColors


/**
 * 聊天设置页。只管当前这一局的事，不影响别的局。
 *
 * 和「我的」里那个全局设置分开：那边配一次就不动（模型通道、预设、备份），
 * 这里放的是「这一局怎么玩」—— 存档标题、角色卡同步和背景图。
 */
@Composable
fun ChatSettingsScreen(viewModel: ChatViewModel, onBack: () -> Unit) {
    val state by viewModel.state.collectAsState()

    val context = LocalContext.current
    var pickFailed by remember { mutableStateOf(false) }
    var editingTitle by remember { mutableStateOf(false) }
    var titleDraft by remember { mutableStateOf("") }
    var savingTitle by remember { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val saved = ImageStore(context).save(uri, ImageStore.PREFIX_BACKGROUND, context)
        if (saved == null) pickFailed = true else viewModel.changeChatBackground(saved)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp),
    ) {
        // 顶栏：返回 + 标题
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                painter = painterResource(R.drawable.icon_left_arrow),
                contentDescription = stringResource(R.string.chat_back),
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .size(26.dp)
                    .clickable(onClick = onBack)
                    .padding(5.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.chat_settings_title),
                style = MaterialTheme.typography.titleMedium,
                color = MirageColors.TextPrimary,
            )
        }

        SettingsGroup(stringResource(R.string.session_settings_group)) {
            SettingsCell(
                title = stringResource(R.string.session_name),
                subtitle = state.currentSessionTitle,
                value = stringResource(R.string.session_rename_action),
                onClick = {
                    titleDraft = state.currentSessionTitle.orEmpty()
                    editingTitle = true
                },
            )
        }

        SettingsGroup(stringResource(R.string.chat_settings_group_card)) {
            // 正在生成时不给同步：中途换卡会让这一轮按旧卡写的正文配上新卡的状态栏。
            // 直接置灰并说明原因，比点了没反应强
            val busy = state.turn.isActive
            val canSync = state.cardSyncAvailable && !busy
            SettingsCell(
                title = stringResource(R.string.chat_settings_sync_card),
                subtitle = stringResource(
                    when {
                        // 正在生成时先说这个，它盖过其它情况 —— 这时候点不动，
                        // 用户最需要知道的是「为什么点不动」。
                        // 不能再要求「而且有东西可同步」：这一轮生成完可能就落后了，
                        // 用户此刻看到的却是「已经是最新的」加一个点不动的行
                        busy && state.cardSyncState != CardSyncState.NoCard ->
                            R.string.chat_settings_sync_busy
                        state.cardSyncState == CardSyncState.Behind -> R.string.chat_settings_sync_needed
                        state.cardSyncState == CardSyncState.Unknown -> R.string.chat_settings_sync_unknown
                        state.cardSyncState == CardSyncState.Latest -> R.string.chat_settings_sync_latest
                        else -> R.string.chat_settings_sync_no_card
                    },
                ),
                value = if (canSync) stringResource(R.string.chat_settings_sync_action) else null,
                // 没有可同步的东西就不给点：点了也没事发生，还不如直接置灰
                onClick = if (canSync) viewModel::syncCurrentCard else null,
            )

            CellDivider()

            SettingsCell(
                title = stringResource(R.string.chat_settings_worldbook),
                subtitle = stringResource(R.string.chat_settings_worldbook_soon),
                // 留位：世界书跟着卡走，同步卡时一起换，入口先摆出来但还不能用
                onClick = null,
            )
        }

        SettingsGroup(stringResource(R.string.chat_settings_group_look)) {
            SettingsCell(
                title = stringResource(R.string.chat_settings_background),
                subtitle = stringResource(
                    if (state.chatBackground != null) {
                        R.string.chat_settings_background_set
                    } else {
                        R.string.chat_settings_background_none
                    },
                ),
                value = stringResource(R.string.chat_settings_background_change),
                onClick = { picker.launch("image/*") },
            )

            // 设过才给「去掉」—— 本来就没有背景时摆这一行没有意义
            if (state.chatBackground != null) {
                CellDivider()
                SettingsCell(
                    title = stringResource(R.string.chat_settings_background_remove),
                    onClick = { viewModel.changeChatBackground(null) },
                )
            }
        }

        Text(
            text = stringResource(R.string.chat_settings_background_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MirageColors.TextSecondary,
            modifier = Modifier.padding(start = 4.dp, top = 2.dp, bottom = 16.dp),
        )

        Text(
            text = stringResource(R.string.chat_settings_sync_note),
            style = MaterialTheme.typography.bodySmall,
            color = MirageColors.TextSecondary,
            modifier = Modifier.padding(start = 4.dp, top = 2.dp, bottom = 16.dp),
        )
    }

    if (editingTitle) {
        AlertDialog(
            onDismissRequest = { if (!savingTitle) editingTitle = false },
            title = { Text(stringResource(R.string.session_rename_title)) },
            text = {
                Column {
                    OutlinedTextField(
                        value = titleDraft,
                        onValueChange = { titleDraft = it },
                        label = { Text(stringResource(R.string.session_name)) },
                        singleLine = true,
                        enabled = !savingTitle,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = stringResource(R.string.session_rename_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MirageColors.TextSecondary,
                    )
                }
            },
            confirmButton = {
                val nextTitle = titleDraft.trim()
                TextButton(
                    enabled = nextTitle.isNotEmpty() && nextTitle != state.currentSessionTitle && !savingTitle,
                    onClick = {
                        savingTitle = true
                        viewModel.renameCurrentSession(nextTitle) {
                            savingTitle = false
                            editingTitle = false
                        }
                    },
                ) {
                    Text(stringResource(if (savingTitle) R.string.session_rename_saving else R.string.preset_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { editingTitle = false }, enabled = !savingTitle) {
                    Text(stringResource(R.string.card_cancel))
                }
            },
        )
    }

    if (pickFailed) {
        AlertDialog(
            onDismissRequest = { pickFailed = false },
            text = { Text(stringResource(R.string.image_pick_failed)) },
            confirmButton = {
                TextButton(onClick = { pickFailed = false }) {
                    Text(stringResource(R.string.card_dialog_ok))
                }
            },
        )
    }
}
