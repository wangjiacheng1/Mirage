package com.mirage.android.page.chat

import com.mirage.android.data.AppSettingsState
import com.mirage.android.data.ConfigIssue
import com.mirage.android.page.settings.ModelCatalogUiState
import com.mirage.android.page.settings.ModelPickerControls
import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.mirage.android.R
import com.mirage.android.data.ImageStore
import com.mirage.android.ui.GlassCard
import com.mirage.android.ui.errorText
import com.mirage.android.ui.narrativeText
import com.mirage.android.ui.theme.MirageColors
import com.mirage.android.ui.turnTotalUsageText
import com.mirage.android.ui.usageText
import com.mirage.engine.chat.ChatTurnPhase
import com.mirage.engine.chat.ChatTurnState
import com.mirage.engine.llm.FinishReason
import com.mirage.engine.llm.ProviderCatalog
import com.mirage.engine.llm.StreamError
import com.mirage.engine.llm.StreamErrorCode
import kotlinx.coroutines.launch



/**
 * 把背景图铺满整个区域。
 *
 * 「铺满」而不是「完整显示」:按原比例完整显示的话,宽高比对不上时
 * 上下或左右会露出一圈底色,看着像图片没加载完。宁可裁掉一部分边角。
 *
 * 先铺一层页面底色再画图:图本身可能带透明区域,不垫底色会直接透到下面的色晕上,
 * 两种背景混在一起很脏。
 */
private fun DrawScope.drawImageSafely(file: java.io.File, fallback: Color) {
    // 底色由外面传进来:这里是绘制回调,读不到主题（那个要 Composable 上下文）
    drawRect(fallback)

    val bitmap = runCatching {
        BitmapFactory.decodeFile(file.path)?.asImageBitmap()
    }.getOrNull() ?: return

    val scale = maxOf(size.width / bitmap.width, size.height / bitmap.height)
    val drawWidth = bitmap.width * scale
    val drawHeight = bitmap.height * scale

    drawImage(
        image = bitmap,
        // 缩放后比区域大,居中对齐就等于把多出来的部分平均裁掉两侧
        dstOffset = IntOffset(
            x = ((size.width - drawWidth) / 2f).toInt(),
            y = ((size.height - drawHeight) / 2f).toInt(),
        ),
        dstSize = IntSize(drawWidth.toInt(), drawHeight.toInt()),
    )
}

/**
 * 对话主界面。
 *
 * 只放每一轮都要用的东西：状态栏、正文、输入框。
 *
 * 接入点配置、备份、压缩、存档列表、角色卡那些都挪到了「角色」和「我的」两个页签 ——
 * 它们要么只配一次、要么偶尔用一次，堆在这里会把正文挤成一小条。
 *
 * 所有文字都来自文案资源，这里不出现任何面向使用者的字面量。
 */
