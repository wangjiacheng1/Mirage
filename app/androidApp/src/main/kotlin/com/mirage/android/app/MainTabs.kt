package com.mirage.android.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mirage.android.page.character.CardEditScreen
import com.mirage.android.page.character.CharacterScreen
import com.mirage.android.page.character.CreateCharacterFlow
import com.mirage.android.page.character.StoryResourcesViewModel
import com.mirage.android.page.character.CharacterViewModel
import com.mirage.android.page.story.StoryScreen
import com.mirage.android.page.story.StoryViewModel
import com.mirage.android.page.chat.ChatScreen
import com.mirage.android.page.chat.ChatSettingsScreen
import com.mirage.android.page.chat.ChatViewModel
import com.mirage.android.page.chat.BackupViewModel
import com.mirage.android.R
import com.mirage.android.ui.theme.MirageColors
import com.mirage.android.page.settings.SettingsScreen
import com.mirage.android.page.settings.SettingsViewModel
import com.mirage.engine.card.CardExtras
import com.mirage.engine.card.CardParseResult
import com.mirage.engine.card.CharacterCardParser

/**
 * App 的主框架：底部三个页签 + 当前页签的内容。
 *
 * ## 为什么要分页签
 *
 * 之前所有东西都堆在聊天页顶部：接入点配置、备份、压缩、存档列表、角色卡导入、
 * 状态栏，一共七块。它们一直占着屏幕，正文被挤到只剩下面一小条。
 *
 * 这些东西的使用频率差得很远 —— 密钥配一次就不动了，备份偶尔用一次，
 * 而正文是每一轮都在看的。按频率分开之后，聊天页只留每轮都要用的东西。
 *
 * ## 为什么页签状态放在这里
 *
 * 各功能的状态持有者都由同一个 Activity 提供，切页签只是换显示，不结束聊天任务。
 * 这里只负责页面组合和少量开局回调；模型、角色、资源、备份各有自己的状态入口。
 */
@Composable
fun MainTabs(
    viewModel: ChatViewModel,
    backupViewModel: BackupViewModel,
    storyResourcesViewModel: StoryResourcesViewModel,
    settingsViewModel: SettingsViewModel,
    characterViewModel: CharacterViewModel,
    storyViewModel: StoryViewModel,
) {
    val state by viewModel.state.collectAsState()
    val settingsState by settingsViewModel.state.collectAsState()
    val cards by characterViewModel.cards.collectAsState()
    // 所有页面位置和跳转规则集中在一个纯 Kotlin 状态里，界面只负责把它画出来。
    var navigation by rememberSaveable(stateSaver = AppNavigationState.Saver) {
        mutableStateOf(AppNavigationState())
    }

    val currentPage = navigation.fullScreen
    if (currentPage != null) {
        if (currentPage == FullScreenPage.Chat || currentPage == FullScreenPage.ChatSettings) {
            // 系统返回与聊天页、本局设置的顶栏返回共用同一条规则。
            BackHandler { navigation = navigation.backFromChat() }
        }
        when (currentPage) {
            FullScreenPage.Chat -> ChatScreen(
                viewModel = viewModel,
                configIssue = settingsState.issue,
                onBack = { navigation = navigation.backFromChat() },
                onSettings = { navigation = navigation.openChatSettings() },
            )

            FullScreenPage.ChatSettings -> ChatSettingsScreen(
                viewModel = viewModel,
                onBack = { navigation = navigation.backFromChat() },
            )

            FullScreenPage.CreateCharacter -> CreateCharacterFlow(
                viewModel = characterViewModel,
                onClose = { navigation = navigation.closeCreateCharacter() },
            )
        }
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            when (navigation.tab) {
                MainTab.Story -> StoryScreen(
                    viewModel = storyViewModel,
                    currentSessionId = state.currentSessionId,
                    onDeleteSession = viewModel::deleteSession,
                    onOpenSession = { sessionId ->
                        viewModel.openSession(sessionId)
                        navigation = navigation.openChat()
                    },
                    // 新建：跳去角色库挑一张卡。那才是「选谁陪我玩」的地方，
                    // 在这里再摆一个选卡列表只会把同一件事做两遍
                    onNewStory = { navigation = navigation.selectTab(MainTab.Character) },
                )

                MainTab.Character -> {
                    val editing = navigation.editingCardId?.let { id -> cards.firstOrNull { it.id == id } }
                    // 认卡原文做缓存键：正文在流式输出时这里每来一个字就重组一次，
                    // 不缓存的话整张卡会被反复解析
                    val parsed = remember(editing?.rawJson) {
                        editing?.let {
                            CharacterCardParser.parse(it.rawJson) as? CardParseResult.Success
                        }
                    }
                    if (editing != null && parsed != null) {
                        CardEditScreen(
                            card = parsed.card,
                            onSave = { edits, stateFields ->
                                characterViewModel.editCard(editing.id, edits, stateFields)
                            },
                            onBack = { navigation = navigation.closeCardEditor() },
                            onSaveOrder = { order -> viewModel.saveHudOrder(editing.id, order) },
                            savedOrder = viewModel.readHudOrder(editing.id),
                            avatar = CardExtras.avatarOf(parsed.card),
                            onChangeAvatar = { name ->
                                characterViewModel.changeAvatar(editing.id, name) { avatar ->
                                    viewModel.updateActiveAvatar(editing.id, avatar)
                                }
                            },
                        )
                    } else {
                        CharacterScreen(
                            viewModel = characterViewModel,
                            storyResourcesViewModel = storyResourcesViewModel,
                            currentCardName = state.cardSummary?.name,
                            onStartCard = { cardId, onStarted, onFailure ->
                                viewModel.startWithCard(cardId, onStarted, onFailure)
                            },
                            onImportCard = { text ->
                                viewModel.importCard(text, characterViewModel::reportCardImportFailure)
                            },
                            onEditCard = { navigation = navigation.openCardEditor(it.id) },
                            onCreateCard = { navigation = navigation.openCreateCharacter() },
                            onStartChat = { navigation = navigation.openChat() },
                        )
                    }
                }

                MainTab.Settings -> SettingsScreen(
                    viewModel = viewModel,
                    settingsViewModel = settingsViewModel,
                    backupViewModel = backupViewModel,
                )
            }
        }

        BottomBar(
            current = navigation.tab,
            onSelect = { navigation = navigation.selectTab(it) },
        )
    }
}

