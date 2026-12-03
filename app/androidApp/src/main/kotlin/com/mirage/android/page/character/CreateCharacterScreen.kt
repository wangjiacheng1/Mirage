package com.mirage.android.page.character

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Dp
import com.mirage.android.R
import com.mirage.android.page.chat.ChatViewModel
import com.mirage.android.ui.theme.MirageColors
import com.mirage.engine.card.CardCreation
import com.mirage.engine.card.CardExtras
import com.mirage.engine.card.CardField
import com.mirage.engine.card.CardInterview
import com.mirage.engine.card.CardInterviewDraft
import com.mirage.engine.card.CardInterviewFailure
import com.mirage.engine.card.CardInterviewTopic
import com.mirage.engine.card.CardParseResult
import com.mirage.engine.card.CharacterCard
import com.mirage.engine.card.CharacterCardParser
import com.mirage.engine.llm.ChatMessage
import com.mirage.engine.llm.ChatRole
import com.mirage.engine.llm.StreamErrorCode
import com.mirage.engine.store.StoredCard
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private enum class CreationPage { Start, Interview, Copy, Edit }

/** 从选择创建方式到确认入库，全程不切换正在玩的故事。 */
@Composable
fun CreateCharacterFlow(viewModel: ChatViewModel, onClose: () -> Unit) {
    val state by viewModel.state.collectAsState()
    val scope = rememberCoroutineScope()
    var page by remember { mutableStateOf(CreationPage.Start) }
    var editSource by remember { mutableStateOf(CreationPage.Start) }
    var editing by remember { mutableStateOf<CharacterCard?>(null) }
    var copyOrder by remember { mutableStateOf(emptyList<String>()) }
    var messages by remember { mutableStateOf(emptyList<ChatMessage>()) }
    var draft by remember { mutableStateOf(CardInterviewDraft()) }
    var input by rememberSaveable { mutableStateOf("") }
    var job by remember { mutableStateOf<Job?>(null) }
    var waiting by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var retryDraft by remember { mutableStateOf<Boolean?>(null) }
    var error by remember { mutableStateOf<Int?>(null) }
    var tokens by remember { mutableStateOf(0L) }
    var unknownUsage by remember { mutableStateOf(false) }
    var draftReady by remember { mutableStateOf(false) }
    var leaveDestination by remember { mutableStateOf<Boolean?>(null) }

    fun openEditor(card: CharacterCard, from: CreationPage, order: List<String> = emptyList()) {
        editing = card
        editSource = from
        copyOrder = order
        error = null
        page = CreationPage.Edit
    }

    fun runTurn(text: String, finalize: Boolean) {
        if (waiting || (finalize && messages.none { it.role == ChatRole.Assistant })) return
        if (text.isNotBlank()) {
            messages = messages + ChatMessage(ChatRole.User, text.trim())
            draft = draft.reopenInterview()
            draftReady = false
        }
        if (messages.isEmpty()) return
        input = ""
        val history = messages
        val current = draft
        retryDraft = finalize
        waiting = true
        error = null
        job = scope.launch {
            try {
                val result = viewModel.askCardInterview(history, current, finalize)
                val usage = result?.usage?.totalTokens
                if (usage != null) tokens += usage.toLong() else if (result != null) unknownUsage = true
                val reply = result?.reply
                if (reply == null) {
                    error = when {
                        result == null -> R.string.card_ai_model_missing
                        result.streamError == StreamErrorCode.Unauthorized || result.streamError == StreamErrorCode.Forbidden -> R.string.card_ai_auth_error
                        result.streamError == StreamErrorCode.ModelUnavailable -> R.string.card_ai_model_unavailable
                        result.streamError == StreamErrorCode.QuotaExhausted -> R.string.card_ai_quota
                        result.streamError == StreamErrorCode.RateLimited -> R.string.card_ai_rate_limit
                        result.streamError == StreamErrorCode.IdleTimeout -> R.string.card_ai_timeout
                        result.failure == CardInterviewFailure.RequestFailed -> R.string.card_ai_request_failed
                        result.failure == CardInterviewFailure.Incomplete -> R.string.card_ai_incomplete
                        result.failure == CardInterviewFailure.InvalidReply -> R.string.card_ai_invalid_reply
                        result.failure == CardInterviewFailure.InvalidDraft -> R.string.card_ai_invalid_draft
                        else -> R.string.card_ai_failed
                    }
                } else {
                    messages = messages + ChatMessage(ChatRole.Assistant, reply.text)
                    draft = reply.draft
                    retryDraft = null
                    if (finalize) reply.draft.toCard()?.let {
                        draftReady = true
                        openEditor(it, CreationPage.Interview)
                    }
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                error = R.string.card_ai_failed
                unknownUsage = true
            } finally {
                waiting = false
            }
        }
    }

    fun leaveInterview() {
        if (messages.isNotEmpty() || input.isNotBlank()) leaveDestination = false else page = CreationPage.Start
    }

    BackHandler(enabled = page != CreationPage.Edit) {
        when (page) {
            CreationPage.Start -> onClose()
            CreationPage.Interview -> leaveInterview()
            CreationPage.Copy -> { error = null; page = CreationPage.Start }
            CreationPage.Edit -> Unit
        }
    }

    if (page == CreationPage.Edit) {
        val card = editing ?: return
        Box(Modifier.fillMaxSize().background(MirageColors.Background).navigationBarsPadding()) {
            CardEditScreen(
                card = card,
                onSave = { _, _ -> },
                onBack = { error = null; page = editSource },
                savedOrder = copyOrder,
                avatar = CardExtras.avatarOf(card),
                onCreateSave = { edits, fields, order ->
                    if (!saving) {
                        saving = true
                        error = null
                        scope.launch {
                            try {
                                error = viewModel.saveCreatedCard(card, edits, fields, order ?: copyOrder.takeIf { it.isNotEmpty() })
                                if (error == null) onClose()
                            } finally {
                                saving = false
                            }
                        }
                    }
                },
                saving = saving,
                saveError = error,
                creationUsage = if (editSource == CreationPage.Interview) interviewUsageLabel(tokens, unknownUsage) else null,
            )
        }
        return
    }

    when (page) {
        CreationPage.Start -> CreationStart(
            onBack = onClose,
            onManual = { openEditor(CardCreation.blank(), CreationPage.Start) },
            onAi = { page = CreationPage.Interview },
            onCopy = { page = CreationPage.Copy },
        )
        CreationPage.Copy -> {
            val copySuffix = stringResource(R.string.card_create_copy_name)
            CopyCardPicker(state.cards, error, onBack = { error = null; page = CreationPage.Start }) { source ->
                val original = (CharacterCardParser.parse(source.rawJson) as? CardParseResult.Success)?.card
                if (original == null) {
                    error = R.string.card_create_invalid
                } else {
                    val base = original.name + copySuffix
                    val taken = state.cards.map { it.name }.toSet()
                    val name = if (base !in taken) base else generateSequence(2) { it + 1 }
                        .map { "$base $it" }.first { it !in taken }
                    openEditor(CardCreation.copyDraft(original, name), CreationPage.Copy, viewModel.readHudOrder(source.id))
                }
            }
        }
        CreationPage.Interview -> InterviewScreen(
            messages = messages,
            draft = draft,
            input = input,
            waiting = waiting,
            error = error,
            canRetry = retryDraft != null,
            tokens = tokens,
            unknownUsage = unknownUsage,
            onInput = { input = it },
            onSend = {
                if (input.isNotBlank()) {
                    val confirm = messages.any { it.role == ChatRole.Assistant } && CardInterview.isDraftRequest(input)
                    runTurn(input, confirm)
                }
            },
            onExample = { input = it },
            onGenerate = { runTurn(input, true) },
            draftReady = draftReady,
            onRetry = { retryDraft?.let { runTurn("", it) } },
            onStop = {
                job?.cancel()
                unknownUsage = true
                error = R.string.card_ai_stopped
            },
            onBack = ::leaveInterview,
            onClose = { if (messages.isEmpty() && input.isBlank()) onClose() else leaveDestination = true },
        )
        CreationPage.Edit -> Unit
    }

    leaveDestination?.let { exitFlow ->
        AlertDialog(
            onDismissRequest = { leaveDestination = null },
            title = { Text(stringResource(R.string.card_ai_discard)) },
            text = { Text(stringResource(R.string.card_ai_discard_detail)) },
            confirmButton = { TextButton(onClick = {
                job?.cancel()
                if (exitFlow) onClose() else {
                    leaveDestination = null
                    messages = emptyList()
                    draft = CardInterviewDraft()
                    draftReady = false
                    input = ""
                    retryDraft = null
                    error = null
                    tokens = 0L
                    unknownUsage = false
                    page = CreationPage.Start
                }
            }) { Text(stringResource(R.string.card_ai_leave)) } },
            dismissButton = { TextButton(onClick = { leaveDestination = null }) { Text(stringResource(R.string.card_cancel)) } },
        )
    }
}

/** 显示新建角色与 AI 建卡的页头。 */
@Composable
private fun CreationHeader(title: Int, onBack: () -> Unit, onClose: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().background(MirageColors.Surface).statusBarsPadding()) {
        Row(Modifier.padding(horizontal = 8.dp).heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(painterResource(R.drawable.icon_left_arrow), stringResource(R.string.chat_back), Modifier.size(14.dp), tint = MirageColors.TextPrimary)
            }
            Text(stringResource(title), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = MirageColors.TextPrimary)
            if (onClose != null) IconButton(onClick = onClose) {
                Icon(painterResource(R.drawable.icon_small_close), stringResource(R.string.card_ai_leave), Modifier.size(13.dp), tint = MirageColors.TextSecondary)
            }
        }
        HorizontalDivider(color = MirageColors.Divider.copy(alpha = 0.55f))
    }
}