@Composable
fun ChatScreen(
    viewModel: ChatViewModel,
    configIssue: ConfigIssue? = null,
    onBack: (() -> Unit)? = null,
    onSettings: (() -> Unit)? = null,
) {
    val state by viewModel.state.collectAsState()
    // 数值面板默认收起：它是用来核对的，不是主内容，展开着会一直占掉对话的高度
    var statePanelExpanded by remember { mutableStateOf(false) }

    // 对话列表的滚动状态。提到这一层，是因为「回到底部」按钮要浮在列表外面。
    //
    // 「在不在底部」由滚动位置现算，不另外记一个开关：
    // 反向布局下第 0 项就是最新那一条，它露出来了就等于在底部。
    val transcriptListState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val listAtBottom by remember(transcriptListState) {
        derivedStateOf { transcriptListState.firstVisibleItemIndex == 0 }
    }
    var input by remember { mutableStateOf("") }
    // 正在编辑 / 正在确认删除的那条。为 null 表示弹窗没开
    var editing by remember { mutableStateOf<TranscriptEntry?>(null) }
    var deleting by remember { mutableStateOf<TranscriptEntry?>(null) }

    // 这一局设过背景图就铺上。图比屏幕大的部分裁掉、小的部分拉伸铺满 ——
    // 按原比例留白的话，四周会露出一圈底色，看起来像图片没加载好
    val context = LocalContext.current
    val background = remember(state.chatBackground, context) {
        ImageStore(context).resolve(state.chatBackground)
    }
    val fallbackColor = MirageColors.Background

    Box(modifier = Modifier.fillMaxSize()) {
        // 背景图单独铺满整页，**不能和下面那些 padding 串在同一条 Modifier 链上** ——
        // 串在一起的话，它会被 statusBarsPadding 之后的区域裁住，
        // 顶上留出一条没图的空白，看起来像图没铺满
        if (background != null) {
            Box(
                modifier = Modifier.fillMaxSize().drawBehind {
                    drawImageSafely(background, fallbackColor)
                },
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                // 只让开顶部状态栏。底部那条由底部导航自己让 ——
                // 两边都让的话会多出一截空白，输入区就贴不到底了
                .statusBarsPadding()
                // 键盘弹出时整体上移，否则输入框会被盖住
                .imePadding()
                .padding(horizontal = 12.dp),
        ) {
            //顶栏：角色名 + 这一局叫什么
            ChatTopBar(
                characterName = state.cardSummary?.name,
                sessionTitle = state.currentSessionTitle,
                onBack = onBack,
                onSettings = onSettings,
            )

            //状态栏。放在顶栏下面：它是对当前处境的速览，扫一眼就够，不展开只占一行
            StatePanel(
                values = state.stateValues,
                display = state.display,
                expanded = statePanelExpanded,
                onToggle = { statePanelExpanded = !statePanelExpanded },
                // 有可重算的轮次、而且当前没有结算在跑时才给入口。
                // 正在跑的时候再点一次，只会多花一次钱换同一个结果
                onResettle = state.resettleTurn?.let { turn -> { viewModel.retrySettlement(turn) } },
                // 没导卡就整个不显示：状态值是跟着卡走的，没有卡就没有状态
                hasCard = state.cardSummary != null,
                // 用户在角色卡编辑页排过的顺序。没排过是空表，那时按名字排
                hudOrder = state.hudOrder,
            )

            // 对话记录。
            //
            // 包一层 Box 是为了把「回到底部」那个按钮浮在列表上 —— 它得盖住正文一截，
            // 不能占一行高度，否则会把正在读的那段挤走。
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
            ) {
                Transcript(
                    state = state,
                    onRetrySettlement = viewModel::retrySettlement,
                    onCancelSettlement = viewModel::cancelSettlement,
                    onRegenerate = viewModel::regenerate,
                    onEdit = { editing = it },
                    onDelete = { deleting = it },
                    onSwitchVersion = viewModel::switchVersion,
                    listState = transcriptListState,
                    modifier = Modifier.fillMaxSize(),
                )

                JumpToBottomButton(
                    // 只有翻上去看历史时才出现。已经在底部时它没有意义，
                    // 还会一直挡住正文右下角
                    visible = !listAtBottom,
                    onClick = { scope.launch { transcriptListState.animateScrollToItem(0) } },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 10.dp),
                )
            }

            //输入框上方的状态与用量提示
            StatusArea(state, issue = configIssue)

            //输入框
            InputRow(
                value = input,
                onValueChange = { input = it },
                isActive = state.turn.isActive,
                onSend = {
                    viewModel.send(input)
                    input = ""
                },
                onStop = viewModel::stop,
            )
        }
    }

    editing?.let { target ->
        MessageEditDialog(
            initialText = target.text,
            allowRegenerate = target.fromUser,
            onConfirm = {
                viewModel.editMessage(target.id, it)
                editing = null
            },
            onConfirmAndRegenerate = {
                viewModel.editAndRegenerate(target.id, it)
                editing = null
            },
            onDismiss = { editing = null },
        )
    }

    deleting?.let { target ->
        MessageDeleteDialog(
            onConfirm = {
                viewModel.deleteMessage(target.id)
                deleting = null
            },
            onDismiss = { deleting = null },
        )
    }
}