/**
 * 底部导航条。
 *
 * 没用 Material 自带的 `NavigationBar`：它会给选中项加一个胶囊形底色，
 * 而设计稿是「图标变深 + 文字变深」这种更轻的表达。与其去覆盖它的默认样式，
 * 不如直接用一行三等分，代码还更好读。
 */
@Composable
private fun BottomBar(current: MainTab, onSelect: (MainTab) -> Unit) {
    Column {
        HorizontalDivider(color = MirageColors.Divider)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                // 半透明，让背景的色晕透上来 —— 实色白会在这里切出一条硬边
                .background(MirageColors.GlassSurface)
                .navigationBarsPadding()
                .padding(top = 4.dp),
        ) {
            MainTab.entries.forEach { entry ->
                BottomBarItem(
                    tab = entry,
                    selected = current == entry,
                    onClick = { onSelect(entry) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** 底部导航里的一项：图标 + 名字。 */
@Composable
private fun BottomBarItem(
    tab: MainTab,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            // 去掉点击水波：整条导航是浅色的，水波在这里显得很吵
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            )
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Image(
            painter = painterResource(iconOf(tab, selected)),
            contentDescription = labelOf(tab),
            modifier = Modifier.size(22.dp),
        )
        Text(
            text = labelOf(tab),
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) MirageColors.TextPrimary else MirageColors.TextTertiary,
            modifier = Modifier.padding(top = 3.dp),
        )
    }
}

/** 选中和没选中是两张不同的图，不靠改颜色 —— 设计稿里两者的粗细也不一样。 */
private fun iconOf(tab: MainTab, selected: Boolean): Int = when (tab) {
    MainTab.Story -> if (selected) R.drawable.icon_story_selected else R.drawable.icon_story_unselected
    MainTab.Character -> if (selected) R.drawable.icon_role_selected else R.drawable.icon_role_unselected
    MainTab.Settings -> if (selected) R.drawable.icon_setting_selected else R.drawable.icon_setting_unselected
}

@Composable
private fun labelOf(tab: MainTab): String = when (tab) {
    MainTab.Story -> stringResource(R.string.tab_story)
    MainTab.Character -> stringResource(R.string.tab_character)
    MainTab.Settings -> stringResource(R.string.tab_settings)
}





/** 页签里的小标题。 */
@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.padding(bottom = 8.dp),
    )
}

/** 区块之间的分隔线。 */
@Composable
private fun Divider() {
    HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))
}