/** 显示手动输入、AI 创建和复制现有卡三种方式。 */
@Composable
private fun CreationStart(onBack: () -> Unit, onManual: () -> Unit, onAi: () -> Unit, onCopy: () -> Unit) {
    Column(Modifier.fillMaxSize().background(MirageColors.Background).navigationBarsPadding()) {
        CreationHeader(R.string.card_create_title, onBack)
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(Modifier.padding(start = 4.dp, end = 4.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.card_create_question), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = MirageColors.TextPrimary)
                Text(stringResource(R.string.card_create_explainer), style = MaterialTheme.typography.bodyMedium, color = MirageColors.TextSecondary)
            }
            CreationOption(R.drawable.icon_pen, R.string.card_create_manual, R.string.card_create_manual_detail, onManual)
            CreationOption(R.drawable.icon_ai_robot, R.string.card_create_ai, R.string.card_create_ai_detail, onAi, recommended = true)
            CreationOption(R.drawable.icon_copy, R.string.card_create_copy, R.string.card_create_copy_detail, onCopy)
        }
        Text(stringResource(R.string.card_create_footer), Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 16.dp), color = MirageColors.TextSecondary, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
    }
}

/** 显示一张可点的创建方式卡片。 */
@Composable
private fun CreationOption(icon: Int, title: Int, detail: Int, onClick: () -> Unit, recommended: Boolean = false) {
    Surface(
        onClick = onClick, modifier = Modifier.fillMaxWidth(), color = MirageColors.Surface, shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, MirageColors.Divider.copy(alpha = 0.65f)),
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CreationGlyph(icon, 50.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(title), Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = MirageColors.TextPrimary)
                    if (recommended) Surface(shape = CircleShape, color = MirageColors.TextPrimary) {
                        Text(stringResource(R.string.card_create_recommended), Modifier.padding(horizontal = 7.dp, vertical = 2.dp), color = MirageColors.Background, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                }
                Text(stringResource(detail), style = MaterialTheme.typography.bodySmall, color = MirageColors.TextSecondary)
            }
            CreationChevron()
        }
    }
}

