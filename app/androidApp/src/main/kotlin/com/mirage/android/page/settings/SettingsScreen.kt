package com.mirage.android.page.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.mirage.android.R
import com.mirage.android.page.chat.BackupSection
import com.mirage.android.page.chat.BackupViewModel
import com.mirage.android.page.chat.ChatViewModel
import com.mirage.android.page.chat.CompactionSection
import com.mirage.android.page.chat.ConfigPanel
import com.mirage.android.page.chat.ContextUsageBar
import com.mirage.android.page.chat.NarrativePresetSection
import com.mirage.android.ui.CellDivider
import com.mirage.android.ui.SettingsCell
import com.mirage.android.ui.SettingsGroup
import com.mirage.android.ui.theme.MirageColors
import com.mirage.android.ui.theme.ThemeMode


/**
 * 设置页。
 *
 * 做成「分组 + 一行行设置项」，而不是把各个功能块平铺下来 ——
 * 平铺的话一整页二十几行，找哪一项都得从头读一遍。
 *
 * 点开某一项才展开它的内容。常用的（模型通道）排在最前，
 * 偶尔用的（备份、调试）往后放。
 */
@Composable
fun SettingsScreen(
    viewModel: ChatViewModel,
    settingsViewModel: SettingsViewModel,
    backupViewModel: BackupViewModel,
) {
    val state by viewModel.state.collectAsState()
    val settingsState by settingsViewModel.state.collectAsState()
    val catalog by settingsViewModel.catalog.collectAsState()
    val backupState by backupViewModel.state.collectAsState()

    // 当前展开的是哪一项。为 null 表示都收着
    var opened by remember { mutableStateOf<SettingsItem?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp),
    ) {
        Text(
            text = stringResource(R.string.tab_settings),
            style = MaterialTheme.typography.titleLarge,
            color = MirageColors.TextPrimary,
            modifier = Modifier.padding(top = 12.dp, bottom = 16.dp),
        )

        // 第一组：和模型打交道的东西。配一次就不太动，但出问题第一个要看它
        SettingsGroup(stringResource(R.string.settings_group_model)) {
            SettingsCell(
                title = stringResource(R.string.settings_channel),
                subtitle = settingsState.modelId.takeIf { it.isNotBlank() },
                value = stringResource(
                    if (settingsState.hasCredential) R.string.settings_key_ready else R.string.settings_key_missing,
                ),
                onClick = { opened = opened.toggle(SettingsItem.Channel) },
            )
            if (opened == SettingsItem.Channel) {
                CellDivider()
                ConfigPanel(
                    state = settingsState,
                    catalog = catalog,
                    onSelectProvider = settingsViewModel::selectProvider,
                    onModelChange = settingsViewModel::updateModelId,
                    onRefreshModels = settingsViewModel::refreshModels,
                    onToggleModelFavorite = settingsViewModel::toggleModelFavorite,
                    onSaveCredential = settingsViewModel::saveCredential,
                    onClearCredential = settingsViewModel::clearCredential,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }

            CellDivider()

            SettingsCell(
                title = stringResource(R.string.preset_title),
                subtitle = stringResource(
                    if (settingsState.narrativePresetIsDefault) {
                        R.string.preset_state_default
                    } else {
                        R.string.preset_state_custom
                    },
                ),
                onClick = { opened = opened.toggle(SettingsItem.Preset) },
            )
            if (opened == SettingsItem.Preset) {
                CellDivider()
                NarrativePresetSection(
                    text = settingsState.narrativePreset,
                    enabled = settingsState.narrativePresetEnabled,
                    isDefault = settingsState.narrativePresetIsDefault,
                    onEnabledChange = settingsViewModel::setNarrativePresetEnabled,
                    onSave = settingsViewModel::updateNarrativePreset,
                    onReset = settingsViewModel::resetNarrativePreset,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
        }

        // 第二组：记忆。聊久了才会用到
        SettingsGroup(stringResource(R.string.settings_group_memory)) {
            SettingsCell(
                title = stringResource(R.string.compaction_title),
                subtitle = if (state.volumes.isEmpty()) {
                    stringResource(R.string.compaction_state_none)
                } else {
                    stringResource(
                        R.string.compaction_state,
                        state.volumes.size,
                        state.compactedTurnCount,
                    )
                },
                onClick = { opened = opened.toggle(SettingsItem.Memory) },
            )
            if (opened == SettingsItem.Memory) {
                CellDivider()
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
                    ContextUsageBar(breakdown = state.tokenBreakdown)
                    CompactionSection(
                        compactedTurnCount = state.compactedTurnCount,
                        volumeCount = state.volumes.size,
                        compacting = state.compacting,
                        notice = state.compactionNotice,
                        onCompact = viewModel::compactNow,
                        onDismissNotice = viewModel::dismissCompactionNotice,
                    )
                }
            }
        }

        // 第三组：数据。存档和备份都是「我的东西在哪」这一类
        SettingsGroup(stringResource(R.string.settings_group_data)) {
            SettingsCell(
                title = stringResource(R.string.backup_title),
                subtitle = stringResource(R.string.settings_backup_note),
                onClick = { opened = opened.toggle(SettingsItem.Backup) },
            )
            if (opened == SettingsItem.Backup) {
                CellDivider()
                BackupSection(
                    notice = backupState.notice,
                    onExport = backupViewModel::exportBackup,
                    onImport = backupViewModel::importBackup,
                    onUnreadable = backupViewModel::reportBackupUnreadable,
                    onDismissNotice = backupViewModel::dismissBackupNotice,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
        }

        // 外观。放在记忆和数据之间：它比备份常用，但不如模型配置要紧
        SettingsGroup(stringResource(R.string.settings_group_look)) {
            SettingsCell(
                title = stringResource(R.string.settings_theme),
                subtitle = stringResource(themeLabel(settingsState.themeMode)),
                onClick = { opened = opened.toggle(SettingsItem.Theme) },
            )
            if (opened == SettingsItem.Theme) {
                CellDivider()
                ThemePicker(
                    current = settingsState.themeMode,
                    onPick = settingsViewModel::setThemeMode,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
        }

        // 第四组：关于。版本号放这里，出问题时第一句要问的就是它
        SettingsGroup(stringResource(R.string.settings_group_about)) {
            SettingsCell(
                title = stringResource(R.string.settings_about),
                value = stringResource(R.string.app_name) + " " + APP_VERSION,
            )
            CellDivider()
            SettingsCell(
                title = stringResource(R.string.settings_local_only),
                subtitle = stringResource(R.string.settings_local_only_note),
            )
        }

        // 底部导航会盖住最后一组，这里留出它的高度
        Column(modifier = Modifier.navigationBarsPadding().padding(bottom = 60.dp)) {}
    }
}

/** 设置页里可以展开的那几项。 */
private enum class SettingsItem { Channel, Preset, Memory, Backup, Theme }

/**
 * 三选一：跟随系统 / 浅色 / 深色。
 *
 * 点一下立刻换，不用再点确定 —— 换配色的效果是当场看得见的，
 * 再加一道确认反而让人试不动。
 */
@Composable
private fun ThemePicker(
    current: ThemeMode,
    onPick: (ThemeMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ThemeMode.entries.forEach { mode ->
            val selected = mode == current
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (selected) MirageColors.Accent else MirageColors.SurfaceVariant,
                modifier = Modifier.weight(1f).clickable { onPick(mode) },
            ) {
                Text(
                    text = stringResource(themeLabel(mode)),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (selected) MirageColors.OnAccent else MirageColors.TextSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                )
            }
        }
    }
}

private fun themeLabel(mode: ThemeMode): Int = when (mode) {
    ThemeMode.System -> R.string.settings_theme_system
    ThemeMode.Light -> R.string.settings_theme_light
    ThemeMode.Dark -> R.string.settings_theme_dark
}

/** 点同一项就收起，点别的就换过去 —— 同时只展开一个，页面才不会越点越长。 */
private fun SettingsItem?.toggle(target: SettingsItem): SettingsItem? =
    if (this == target) null else target

/** 版本号。将来从构建信息里读，现在先写在这里。 */
private const val APP_VERSION = "1.0.0"
