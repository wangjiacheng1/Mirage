package com.mirage.android.page.character

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mirage.android.R
import com.mirage.android.ui.GlassCard
import com.mirage.android.ui.theme.MirageColors
import com.mirage.engine.card.CardParseFailure
import com.mirage.engine.card.CardParseResult
import com.mirage.engine.card.CharacterCardParser
import com.mirage.engine.prompt.StoryResourceBinding
import com.mirage.engine.store.StoredCard

/**
 * 去编辑这张卡，读不出来就走 [onUnreadable]。
 *
 * 先试着读一遍再跳转：编辑页拿到的是解析好的卡，没法在那里再提示「这张读不了」。
 */
private fun openCard(
    card: StoredCard,
    onEdit: (StoredCard) -> Unit,
    onUnreadable: () -> Unit,
) {
    if (CharacterCardParser.parse(card.rawJson) is CardParseResult.Success) {
        onEdit(card)
    } else {
        onUnreadable()
    }
}

/**
 * 角色页：卡库的网格。
 *
 * 一张卡可以开好几局，所以卡和存档是分开的两份东西 ——
 * 这一页管「我有哪些角色」，设置页的存档列表管「我玩过哪几局」。
 *
 * 点一张卡就用它开一局新的，旧的那一局留在存档里，不会丢。
 */
@Composable
fun CharacterScreen(
    viewModel: CharacterViewModel,
    storyResourcesViewModel: StoryResourcesViewModel,
    currentCardName: String?,
    onStartCard: (Long, () -> Unit, (CardParseFailure) -> Unit) -> Unit,
    onImportCard: (String) -> Unit,
    /** 去编辑这张卡。读不出来的卡不会走到这里。 */
    onEditCard: (StoredCard) -> Unit,
    onCreateCard: () -> Unit,
    /** 新存档创建完成后，进入独立的全屏聊天页。 */
    onStartChat: () -> Unit,
) {
    val cards by viewModel.cards.collectAsState()
    val cardImportFailure by viewModel.cardImportFailure.collectAsState()
    val resourceLibrary by storyResourcesViewModel.library.collectAsState()
    val context = LocalContext.current

    // 读不出来的那张。为 null 表示没有这回事
    var unreadable by remember { mutableStateOf<StoredCard?>(null) }
    // 正在确认「用它开一局」的是哪一张
    var starting by remember { mutableStateOf<StoredCard?>(null) }
    // 正在确认删除的是哪一张
    var deleting by remember { mutableStateOf<StoredCard?>(null) }
    var readFailed by remember { mutableStateOf(false) }
    var showAddMenu by remember { mutableStateOf(false) }
    var showResources by remember { mutableStateOf(false) }
    var bindingCard by remember { mutableStateOf<StoredCard?>(null) }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        val text = runCatching {
            context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
        }.getOrNull()
        // 读文件失败（权限、文件被移走）和「内容不是角色卡」是两回事，分开提示 ——
        // 混在一起用户会对着一张好卡反复怀疑卡有问题
        if (text == null) readFailed = true else viewModel.importCard(text, onValid = onImportCard)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.character_library_title),
                style = MaterialTheme.typography.titleLarge,
                color = MirageColors.TextPrimary,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { showResources = true }) {
                    Text(stringResource(R.string.story_resource_library))
                }
                Box {
                    Image(
                        painter = painterResource(R.drawable.icon_small_add_grey),
                        contentDescription = stringResource(R.string.card_create_menu),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.size(28.dp).clickable { showAddMenu = true }.padding(6.dp),
                    )
                    DropdownMenu(expanded = showAddMenu, onDismissRequest = { showAddMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.card_import), color = MirageColors.TextPrimary, style = MaterialTheme.typography.bodyMedium) },
                            leadingIcon = { Icon(painterResource(R.drawable.icon_copy), null, Modifier.size(38.dp), tint = MirageColors.TextSecondary) },
                            onClick = {
                                showAddMenu = false
                                picker.launch(arrayOf("application/json", "text/*", "*/*"))
                            },
                        )
                        HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = MirageColors.Divider.copy(alpha = 0.7f))
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.card_create_menu_new), color = MirageColors.TextPrimary, style = MaterialTheme.typography.bodyMedium) },
                            leadingIcon = { Icon(painterResource(R.drawable.icon_pen), null, Modifier.size(38.dp), tint = MirageColors.TextSecondary) },
                            onClick = {
                                showAddMenu = false
                                onCreateCard()
                            },
                        )
                    }
                }
            }
        }

        if (cards.isEmpty()) {
            EmptyLibrary()
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(cards, key = { it.id }) { card ->
                    CardTile(
                        card = card,
                        // 当前正在玩的那张要标出来，否则一屏卡片分不清在哪一局
                        current = card.name == currentCardName,
                        onClick = { starting = card },
                        onLongClick = { openCard(card, onEditCard) { unreadable = card } },
                    )
                }
                // 最后一行会被底部导航盖住，垫一块空的出来
                item { Box(modifier = Modifier.navigationBarsPadding().padding(bottom = 60.dp)) {} }
                item { Box(modifier = Modifier.navigationBarsPadding().padding(bottom = 60.dp)) {} }
            }
        }
    }

    // 开新局是破坏性的（当前这一局会被换掉），所以要确认一次
    starting?.let { card ->
        val preview = remember(card.rawJson) {
            (CharacterCardParser.parse(card.rawJson) as? CardParseResult.Success)?.card
        }
        AlertDialog(
            onDismissRequest = { starting = null },
            title = { Text(card.name) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    preview?.creator?.takeIf { it.isNotBlank() }?.let { creator ->
                        Text(stringResource(R.string.card_preview_creator, creator))
                    }
                    preview?.creatorNotes?.takeIf { it.isNotBlank() }?.let { notes ->
                        Text(
                            text = stringResource(R.string.card_preview_play_notes),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            text = notes,
                            modifier = Modifier.heightIn(max = 120.dp).verticalScroll(rememberScrollState()),
                        )
                    }
                    Text(stringResource(R.string.card_start_confirm))
                    val selected = resourceLibrary.snapshotFor(card.id)
                    val preset = selected.preset?.name ?: stringResource(R.string.story_resource_inherit)
                    Text(stringResource(R.string.story_resource_selected, selected.books.size, preset))
                    TextButton(onClick = { bindingCard = card; starting = null }) {
                        Text(stringResource(R.string.story_resource_binding))
                    }
                }
            },
            confirmButton = {
                Row {
                    TextButton(onClick = {
                        starting = null
                        openCard(card, onEditCard) { unreadable = card }
                    }) {
                        Text(stringResource(R.string.card_edit_open))
                    }
                    TextButton(onClick = {
                        onStartCard(card.id, onStartChat, viewModel::reportCardImportFailure)
                        starting = null
                    }) {
                        Text(stringResource(R.string.card_start))
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { deleting = card; starting = null }) {
                    Text(stringResource(R.string.card_delete), color = MirageColors.Error)
                }
            },
        )
    }

    if (showResources) {
        StoryResourceLibraryDialog(resourceLibrary, storyResourcesViewModel, onClose = { showResources = false })
    }
    bindingCard?.let { card ->
        StoryResourceBindingDialog(
            library = resourceLibrary,
            binding = resourceLibrary.bindings[card.id] ?: StoryResourceBinding(),
            onClose = { bindingCard = null; starting = card },
            onSave = { binding ->
                storyResourcesViewModel.bindStoryResources(card.id, binding)
                bindingCard = null
                starting = card
            },
        )
    }

    deleting?.let { card ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text(card.name) },
            // 必须说清「存档不受影响」，否则没人敢删
            text = { Text(stringResource(R.string.card_delete_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.deleteCardFromLibrary(card.id)
                    deleting = null
                }) {
                    Text(stringResource(R.string.card_delete), color = MirageColors.Error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) {
                    Text(stringResource(R.string.card_cancel))
                }
            },
        )
    }

    // 读不出来的卡（文件坏了）不给进编辑页，先说清楚是什么问题
    unreadable?.let { card ->
        AlertDialog(
            onDismissRequest = { unreadable = null },
            title = { Text(card.name) },
            text = { Text(stringResource(R.string.card_error_not_card)) },
            confirmButton = {
                TextButton(onClick = { unreadable = null }) {
                    Text(stringResource(R.string.card_dialog_ok))
                }
            },
        )
    }

    if (readFailed) {
        AlertDialog(
            onDismissRequest = { readFailed = false },
            text = { Text(stringResource(R.string.card_error_unreadable)) },
            confirmButton = {
                TextButton(onClick = { readFailed = false }) {
                    Text(stringResource(R.string.card_dialog_ok))
                }
            },
        )
    }

    cardImportFailure?.let { failure ->
        AlertDialog(
            onDismissRequest = viewModel::dismissCardImportFailure,
            text = { Text(importFailureText(failure)) },
            confirmButton = {
                TextButton(onClick = viewModel::dismissCardImportFailure) {
                    Text(stringResource(R.string.card_dialog_ok))
                }
            },
        )
    }
}