/** 用主题给设计图标的底板和图形着色。 */
@Composable
private fun CreationGlyph(icon: Int, size: Dp, highlighted: Boolean = false, round: Boolean = false) {
    val background = if (highlighted) MirageColors.Accent.copy(alpha = 0.14f) else MirageColors.SurfaceVariant
    Box(Modifier.size(size).background(background, if (round) CircleShape else RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), null, Modifier.fillMaxSize(), tint = MirageColors.TextPrimary)
    }
}

/** 显示列表项右侧的进入图标。 */
@Composable
private fun CreationChevron() {
    Icon(painterResource(R.drawable.icon_right_arrow), null, Modifier.size(14.dp), tint = MirageColors.TextSecondary)
}

/** 选出要复制的卡，不修改原卡。 */
@Composable
private fun CopyCardPicker(cards: List<StoredCard>, error: Int?, onBack: () -> Unit, onChoose: (StoredCard) -> Unit) {
    Column(Modifier.fillMaxSize().background(MirageColors.Background).navigationBarsPadding()) {
        CreationHeader(R.string.card_create_copy, onBack)
        LazyColumn(contentPadding = PaddingValues(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item { Text(stringResource(R.string.card_create_copy_detail), Modifier.padding(bottom = 6.dp), color = MirageColors.TextSecondary, style = MaterialTheme.typography.bodyMedium) }
            if (error != null) item { Text(stringResource(error), color = MirageColors.Error) }
            if (cards.isEmpty()) item {
                Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = MirageColors.Surface) {
                    Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        CreationGlyph(R.drawable.icon_copy, 48.dp)
                        Text(stringResource(R.string.card_create_copy_empty), color = MirageColors.TextSecondary, textAlign = TextAlign.Center)
                    }
                }
            }
            items(cards, key = { it.id }) { card ->
                Surface(onClick = { onChoose(card) }, color = MirageColors.Surface, shape = RoundedCornerShape(18.dp), border = BorderStroke(1.dp, MirageColors.Divider.copy(alpha = 0.65f))) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val avatar = remember(card.rawJson) {
                            (CharacterCardParser.parse(card.rawJson) as? CardParseResult.Success)?.card?.let(CardExtras::avatarOf)
                        }
                        AvatarImage(card.name, avatar, 40.dp)
                        Text(card.name, Modifier.weight(1f), color = MirageColors.TextPrimary, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        CreationChevron()
                    }
                }
            }
        }
    }
}

