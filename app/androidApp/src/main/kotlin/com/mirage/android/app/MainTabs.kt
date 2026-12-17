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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.mirage.android.page.character.CardEditScreen
import com.mirage.android.page.character.CharacterScreen
import com.mirage.android.page.character.CreateCharacterFlow
import com.mirage.android.page.story.StoryScreen
import com.mirage.android.page.chat.ChatScreen
import com.mirage.android.page.chat.ChatSettingsScreen
import com.mirage.android.page.chat.ChatViewModel
import com.mirage.android.R
import com.mirage.android.ui.theme.MirageColors
import com.mirage.android.page.settings.SettingsScreen
import com.mirage.engine.card.CardExtras
import com.mirage.engine.card.CardParseResult
import com.mirage.engine.card.CharacterCardParser

/** 底部三个页签。 */
enum class MainTab {
    /** 故事：全部存档。点某一局后进入独立的全屏聊天页。 */
    Story,

    /** 角色：角色卡导入、查看、改写。 */
    Character,

    /** 我的：接入点与密钥、备份、压缩、叙事要求。 */
    Settings,
}

/** 全屏聊天流程里现在显示哪一页。 */
private enum class ChatLayer {
    /** 聊天：正文、状态栏、输入框。 */
    Chat,

    /** 本局设置。从聊天页右上角进来，返回时回到聊天。 */
    Settings,
}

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
 * 切页签不该影响正在进行的生成，所以三个页签共用同一个 ViewModel，
 * 只是显示不同的部分。换页签只是换显示，不碰任何正在跑的任务。
 */
@Composable
fun MainTabs(viewModel: ChatViewModel) {
    val state by viewModel.state.collectAsState()
    var tab by remember { mutableStateOf(MainTab.Story) }

    /**
     * 全屏聊天流程当前停在哪一页；为 null 时显示底部三个主 Tab。
     *
     * 聊天和本局设置放在主 Tab 容器外面，所以这两页都不会显示底部导航。
     * 原先选中的主 Tab 保持不变，退出聊天后仍回到进来之前的那一页。
     */
    var chatLayer by remember { mutableStateOf<ChatLayer?>(null) }

    /**
     * 「角色」页签里正在编辑哪张卡。为 null 表示停在卡片网格那一层。
     *
     * 存卡编号而不是整张卡：卡被改过之后，界面状态里那份会更新，
     * 存着旧对象的话编辑页里显示的还是改之前的内容。
     */
    var editingCardId by remember { mutableStateOf<Long?>(null) }
    var creatingCard by remember { mutableStateOf(false) }

    val currentChatLayer = chatLayer
    if (currentChatLayer != null) {
        // 全屏流程内的系统返回与顶栏返回走同一条层级：设置 → 聊天 → 进入前的页面。
        BackHandler {
            chatLayer = if (currentChatLayer == ChatLayer.Settings) ChatLayer.Chat else null
        }
        when (currentChatLayer) {
            ChatLayer.Chat -> ChatScreen(
                viewModel = viewModel,
                onBack = { chatLayer = null },
                onSettings = { chatLayer = ChatLayer.Settings },
            )

            ChatLayer.Settings -> ChatSettingsScreen(
                viewModel = viewModel,
                onBack = { chatLayer = ChatLayer.Chat },
            )
        }
        return
    }

    if (creatingCard) {
        CreateCharacterFlow(viewModel, onClose = { creatingCard = false })
        return
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
            when (tab) {
                MainTab.Story -> StoryScreen(
                    viewModel = viewModel,
                    onOpenSession = { sessionId ->
                        viewModel.openSession(sessionId)
                        chatLayer = ChatLayer.Chat
                    },
                    // 新建：跳去角色库挑一张卡。那才是「选谁陪我玩」的地方，
                    // 在这里再摆一个选卡列表只会把同一件事做两遍
                    onNewStory = { tab = MainTab.Character },
                )

                MainTab.Character -> {
                    val editing = editingCardId?.let { id -> state.cards.firstOrNull { it.id == id } }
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
                                viewModel.editCard(editing.id, edits, stateFields)
                            },
                            onBack = { editingCardId = null },
                            onSaveOrder = { order -> viewModel.saveHudOrder(editing.id, order) },
                            savedOrder = viewModel.readHudOrder(editing.id),
                            avatar = CardExtras.avatarOf(parsed.card),
                            onChangeAvatar = { name -> viewModel.changeAvatar(editing.id, name) },
                        )
                    } else {
                        CharacterScreen(
                            viewModel = viewModel,
                            onEditCard = { editingCardId = it.id },
                            onCreateCard = { creatingCard = true },
                            onStartChat = { chatLayer = ChatLayer.Chat },
                        )
                    }
                }

                MainTab.Settings -> SettingsScreen(viewModel)
            }
        }

        BottomBar(current = tab, onSelect = { tab = it })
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
