package com.mirage.android.page.character

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.mirage.android.R
import com.mirage.android.data.ImageStore
import com.mirage.android.ui.theme.MirageColors
import com.mirage.engine.card.CardEditor
import com.mirage.engine.card.CardField
import com.mirage.engine.card.CardStateEditor
import com.mirage.engine.card.CharacterCard
import com.mirage.engine.state.HudOrder
import com.mirage.engine.card.EditableStateField
import com.mirage.engine.state.FieldDisplay
import com.mirage.engine.state.StateValue
import com.mirage.engine.prompt.CardPromptAssembler
import com.mirage.engine.prompt.ExampleDialogueParser

/**
 * 角色卡编辑页。
 *
 * 改的是角色库里这张卡，**正在玩的那一局不受影响** —— 想让它跟上，
 * 得去「本局设置」点一次同步。
 *
 * 页面里直接改，改完点右上角保存一次性提交。不做「一个字段一个弹窗」：
 * 那样改三个字段会产生三个新版本，正在玩的局会被提示同步三次。
 *
 * @param onSave 文字那几栏只会收到**真正改动过**的，没动过的不传；
 *   状态栏字段没动过时传 null。
 * @param onSaveOrder 记下状态栏从上到下的顺序。**它不写进卡**，只存本机 ——
 *   改顺序不该让卡升一版、更不该让所有正在玩的局提示「卡改过了」。
 */