/** 显示建卡进度、问答气泡与输入框，不显示模型返回的原始 JSON。 */
@Composable
private fun InterviewScreen(
    messages: List<ChatMessage>, draft: CardInterviewDraft, input: String, waiting: Boolean, error: Int?,
    canRetry: Boolean, tokens: Long, unknownUsage: Boolean, draftReady: Boolean, onInput: (String) -> Unit, onSend: () -> Unit,
    onExample: (String) -> Unit, onGenerate: () -> Unit, onRetry: () -> Unit, onStop: () -> Unit,
    onBack: () -> Unit, onClose: () -> Unit,
) {
    val list = rememberLazyListState()
    val empty = messages.isEmpty()
    LaunchedEffect(messages.size, waiting, error) {
        if (!empty) list.scrollToItem(0)
    }
    Column(Modifier.fillMaxSize().background(MirageColors.Background).navigationBarsPadding().imePadding()) {
        CreationHeader(R.string.card_ai_title, onBack, onClose)
        InterviewProgress(draft, empty, messages.any { it.role == ChatRole.Assistant }, draftReady, waiting, onGenerate)
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(), state = list, reverseLayout = !empty,
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (empty) {
                item {
                    Surface(Modifier.fillMaxWidth(), color = MirageColors.Surface, shape = RoundedCornerShape(22.dp), border = BorderStroke(1.dp, MirageColors.Divider.copy(alpha = 0.65f))) {
                        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Top) {
                            CreationGlyph(R.drawable.icon_robot_head, 34.dp, highlighted = true, round = true)
                            Text(stringResource(R.string.card_ai_intro), Modifier.weight(1f), color = MirageColors.TextPrimary, style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp))
                        }
                    }
                }
                item {
                    Text(stringResource(R.string.card_ai_examples_title), Modifier.padding(start = 4.dp, top = 6.dp), color = MirageColors.TextSecondary, style = MaterialTheme.typography.labelMedium)
                }
                items(listOf(R.string.card_ai_example_1, R.string.card_ai_example_2, R.string.card_ai_example_3)) { id ->
                    val sample = stringResource(id)
                    Surface(onClick = { onExample(sample) }, color = MirageColors.Surface, shape = RoundedCornerShape(16.dp), border = BorderStroke(1.dp, MirageColors.Divider.copy(alpha = 0.7f))) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(sample, Modifier.weight(1f), color = MirageColors.TextPrimary, style = MaterialTheme.typography.bodyMedium)
                            CreationChevron()
                        }
                    }
                }
            } else {
                if (waiting) item { InterviewBubble(stringResource(R.string.card_ai_waiting), false) }
                if (error != null) item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(error), Modifier.weight(1f), color = MirageColors.Error, style = MaterialTheme.typography.bodySmall)
                        if (canRetry && !waiting) TextButton(onClick = onRetry) { Text(stringResource(R.string.card_ai_retry)) }
                    }
                }
                items(messages.asReversed()) { message -> InterviewBubble(message.content, message.role == ChatRole.User) }
            }
        }
        interviewUsageLabel(tokens, unknownUsage)?.let { label ->
            Text(label, Modifier.padding(horizontal = 18.dp), color = MirageColors.TextSecondary, style = MaterialTheme.typography.labelSmall)
        }
        Surface(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            shape = RoundedCornerShape(28.dp), color = MirageColors.Surface,
            border = BorderStroke(1.dp, MirageColors.Divider.copy(alpha = 0.7f)),
        ) {
            Row(Modifier.padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                BasicTextField(
                    value = input, onValueChange = onInput, enabled = !waiting, maxLines = 4,
                    modifier = Modifier.weight(1f).padding(vertical = 8.dp),
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MirageColors.TextPrimary),
                    cursorBrush = SolidColor(MirageColors.Accent),
                    decorationBox = { inner ->
                        Box {
                            if (input.isEmpty()) Text(stringResource(R.string.card_ai_hint), color = MirageColors.TextSecondary)
                            inner()
                        }
                    },
                )
                if (waiting) {
                    TextButton(onClick = onStop) { Text(stringResource(R.string.card_ai_stop)) }
                } else {
                    val enabled = input.isNotBlank()
                    IconButton(onClick = onSend, enabled = enabled) {
                        Box(Modifier.size(34.dp).background(if (enabled) MirageColors.Accent else MirageColors.SurfaceVariant, CircleShape), contentAlignment = Alignment.Center) {
                            Icon(painterResource(R.drawable.icon_send_white), stringResource(R.string.card_ai_send), Modifier.size(15.dp), tint = if (enabled) MirageColors.OnAccent else MirageColors.TextSecondary)
                        }
                    }
                }
            }
        }
    }
}