// ---------------------------------------------------------------------------
// 配置区
// ---------------------------------------------------------------------------

/** 模型通道配置区：选接入点、填模型名、存密钥。「我的」页签在用。 */
@Composable
fun ConfigPanel(
    state: AppSettingsState,
    catalog: ModelCatalogUiState,
    onSelectProvider: (String) -> Unit,
    onModelChange: (String) -> Unit,
    onRefreshModels: () -> Unit,
    onToggleModelFavorite: (String) -> Unit,
    onSaveCredential: (String) -> Unit,
    onClearCredential: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var credentialInput by remember { mutableStateOf("") }

    // 外面已经包了卡片，这里不再套一层 —— 两层卡片叠着会多出一圈边
    Column(modifier = modifier.fillMaxWidth()) {
        Column {
            Text(
                text = stringResource(R.string.config_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(8.dp))

            Text(stringResource(R.string.config_provider), style = MaterialTheme.typography.labelMedium)
            ProviderPicker(selectedId = state.providerId, onSelect = onSelectProvider)

            // 未实测过的来源要如实告知，否则一旦失败，使用者会先怀疑自己填错了
            if (ProviderCatalog.unverified.any { it.id == state.providerId }) {
                Text(
                    text = stringResource(R.string.config_unverified_notice),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = state.modelId,
                onValueChange = onModelChange,
                label = { Text(stringResource(R.string.config_model)) },
                placeholder = { Text(stringResource(R.string.config_model_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            ModelPickerControls(
                state = catalog,
                providerId = state.providerId,
                onRefresh = onRefreshModels,
                onSelect = onModelChange,
                onToggleFavorite = onToggleModelFavorite,
            )

            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = credentialInput,
                onValueChange = { credentialInput = it },
                label = { Text(stringResource(R.string.config_credential)) },
                placeholder = { Text(stringResource(R.string.config_credential_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(8.dp))
            Text(
                text = if (state.hasCredential) {
                    stringResource(
                        R.string.config_credential_saved,
                        state.credentialPreview.ifBlank { stringResource(R.string.config_credential_mask) },
                    )
                } else {
                    stringResource(R.string.config_credential_none)
                },
                style = MaterialTheme.typography.bodySmall,
            )
            Spacer(Modifier.height(4.dp))
            Row {
                Button(
                    onClick = {
                        onSaveCredential(credentialInput)
                        // 存完立刻清掉输入框：密钥没有留在屏幕上的理由
                        credentialInput = ""
                    },
                    enabled = credentialInput.isNotBlank(),
                ) {
                    Text(stringResource(R.string.config_save))
                }
                Spacer(Modifier.width(8.dp))
                TextButton(onClick = onClearCredential, enabled = state.hasCredential) {
                    Text(stringResource(R.string.config_clear))
                }
            }
        }
    }
}

/**
 * 来源选择。
 *
 * 用一排按钮而不是下拉菜单：选项数量不多，平铺出来比点开再选少一步操作，
 * 也省掉一个带展开状态的控件。
 */
@Composable
private fun ProviderPicker(selectedId: String, onSelect: (String) -> Unit) {
    Column {
        ProviderCatalog.all.chunked(3).forEach { row ->
            Row {
                row.forEach { profile ->
                    TextButton(onClick = { onSelect(profile.id) }) {
                        Text(
                            text = profile.name,
                            fontWeight = if (profile.id == selectedId) FontWeight.Bold else FontWeight.Normal,
                            color = if (profile.id == selectedId) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------
// 对话记录
// ---------------------------------------------------------------------------

/**
 * 列表里的一行。
 *
 * 把「已定稿的记录」和「正在生成的内容」统一成同一种结构，列表就不必
 * 分两种情况处理。[key] 让列表在内容增删时仍能认出每一行，
 * 没有它的话新消息插入会使所有行整体平移，正在看的内容会突然跳走。
 */
private data class TranscriptRow(
    val key: Any,
    val fromUser: Boolean,
    val text: String,
    /** 回复侧才有。用来把这一行和它那一轮的结算卡片对上。 */
    val turn: Int? = null,
    /**
     * 这一行对应的那条消息。
     *
     * 正在生成的那一行还没进库，所以是 null —— 它也就没有操作入口，
     * 本来也不该有：内容还没生成完，谈不上重新生成或编辑
     */
    val entry: TranscriptEntry? = null,
)

/** 正在生成那一行的固定标识。同一时刻最多只有一行处于这个状态。 */
private const val STREAMING_ROW_KEY = "streaming"

/**
 * 「回到底部」悬浮按钮。
 *
 * 只在往上翻看历史时出现 —— 已经在底部时它没有意义，还会一直挡着正文右下角。
 *
 * 做成淡入淡出而不是直接显示/隐藏：它是浮在正文上的，突然蹦出来会把视线从
 * 正在读的那一行拽走。
 */
@Composable
private fun JumpToBottomButton(
    visible: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier,
    ) {
        Surface(
            shape = CircleShape,
            color = MirageColors.Surface,
            // 浮在正文之上，得有一点影子才分得出层次，否则会和下面的白卡片糊成一片
            shadowElevation = 3.dp,
            modifier = Modifier.clickable(onClick = onClick),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(
                    painter = painterResource(R.drawable.icon_expand_arrow),
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    // 外框大一圈加内边距：图标自身不带留白，按尺寸直接贴会被切
                    modifier = Modifier.size(18.dp).padding(2.dp),
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = stringResource(R.string.chat_jump_to_bottom),
                    style = MaterialTheme.typography.bodySmall,
                    color = MirageColors.TextPrimary,
                )
            }
        }
    }
}

@Composable
private fun Transcript(
    state: ChatUiState,
    /** 列表滚动状态。由外面传进来，好让「回到底部」按钮读到同一个。 */
    listState: LazyListState,
    onRetrySettlement: (Int) -> Unit,
    onCancelSettlement: () -> Unit,
    onRegenerate: (Long) -> Unit,
    onEdit: (TranscriptEntry) -> Unit,
    onDelete: (TranscriptEntry) -> Unit,
    onSwitchVersion: (Long, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val streamingText = state.turn.text
    val showStreaming = streamingText.isNotEmpty() && state.turn.isActive

    if (state.transcript.isEmpty() && !showStreaming) {
        Column(modifier = modifier, verticalArrangement = Arrangement.Center) {
            Text(
                text = stringResource(R.string.chat_empty),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }

    // 按「从新到旧」排列，配合下面的反向布局，最新内容就落在底部
    val rows = buildList {
        if (showStreaming) {
            add(TranscriptRow(STREAMING_ROW_KEY, fromUser = false, text = streamingText))
        }
        for (index in state.transcript.indices.reversed()) {
            val entry = state.transcript[index]
            add(TranscriptRow(entry.id, entry.fromUser, entry.text, entry.turn, entry))
        }
    }


    // 是否跟随最新内容。
    //
    // 🔴 只有「用户自己拖动列表」才会改它，别的任何情况都不改。
    //
    // 上一版栽在这里：当时的判断是「插进新行的那一刻，第 0 项还在不在视口里」。
    // 但反向布局插入新行时，原先那条的下标会从 0 变成 1，列表的视口是锚在
    // 那一条上的 —— 于是判断结果永远是「不在底部」，跟随再也不会发生。
    // 症状正是「发完话，AI 的回复不自动出现，得手动滑一下」。
    //
    // 改成只在滚动过程中记录：拖上去看历史就停止跟随，拖回底部就恢复跟随。
    // 插入新行不伴随滚动，所以它碰不到这个值。
    var followNewest by remember { mutableStateOf(true) }

    // 我们自己触发的滚动不算「用户意图」。
    // 不区分的话，自动滚动过程中读到的中间位置会被当成「用户翻到别处了」而停止跟随
    val autoScrolling = remember { mutableStateOf(false) }
    suspend fun scrollToNewest() {
        autoScrolling.value = true
        listState.scrollToItem(0)
        autoScrolling.value = false
    }

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress to listState.firstVisibleItemIndex }
            .collect { (scrolling, firstIndex) ->
                if (scrolling && !autoScrolling.value) followNewest = firstIndex == 0
            }
    }

    // 内容变了就跟到最新。
    //
    // 同时看「最新一行是谁」和「一共几行」：新回复开始生成时最新一行会换人，
    // 而定稿时是把流式那一行换成正式一条、行数不变 —— 只看其中一个会漏掉一种情况。
    val newestRowKey = rows.firstOrNull()?.key
    LaunchedEffect(newestRowKey, rows.size) {
        if (followNewest) scrollToNewest()
    }

    // 自己刚发出去的那句无条件可见，并重新开始跟随。
    // 发完话看不到自己说了什么，会让人以为没发出去，然后重复发一次（白花一次钱）
    val newestUserEntryId = state.transcript.lastOrNull { it.fromUser }?.id
    LaunchedEffect(newestUserEntryId) {
        if (newestUserEntryId != null) {
            followNewest = true
            scrollToNewest()
        }
    }

    LazyColumn(
        modifier = modifier,
        state = listState,
        // 🔴 反向布局是这里的关键，不是风格选择。
        //
        // 它让列表从底部开始排布，于是：
        // 一、正在变长的那条消息，底边始终贴着视口底边、向上生长，
        //     新产出的文字永远可见，不需要任何代码去追着滚动；
        // 二、使用者往上翻看历史时，列表自然停住，没有代码来抢控制权。
        //
        // 先前的做法是每收到一个字就触发一次滚动到底部，有两个连带问题：
        // 滚动动画被不断取消重启造成抖动，以及「滚到某一项」的语义是把该项
        // 顶部对齐视口顶部 —— 当这一项比屏幕还高时，永远到不了它的末尾，
        // 手动下拉也会被立刻拽回去。反向布局把这两个问题一并消除。
        reverseLayout = true,
    ) {
        items(
            count = rows.size,
            key = { position -> rows[position].key },
        ) { position ->
            val row = rows[position]
            // 反向布局下，先画的在下面。结算卡片要出现在这条回复的下方，
            // 所以它得排在气泡前面 —— 这一点和正常阅读顺序相反，容易写错
            row.turn?.let { turn ->
                state.settlementOf(turn)?.let { record ->
                    SettlementReceiptCard(
                        record = record,
                        queuedAhead = state.queuedAhead(turn),
                        onRetry = onRetrySettlement,
                        onCancel = onCancelSettlement,
                    )
                }
            }
            // 反向布局下先画的在下面，所以操作行要排在气泡前面才会显示在气泡下方
            row.entry?.let { entry ->
                MessageActions(
                    entry = entry,
                    enabled = !state.turn.isActive,
                    onRegenerate = { onRegenerate(entry.id) },
                    onEdit = { onEdit(entry) },
                    onDelete = { onDelete(entry) },
                    onSwitchVersion = { delta -> onSwitchVersion(entry.id, delta) },
                )
            }
            MessageBubble(
                fromUser = row.fromUser,
                text = row.text,
                speaker = state.cardSummary?.name,
            )
        }
    }
}

/**
 * 一条消息。
 *
 * 两边长得完全不一样，这是刻意的：
 *
 * - **模型的回复**是通栏白卡片，上面标着角色名。正文才是主角，所以不做气泡、
 *   不收窄宽度 —— 一段几百字的叙述挤在 85% 宽的气泡里很难读。
 * - **自己说的话**是右侧橙色气泡、收窄。它更像「我插了一句」，
 *   短、靠边、一眼能跳过。
 *
 * 左右分置是基本要求：同侧显示时回复一长，谁说的话会完全分不清。
 */
@Composable
private fun MessageBubble(fromUser: Boolean, text: String, speaker: String?) {
    if (fromUser) {
        UserBubble(text)
    } else {
        AssistantBlock(text = text, speaker = speaker)
    }
}

/** 自己说的那句：右侧橙色气泡，收窄。 */
@Composable
private fun UserBubble(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.End,
    ) {
        Surface(
            shape = RoundedCornerShape(topStart = 16.dp, topEnd = 16.dp, bottomStart = 16.dp, bottomEnd = 4.dp),
            color = MirageColors.Accent,
            modifier = Modifier.fillMaxWidth(0.82f),
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                color = MirageColors.OnAccent,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }
    }
}

/** 模型的回复：通栏白卡片，顶上一行角色名。 */
@Composable
private fun AssistantBlock(text: String, speaker: String?) {
    GlassCard(
        // 左下角收成小圆角，做出一个朝左下的尖 —— 和用户气泡右下角的尖相对，
        // 一眼就能看出这句话是从左边来的
        corner = 16.dp,
        bottomStart = 4.dp,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            // 没导卡时不编一个名字出来，直接只显示正文
            speaker?.takeIf { it.isNotBlank() }?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.titleSmall,
                    color = MirageColors.TextPrimary,
                    modifier = Modifier.padding(bottom = 6.dp),
                )
            }
            // 正文按角色扮演的排版约定渲染：*动作* 斜体淡一档、「台词」加深
            Text(
                text = narrativeText(text),
                style = MaterialTheme.typography.bodyLarge,
                color = MirageColors.NarrationText,
            )
        }
    }
}

// ---------------------------------------------------------------------------
// 状态区
// ---------------------------------------------------------------------------

@Composable
private fun StatusArea(state: ChatUiState, issue: ConfigIssue?) {
    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        issue?.let { issue ->
            Text(
                text = stringResource(
                    when (issue) {
                        ConfigIssue.MissingCredential -> R.string.error_need_credential
                        ConfigIssue.MissingModel -> R.string.error_need_model
                    },
                ),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        phaseText(state.turn)?.let {
            Text(it, style = MaterialTheme.typography.bodySmall)
        }

        // 省略了历史必须说出来。聊着聊着模型突然不记得前面的事，
        // 用户只会以为「这 AI 记性真差」，而真相是我们没把那段发过去
        if (state.droppedHistoryCount > 0) {
            Text(
                text = stringResource(R.string.context_trimmed, state.droppedHistoryCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        state.turn.error?.let { error ->
            Text(
                text = errorText(error),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
            // 服务方的原话单独一行。它常常是英文或很技术化，不适合当主提示，
            // 但排查时往往只有它说得清到底怎么了
            error.diagnostic?.takeIf { it.isNotBlank() }?.let { detail ->
                Text(
                    text = stringResource(R.string.error_detail, detail),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        finishNote(state.turn.finishReason, state.turn.phase)?.let {
            Text(it, style = MaterialTheme.typography.bodySmall)
        }

        if (state.turn.phase == ChatTurnPhase.Completed) {
            Text(
                text = usageText(state.turn.usage),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // 一轮会发两次请求，上面那行只是正文那一笔。
            // 后台算状态栏那笔用户看不见，不摆出来就等于账是不全的
            state.latestSettlementUsage?.let { settlement ->
                turnTotalUsageText(state.turn.usage, settlement)?.let { line ->
                    Text(
                        text = line,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            state.turn.servingProvider?.let {
                Text(
                    text = stringResource(R.string.usage_served_by, it),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun phaseText(turn: ChatTurnState): String? = when {
    turn.isThinkingOnly -> stringResource(R.string.phase_thinking)
    turn.phase == ChatTurnPhase.Connecting -> stringResource(R.string.phase_connecting)
    turn.phase == ChatTurnPhase.Preparing -> stringResource(R.string.phase_preparing)
    turn.phase == ChatTurnPhase.Generating -> stringResource(R.string.phase_generating)
    turn.phase == ChatTurnPhase.Cancelled -> stringResource(R.string.phase_cancelled)
    else -> null
}

@Composable
private fun finishNote(reason: FinishReason?, phase: ChatTurnPhase): String? {
    if (phase != ChatTurnPhase.Completed) return null
    return when (reason) {
        FinishReason.Length -> stringResource(R.string.finish_length)
        FinishReason.ContentFilter -> stringResource(R.string.finish_content_filter)
        else -> null
    }
}

// ---------------------------------------------------------------------------
// 输入区
// ---------------------------------------------------------------------------

@Composable
private fun InputRow(
    value: String,
    onValueChange: (String) -> Unit,
    isActive: Boolean,
    onSend: () -> Unit,
    onStop: () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        // 停止的真实含义必须说清楚：它只是不再显示，服务方可能照样把这次回复生成完，
        // 费用不一定减少。暗示「停止=省钱」会让使用者做出错误判断
        if (isActive) {
            Text(
                text = stringResource(R.string.chat_stop_explain),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
        }

        // 输入框和发送键在同一张卡片里：它们是一组动作，
        // 分成两块会让人觉得发送键是独立于输入框的另一个东西
        GlassCard(corner = 20.dp, modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = stringResource(R.string.chat_input_hint),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MirageColors.TextTertiary,
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    enabled = !isActive,
                    textStyle = MaterialTheme.typography.bodyLarge
                        .copy(color = MirageColors.TextPrimary),
                    cursorBrush = SolidColor(MirageColors.Accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            // 下面一行：左边留给以后的工具入口，右边是发送
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 12.dp, end = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // 加号暂时不接任何功能。先占住位置，省得以后加进来又要重排这一行
                ToolButton(R.drawable.icon_small_add_grey)

                Spacer(Modifier.weight(1f))

                SendButton(
                    isActive = isActive,
                    enabled = isActive || value.isNotBlank(),
                    onClick = if (isActive) onStop else onSend,
                )
            }
        }
    }
}

/** 发送键。生成中显示停止。 */
@Composable
private fun SendButton(isActive: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Surface(
        shape = CircleShape,
        // 不能点的时候用灰底，不要只把图标调淡 —— 整个按钮看上去就该是「现在按不了」
        color = if (enabled) MirageColors.Accent else MirageColors.SurfaceVariant,
        modifier = Modifier
            .size(SEND_BUTTON_SIZE)
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            if (isActive) {
                Text(
                    text = stringResource(R.string.chat_stop),
                    style = MaterialTheme.typography.labelSmall,
                    color = MirageColors.OnAccent,
                )
            } else {
                Image(
                    painter = painterResource(R.drawable.icon_send_white),
                    contentDescription = stringResource(R.string.chat_send),
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(17.dp),
                )
            }
        }
    }
}

/**
 * 输入框下面那一排工具按钮：圆形浅灰底 + 居中的图标。
 *
 * 和发送键一样大，这一排才是齐的。图标比底盘小一圈，不然会顶到圆边。
 */
@Composable
private fun ToolButton(icon: Int, onClick: (() -> Unit)? = null) {
    Surface(
        shape = CircleShape,
        color = MirageColors.SurfaceVariant,
        modifier = Modifier
            .size(SEND_BUTTON_SIZE)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Image(
                painter = painterResource(icon),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/**
 * 发送键和工具按钮的直径。
 *
 * 两者必须一样大 —— 它们排在同一行，大小不一会让这一行看着是歪的。
 */
private val SEND_BUTTON_SIZE = 38.dp