@Composable
fun CardEditScreen(
    card: CharacterCard,
    onSave: (Map<CardField, String>, List<EditableStateField>?) -> Unit,
    onBack: () -> Unit,
    onSaveOrder: (List<String>) -> Unit = {},
    /** 存过的顺序。没排过时是空表。 */
    savedOrder: List<String> = emptyList(),
    /** 当前头像的文件名。没设过时为 null。 */
    avatar: String? = null,
    /**
     * 换头像。传 null 表示去掉。
     *
     * 它**不跟着右上角的保存走**,选完立刻生效 —— 图在选的那一刻已经复制进本机,
     * 不立刻记下来的话,用户直接返回就留下一个没人认领的文件。
     */
    onChangeAvatar: (String?) -> Unit = {},
    onCreateSave: ((Map<CardField, String>, List<EditableStateField>?, List<String>?) -> Unit)? = null,
    saving: Boolean = false,
    saveError: Int? = null,
    creationUsage: String? = null,
) {
    // 卡上原来的内容。拿它和草稿比，才知道哪些是真改过的
    val original = remember(card) {
        CardField.entries.associateWith { CardEditor.read(card, it) }
    }
    // 正在编辑的内容。先整份拷下来，保存时再一次性写回去
    var draft by remember(card) { mutableStateOf(original) }

    // 状态栏字段。没有状态栏的卡这里是 null，那一组会显示「这张卡没有状态栏」
    val creating = onCreateSave != null
    val originalFields = remember(card, creating) { CardStateEditor.read(card) ?: if (creating) emptyList() else null }
    var fieldDraft by remember(card) {
        val byPath = originalFields.orEmpty().associateBy { it.path }
        val order = HudOrder.arrange(
            paths = byPath.keys,
            saved = savedOrder,
        )
        // 按排好的顺序摆卡片。用户的拖动直接改的是这一份的先后
        mutableStateOf(order.mapNotNull { byPath[it] })
    }

    // 状态栏的上下顺序直接体现在字段清单的先后上 —— 只存一份，
    // 两份（顺序表 + 字段表）早晚会打架，改了一边另一边不知道

    // 当前展开的是哪一组。为 null 表示都收着，和设计稿的收起态一致
    var opened by remember { mutableStateOf<EditGroup?>(if (creating) EditGroup.Basic else null) }
    // 改了还没保存时，返回要先问一句
    var askDiscard by remember { mutableStateOf(false) }
    // 正在给第几项挑图标。为 null 表示没在挑
    var pickingIcon by remember { mutableStateOf<Int?>(null) }

    val changed = remember(draft, original) {
        draft.filter { (field, text) -> text != original[field] }
    }
    // 状态栏字段改没改。整份比，因为增删改都算改
    val fieldsChanged = originalFields != null && fieldDraft != originalFields
    // 顺序是单独存的，所以要和「整份清单有没有变」分开判断：
    // 只挪了顺序时，清单内容和原来一样，但它确实该被记下来
    val orderChanged = originalFields != null &&
        fieldDraft.map { it.path } != originalFields.map { it.path }
    val dirty = changed.isNotEmpty() || fieldsChanged || orderChanged

    val context = LocalContext.current
    // 读不出来的图要说一声,不然用户选完发现没变化,会以为是点错了
    var pickFailed by remember { mutableStateOf(false) }
    val avatarPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val saved = ImageStore(context).save(uri, ImageStore.PREFIX_AVATAR, context)
        if (saved == null) pickFailed = true else onChangeAvatar(saved)
    }

    // 改了东西就拦住返回键，不然一个误触就把刚写的几百字弄没了
    val leave = { if (!saving) { if (dirty) askDiscard = true else onBack() } }
    BackHandler(enabled = creating || dirty) { leave() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            // 键盘弹出时整体上移，否则正在打字的那一栏会被盖住
            .imePadding(),
    ) {
        EditTopBar(
            canSave = !saving && (if (creating) !draft[CardField.Name].isNullOrBlank() else dirty),
            onBack = leave,
            onSave = {
                // 键是空的那些直接扔掉：存进去会变成一项没有名字的内容，
                // 状态栏上显示成空白，谁也看不出那是什么
                val fields = fieldDraft.filter { it.path.isNotBlank() }
                if (onCreateSave != null) {
                    onCreateSave(changed, fields.takeIf { fieldsChanged }, fields.map { it.path }.takeIf { orderChanged || fieldsChanged })
                    return@EditTopBar
                }
                onSave(changed, fields.takeIf { fieldsChanged })
                // 顺序单独存。注意这里传的是**去掉了空键之后**的顺序 ——
                // 还没填名字的新项不该被记住
                if (orderChanged || fieldsChanged) {
                    onSaveOrder(fieldDraft.filter { it.path.isNotBlank() }.map { it.path })
                }
                onBack()
            },
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 14.dp),
        ) {
            if (saveError != null) {
                Text(stringResource(saveError), color = MirageColors.Error, modifier = Modifier.padding(12.dp))
            }
            if (creationUsage != null) {
                Text(creationUsage, color = MirageColors.TextSecondary, modifier = Modifier.padding(12.dp))
            }
            // 头像卡。名字取草稿里的，改名时这里跟着变，能立刻看出改的是哪张
            AvatarCard(
                name = draft[CardField.Name].orEmpty(),
                avatar = avatar,
                onPick = { avatarPicker.launch("image/*") },
                onRemove = { onChangeAvatar(null) },
                editable = !creating,
            )

            EditGroup.entries.forEach { group ->
                GroupCard(
                    title = stringResource(group.titleRes),
                    // 副标题用草稿算：删掉一项之后，收起来那行字要跟着变
                    subtitle = subtitleOf(group, draft, fieldDraft.map { it.path }),
                    expanded = opened == group,
                    // 同时只展开一组：六组全展开的话，想找某一项得划很久
                    onToggle = { opened = if (opened == group) null else group },
                ) {
                    if (group == EditGroup.State) {
                        StateFieldSection(
                            fields = fieldDraft,
                            // 卡里压根没有状态栏时不给编辑：从零造一个要先决定
                            // 建在哪一条、怎么标记，是另一件事
                            editable = originalFields != null,
                            onChange = { fieldDraft = it },
                            onPickIcon = { pickingIcon = it },
                        )
                    } else {
                        group.fields.forEach { field ->
                            LabeledInput(
                                label = stringResource(labelResOf(field)),
                                hint = stringResource(hintResOf(field)),
                                value = draft[field].orEmpty(),
                                singleLine = field == CardField.Name || field == CardField.Tags || field == CardField.Creator,
                                onValueChange = { draft = draft + (field to it) },
                            )
                        }
                    }
                }
            }

            // 底部留白：最后一组展开时，底部导航会盖住最后几行
            Spacer(Modifier.navigationBarsPadding().height(40.dp))
        }
    }

    pickingIcon?.let { index ->
        fieldDraft.getOrNull(index)?.let { field ->
            IconPickerSheet(
                // 还没填名字时用键的占位说法，副标题总得有个主语
                fieldName = field.path.ifBlank { stringResource(R.string.card_edit_state_new_path) },
                current = field.icon,
                onConfirm = { picked ->
                    fieldDraft = fieldDraft.toMutableList().also {
                        it[index] = field.copy(icon = picked)
                    }
                    pickingIcon = null
                },
                onDismiss = { pickingIcon = null },
            )
        }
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

    if (askDiscard) {
        AlertDialog(
            onDismissRequest = { askDiscard = false },
            title = { Text(stringResource(R.string.card_edit_discard_title)) },
            text = { Text(stringResource(R.string.card_edit_discard_body)) },
            confirmButton = {
                TextButton(onClick = {
                    askDiscard = false
                    onBack()
                }) {
                    Text(stringResource(R.string.card_edit_discard_confirm), color = MirageColors.Error)
                }
            },
            dismissButton = {
                TextButton(onClick = { askDiscard = false }) {
                    Text(stringResource(R.string.card_edit_discard_cancel))
                }
            },
        )
    }
}