/**
 * 网格里的一张卡。
 *
 * 上面一块是封面位。**现在没有立绘**，用卡名的第一个字垫着 ——
 * 比留一块空白好认，也不用为此去准备一堆占位图。
 */
@Composable
private fun CardTile(
    card: StoredCard,
    current: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    GlassCard(
        corner = 14.dp,
        modifier = Modifier.clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                // 封面定成接近方形。太高的话一屏放不下几张，太扁又不像张卡
                .aspectRatio(1.15f),
            contentAlignment = Alignment.Center,
        ) {
            Surface(
                shape = RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp),
                color = MirageColors.SurfaceVariant,
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = card.name.take(1),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MirageColors.TextTertiary,
                    )
                }
            }
        }

        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)) {
            Text(
                text = card.name,
                style = MaterialTheme.typography.titleSmall,
                color = MirageColors.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(
                    if (current) R.string.card_tile_current else R.string.card_tile_tap_to_start,
                ),
                style = MaterialTheme.typography.labelSmall,
                color = if (current) MirageColors.Accent else MirageColors.TextSecondary,
                maxLines = 1,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

/** 卡库是空的时候显示什么。 */
@Composable
private fun EmptyLibrary() {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.character_empty),
            style = MaterialTheme.typography.bodyLarge,
            color = MirageColors.TextSecondary,
        )
        Text(
            text = stringResource(R.string.character_empty_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MirageColors.TextTertiary,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/** 导入失败的原因。 */
@Composable
private fun importFailureText(failure: CardParseFailure): String = stringResource(
    when (failure) {
        CardParseFailure.MalformedJson -> R.string.card_error_malformed
        CardParseFailure.NotAnObject -> R.string.card_error_not_object
        CardParseFailure.NotACharacterCard -> R.string.card_error_not_card
    },
)