/** 显示已知模型用量，不把服务商漏报的请求算成免费。 */
@Composable
private fun interviewUsageLabel(tokens: Long, unknown: Boolean): String? = when {
    unknown && tokens == 0L -> stringResource(R.string.card_ai_usage_missing)
    unknown -> stringResource(R.string.card_ai_usage_partial, tokens)
    tokens > 0 -> stringResource(R.string.card_ai_usage, tokens)
    else -> null
}

/** 显示已经谈清的内容；生成入口不依赖进度。 */
@Composable
private fun InterviewProgress(
    draft: CardInterviewDraft, empty: Boolean, hasReply: Boolean, draftReady: Boolean, waiting: Boolean, onGenerate: () -> Unit,
) {
    val name = draft.fields[CardField.Name].orEmpty()
    val description = draft.fields[CardField.Description].orEmpty()
    val chips = CardInterviewTopic.entries.map { topic ->
        val label = when (topic) {
            CardInterviewTopic.Character -> R.string.card_ai_topic_character
            CardInterviewTopic.Personality -> R.string.card_ai_personality
            CardInterviewTopic.Player -> R.string.card_ai_topic_player
            CardInterviewTopic.World -> R.string.card_ai_topic_world
            CardInterviewTopic.Opening -> R.string.card_ai_opening
            CardInterviewTopic.NumericState -> R.string.card_ai_topic_numeric_state
        }
        label to draft.plan.isResolved(topic)
    }
    Surface(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 4.dp),
        color = MirageColors.Surface, shape = RoundedCornerShape(22.dp),
        border = BorderStroke(1.dp, MirageColors.Divider.copy(alpha = 0.65f)),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (name.isEmpty()) {
                    CreationGlyph(R.drawable.icon_robot_head, 34.dp, highlighted = true, round = true)
                } else {
                    AvatarImage(name, null, 34.dp)
                }
                Text(name.ifBlank { stringResource(if (empty) R.string.card_ai_empty_title else R.string.card_ai_draft_title) }, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MirageColors.TextPrimary, overflow = TextOverflow.Ellipsis, maxLines = 2)
                if (draftReady) {
                    Text(stringResource(R.string.card_ai_draft_ready), color = MirageColors.TextSecondary, style = MaterialTheme.typography.labelSmall)
                } else if (!empty) {
                    Text(stringResource(R.string.card_ai_progress, chips.count { it.second }, chips.size), color = MirageColors.TextSecondary, style = MaterialTheme.typography.labelSmall)
                }
            }
            if (!draftReady) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                chips.forEach { (label, filled) ->
                    Surface(
                        shape = CircleShape, color = if (filled) MirageColors.TextPrimary else MirageColors.SurfaceVariant,
                        border = if (filled) null else BorderStroke(1.dp, MirageColors.Divider.copy(alpha = 0.6f)),
                    ) {
                        Text(stringResource(label), Modifier.padding(horizontal = 10.dp, vertical = 4.dp), color = if (filled) MirageColors.Background else MirageColors.TextSecondary, style = MaterialTheme.typography.labelSmall, maxLines = 1)
                    }
                }
            }
            if (description.isNotEmpty()) Text(description, color = MirageColors.TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            if (hasReply) Button(
                onClick = onGenerate, enabled = !waiting, modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = MirageColors.TextPrimary, contentColor = MirageColors.Background),
            ) { Text(stringResource(R.string.card_ai_generate)) }

        }
    }
}