/** 编辑页顶栏：返回 + 标题 + 右侧黑色保存键。 */
@Composable
private fun EditTopBar(canSave: Boolean, onBack: () -> Unit, onSave: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            painter = painterResource(R.drawable.icon_left_arrow),
            contentDescription = stringResource(R.string.chat_back),
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .size(28.dp)
                .clickable(onClick = onBack)
                .padding(5.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.card_edit_title),
            style = MaterialTheme.typography.titleLarge,
            color = MirageColors.TextPrimary,
            modifier = Modifier.weight(1f),
        )

        // 没改东西时保存键是灰的：亮着却点了没反应，会让人以为保存失败了
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = if (canSave) MirageColors.TextPrimary else MirageColors.SurfaceVariant,
            modifier = Modifier.then(
                if (canSave) Modifier.clickable(onClick = onSave) else Modifier,
            ),
        ) {
            Text(
                text = stringResource(R.string.card_edit_save),
                style = MaterialTheme.typography.bodyMedium,
                // 底色是正文色，所以字要用页面底色 —— 两边一起翻，
                // 深色主题下就成了浅底深字。写死白字的话，深色下是浅底白字，看不见
                color = if (canSave) MirageColors.Background else MirageColors.TextTertiary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 9.dp),
            )
        }
    }
}

/**
 * 头像卡：圆形头像 + 名字 + 更换入口。
 *
 * 头像是**选完立刻生效**的，不跟着右上角那个保存走。
 * 因为选图的当下已经把图复制进本机了,不立刻记下来的话,用户要是直接返回,
 * 那张图就成了没人认领的垃圾文件。
 */
@Composable
private fun AvatarCard(
    name: String,
    avatar: String?,
    onPick: () -> Unit,
    onRemove: () -> Unit,
    editable: Boolean,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MirageColors.Surface,
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp),
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AvatarImage(name = name, fileName = avatar, size = 52.dp)

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MirageColors.TextPrimary,
                )
                Text(
                    // 说清楚改了之后影响谁：正在玩的那一局不会自己变
                    text = stringResource(R.string.card_edit_avatar_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MirageColors.TextSecondary,
                )
            }

            // 设过头像才给「去掉」—— 没有头像时摆一个去掉键没有意义
            if (editable && avatar != null) {
                Text(
                    text = stringResource(R.string.card_edit_avatar_remove),
                    style = MaterialTheme.typography.bodySmall,
                    color = MirageColors.TextSecondary,
                    modifier = Modifier.clickable(onClick = onRemove).padding(6.dp),
                )
            }
            if (editable) Text(
                text = stringResource(R.string.card_edit_avatar_change),
                style = MaterialTheme.typography.bodySmall,
                color = MirageColors.TextSecondary,
                modifier = Modifier.clickable(onClick = onPick).padding(6.dp),
            )
        }
    }
}

/**
 * 圆形头像。设过图就画图,没设过画一个渐变底加名字首字。
 *
 * 退回首字而不是画一个通用剪影:首字至少能区分不同的角色,
 * 而一排一模一样的剪影谁也认不出谁。
 */
@Composable
internal fun AvatarImage(name: String, fileName: String?, size: Dp) {
    val context = LocalContext.current
    val bitmap = remember(fileName, context) {
        ImageStore(context).resolve(fileName)?.let { file ->
            runCatching { BitmapFactory.decodeFile(file.path)?.asImageBitmap() }.getOrNull()
        }
    }

    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = null,
            // 按短边裁切填满圆形:图片比例五花八门,不裁的话会被拉变形
            contentScale = ContentScale.Crop,
            modifier = Modifier.size(size).clip(CircleShape),
        )
        return
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(size)
            .background(
                brush = Brush.verticalGradient(
                    listOf(MirageColors.TextSecondary, MirageColors.TextTertiary),
                ),
                shape = CircleShape,
            ),
    ) {
        Text(
            text = name.take(1),
            style = MaterialTheme.typography.titleLarge,
            color = MirageColors.OnAccent,
        )
    }
}