/** 显示一条建卡问答。 */
@Composable
private fun InterviewBubble(text: String, fromUser: Boolean) {
    Row(
        Modifier.fillMaxWidth(), horizontalArrangement = if (fromUser) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Top,
    ) {
        if (!fromUser) {
            CreationGlyph(R.drawable.icon_robot_head, 28.dp, round = true)
            Spacer(Modifier.width(8.dp))
        }
        Surface(
            Modifier.widthIn(max = 296.dp).padding(start = if (fromUser) 30.dp else 0.dp, end = if (fromUser) 0.dp else 12.dp),
            color = if (fromUser) MirageColors.Accent else MirageColors.Surface,
            shape = RoundedCornerShape(topStart = if (fromUser) 19.dp else 5.dp, topEnd = 19.dp, bottomStart = 19.dp, bottomEnd = if (fromUser) 5.dp else 19.dp),
            border = if (fromUser) null else BorderStroke(1.dp, MirageColors.Divider.copy(alpha = 0.55f)),
        ) {
            val displayed = remember(text, fromUser) {
                if (fromUser) AnnotatedString(text) else formatInterviewReply(text)
            }
            Text(displayed, Modifier.padding(horizontal = 14.dp, vertical = 10.dp), color = if (fromUser) MirageColors.OnAccent else MirageColors.TextPrimary, style = MaterialTheme.typography.bodyMedium.copy(lineHeight = 22.sp))
        }
    }
}

/** 显示建卡选项的粗体标签，不把 Markdown 星号露给用户。 */
private fun formatInterviewReply(text: String): AnnotatedString = buildAnnotatedString {
    var tail = 0
    for (match in interviewBold.findAll(text)) {
        append(text.substring(tail, match.range.first))
        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(match.groupValues[1]) }
        tail = match.range.last + 1
    }
    append(text.substring(tail))
}

private val interviewBold = Regex("\\*\\*([^*\n]+)\\*\\*")