/** 可折叠的一组：标题 + 灰色副标题 + 右侧箭头，展开后在下面放内容。 */
@Composable
private fun GroupCard(
    title: String,
    subtitle: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MirageColors.Surface,
        modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onToggle)
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = MirageColors.TextPrimary,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MirageColors.TextSecondary,
                    )
                }
                Image(
                    // 收起时朝下、展开后朝上，和状态栏那个收展用的是同一对图标
                    painter = painterResource(
                        if (expanded) R.drawable.icon_fold_arrow_gray else R.drawable.icon_expand_arrow,
                    ),
                    contentDescription = stringResource(
                        if (expanded) R.string.card_edit_collapse else R.string.card_edit_expand,
                    ),
                    contentScale = ContentScale.Fit,
                    // 外框大一圈加内边距：图标自身不带留白，按尺寸直接贴会被切掉
                    modifier = Modifier.size(22.dp).padding(4.dp),
                )
            }

            if (expanded) {
                Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                    content()
                }
            }
        }
    }
}

/** 一栏可编辑内容：小标题 + 一句说明 + 灰底输入框。 */
@Composable
private fun LabeledInput(
    label: String,
    hint: String,
    value: String,
    singleLine: Boolean,
    onValueChange: (String) -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MirageColors.TextPrimary,
            fontWeight = FontWeight.Medium,
        )
        // 每栏都写清楚「这里该写什么」—— 新手建卡最常卡在不知道填什么
        Text(
            text = hint,
            style = MaterialTheme.typography.bodySmall,
            color = MirageColors.TextSecondary,
            modifier = Modifier.padding(top = 2.dp, bottom = 6.dp),
        )

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = MirageColors.SurfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Box(modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp)) {
                if (value.isEmpty()) {
                    Text(
                        text = stringResource(R.string.card_edit_empty_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MirageColors.TextTertiary,
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = singleLine,
                    textStyle = MaterialTheme.typography.bodyMedium
                        .copy(color = MirageColors.TextPrimary),
                    cursorBrush = SolidColor(MirageColors.Accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // 字数放在右下角。长字段（设定、对话示例）直接影响每轮开销，
        // 写的时候能看见数字，心里有谱
        if (!singleLine) {
            Text(
                text = stringResource(R.string.card_field_chars, value.length),
                style = MaterialTheme.typography.labelSmall,
                color = MirageColors.TextTertiary,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
            )
        }
    }
}

/**
 * 状态栏字段这一组的内容：一张张字段卡片 + 底下一个「添加字段」。
 *
 * @param editable 卡里有没有状态栏。没有的话只说一句，不给加 ——
 *   从零造一个状态栏要先决定建在哪一条、怎么标记，是另一件事。
 */
@Composable
private fun StateFieldSection(
    fields: List<EditableStateField>,
    editable: Boolean,
    onChange: (List<EditableStateField>) -> Unit,
    onPickIcon: (Int) -> Unit,
) {
    if (!editable) {
        Text(
            text = stringResource(R.string.card_edit_group_state_none),
            style = MaterialTheme.typography.bodyMedium,
            color = MirageColors.TextSecondary,
        )
        return
    }

    // 改字段会影响谁，要在动手之前就说清楚
    Text(
        text = stringResource(R.string.card_edit_state_affects),
        style = MaterialTheme.typography.labelSmall,
        color = MirageColors.TextSecondary,
        modifier = Modifier.padding(bottom = 4.dp),
    )
    // 顺序和内容是两回事：顺序只存本机，不会让卡升版本
    Text(
        text = stringResource(R.string.card_edit_state_order_hint),
        style = MaterialTheme.typography.labelSmall,
        color = MirageColors.TextSecondary,
        modifier = Modifier.padding(bottom = 10.dp),
    )

    fields.forEachIndexed { index, field ->
        StateFieldCard(
            field = field,
            // 和前面某一项重名了就当场说：两项同名时，保存会只留下一项
            duplicate = field.path.isNotBlank() &&
                fields.take(index).any { it.path == field.path },
            onChange = { updated ->
                onChange(fields.toMutableList().also { it[index] = updated })
            },
            onDelete = {
                onChange(fields.toMutableList().also { it.removeAt(index) })
            },
            onPickIcon = { onPickIcon(index) },
            // 到头那一端不给按钮
            onMoveUp = if (index == 0) {
                null
            } else {
                { onChange(fields.toMutableList().also { it.add(index - 1, it.removeAt(index)) }) }
            },
            onMoveDown = if (index == fields.lastIndex) {
                null
            } else {
                { onChange(fields.toMutableList().also { it.add(index + 1, it.removeAt(index)) }) }
            },
        )
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MirageColors.SurfaceVariant,
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                // 新的一项先给个空键和 0，让用户自己填 ——
                // 替他猜一个名字，他还得先把猜的删掉
                onChange(
                    fields + EditableStateField(
                        path = "",
                        initial = StateValue.IntValue(0),
                        display = FieldDisplay.Number,
                    ),
                )
            },
    ) {
        Text(
            text = stringResource(R.string.card_edit_state_add),
            style = MaterialTheme.typography.bodyMedium,
            color = MirageColors.TextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = 13.dp),
        )
    }
}

/** 编辑页上的分组，顺序就是页面上从上到下的顺序。 */
private enum class EditGroup(val titleRes: Int, val fields: List<CardField>) {
    Basic(
        R.string.card_edit_group_basic,
        listOf(CardField.Name, CardField.Description, CardField.Tags, CardField.Creator),
    ),

    /** 状态栏字段。不走 [fields]，内容单独渲染。 */
    State(R.string.card_edit_group_state, emptyList()),

    Persona(R.string.card_edit_group_persona, listOf(CardField.Personality)),
    Scene(R.string.card_edit_group_scene, listOf(CardField.Scenario, CardField.FirstMessage)),
    Examples(R.string.card_edit_group_examples, listOf(CardField.MessageExample)),
    Advanced(
        R.string.card_edit_group_advanced,
        listOf(CardField.SystemPrompt, CardField.PostHistoryInstructions, CardField.CreatorNotes),
    ),
}

/**
 * 每组标题底下那行灰字。
 *
 * 有两组是现算的：状态栏那组报前两项的名字，示例对话那组报有几段 ——
 * 收起来的时候，这一行是唯一能看出「里面有没有东西」的线索。
 */
@Composable
private fun subtitleOf(
    group: EditGroup,
    draft: Map<CardField, String>,
    statePaths: List<String>,
): String = when (group) {
    EditGroup.Basic -> stringResource(R.string.card_edit_group_basic_sub)

    EditGroup.State -> if (statePaths.isEmpty()) {
        stringResource(R.string.card_edit_group_state_none)
    } else {
        val separator = stringResource(R.string.value_list_separator)
        val builder = StringBuilder()
        for ((index, path) in statePaths.take(2).withIndex()) {
            if (index > 0) builder.append(separator)
            builder.append(path.substringAfterLast('/'))
        }
        builder.toString()
    }

    EditGroup.Persona -> stringResource(R.string.card_edit_group_persona_sub)
    EditGroup.Scene -> stringResource(R.string.card_edit_group_scene_sub)

    EditGroup.Examples -> {
        val count = exampleCount(
            text = draft[CardField.MessageExample].orEmpty(),
            charName = draft[CardField.Name].orEmpty(),
        )
        if (count == 0) {
            stringResource(R.string.card_edit_group_examples_none)
        } else {
            stringResource(R.string.card_edit_group_examples_sub, count)
        }
    }

    EditGroup.Advanced -> stringResource(R.string.card_edit_group_advanced_sub)
}

/**
 * 对话示例里有几段。
 *
 * 用真正发给模型时的那套拆分，而不是自己数分隔符 —— 拆不出说话人的段落
 * 根本不会被当成示范发出去，把它算进来等于报一个用户看不到效果的数字。
 */
private fun exampleCount(text: String, charName: String): Int =
    ExampleDialogueParser.parse(text, CardPromptAssembler.DEFAULT_USER_NAME, charName).size

private fun labelResOf(field: CardField): Int = when (field) {
    CardField.Name -> R.string.card_label_name
    CardField.Description -> R.string.card_label_description
    CardField.Tags -> R.string.card_label_tags
    CardField.Creator -> R.string.card_label_creator
    CardField.Personality -> R.string.card_label_personality
    CardField.Scenario -> R.string.card_label_scenario
    CardField.FirstMessage -> R.string.card_label_first_mes
    CardField.MessageExample -> R.string.card_label_mes_example
    CardField.SystemPrompt -> R.string.card_label_system_prompt
    CardField.PostHistoryInstructions -> R.string.card_label_post_history
    CardField.CreatorNotes -> R.string.card_label_creator_notes
}

private fun hintResOf(field: CardField): Int = when (field) {
    CardField.Name -> R.string.card_hint_name
    CardField.Description -> R.string.card_hint_description
    CardField.Tags -> R.string.card_hint_tags
    CardField.Creator -> R.string.card_hint_creator
    CardField.Personality -> R.string.card_hint_personality
    CardField.Scenario -> R.string.card_hint_scenario
    CardField.FirstMessage -> R.string.card_hint_first_mes
    CardField.MessageExample -> R.string.card_hint_mes_example
    CardField.SystemPrompt -> R.string.card_hint_system_prompt
    CardField.PostHistoryInstructions -> R.string.card_hint_post_history
    CardField.CreatorNotes -> R.string.card_hint_creator_notes
}
