package com.mirage.android.page.story

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.mirage.android.R
import com.mirage.android.ui.GlassCard
import com.mirage.android.ui.theme.MirageColors
import com.mirage.engine.store.SessionSummary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 故事页：我的全部存档。
 *
 * 点某一局才进聊天页。这样「我能玩哪些」和「我正在玩什么」是分开的两层。
 *
 * 顶部是一个搜索栏，先按标题和角色名过滤。存档一多，光靠滚动找很费劲。
 *
 * @param onOpenSession 点某一局。上层负责切到聊天页
 * @param onNewStory 点右上角加号。上层负责跳去角色库挑卡
 */
@Composable
fun StoryScreen(
    viewModel: StoryViewModel,
    currentSessionId: Long?,
    onOpenSession: (Long) -> Unit,
    onDeleteSession: (Long) -> Unit,
    onNewStory: () -> Unit,
) {
    val sessions by viewModel.sessions.collectAsState()

    var pendingDelete by remember { mutableStateOf<SessionSummary?>(null) }
    var query by remember { mutableStateOf("") }

    // 按标题和角色名过滤。空查询就当没过滤
    val keyword = query.trim()
    val visible = if (keyword.isEmpty()) {
        sessions
    } else {
        // 存档标题开局时就是卡名，所以搜标题等于同时搜角色名
        sessions.filter { it.title.contains(keyword, ignoreCase = true) }
    }

    val recent = visible.firstOrNull()
    val others = visible.drop(1)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.story_title),
                style = MaterialTheme.typography.titleLarge,
                color = MirageColors.TextPrimary,
            )
            Image(
                painter = painterResource(R.drawable.icon_small_add_grey),
                contentDescription = stringResource(R.string.story_new),
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .size(28.dp)
                    .clickable(onClick = onNewStory)
                    .padding(6.dp),
            )
        }

        SearchBar(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.padding(horizontal = 14.dp),
        )

        Spacer(Modifier.height(14.dp))

        when {
            sessions.isEmpty() -> EmptyStories()
            // 有存档但一条都没搜到 —— 这和「一个存档都没有」是两回事，
            // 提示混用的话用户会以为自己的存档没了
            visible.isEmpty() -> NoMatch()
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, bottom = 80.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                recent?.let { session ->
                    item(key = "recent") {
                        SectionLabel(stringResource(R.string.story_recent))
                        RecentCard(
                            session = session,
                            onOpen = { onOpenSession(session.id) },
                            onLongPressDelete = { pendingDelete = session },
                        )
                    }
                }

                if (others.isNotEmpty()) {
                    item(key = "all-header") {
                        SectionLabel(stringResource(R.string.story_all))
                    }
                    items(others, key = { it.id }) { session ->
                        SessionRow(
                            session = session,
                            current = session.id == currentSessionId,
                            onOpen = { onOpenSession(session.id) },
                            onLongPressDelete = { pendingDelete = session },
                        )
                    }
                }
            }
        }
    }

    pendingDelete?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringResource(R.string.session_delete_title)) },
            text = { Text(stringResource(R.string.session_delete_body, target.title)) },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteSession(target.id)
                    pendingDelete = null
                }) {
                    Text(stringResource(R.string.session_delete_confirm), color = MirageColors.Error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) {
                    Text(stringResource(R.string.card_cancel))
                }
            },
        )
    }
}

/** 搜索栏：圆角白底 + 放大镜 + 占位提示。 */
@Composable
private fun SearchBar(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = CircleShape,
        color = MirageColors.Surface,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Image(
                painter = painterResource(R.drawable.icon_search),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(18.dp),
            )
            Spacer(Modifier.width(10.dp))
            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                if (value.isEmpty()) {
                    Text(
                        text = stringResource(R.string.story_search_hint),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MirageColors.TextTertiary,
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MirageColors.TextPrimary),
                    cursorBrush = SolidColor(MirageColors.Accent),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

/** 小标题：「最近阅读」「全部故事」。 */
@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MirageColors.TextPrimary,
        modifier = Modifier.padding(start = 2.dp, top = 4.dp, bottom = 6.dp),
    )
}

/**
 * 最近玩的那一局，做成大卡片。
 *
 * 上半是封面位：没有立绘，用一层灰渐变垫着，卡名和进度直接叠在上面 ——
 * 白字压在灰底上比压在浅色上清楚得多，也不依赖有没有图。
 */
@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun RecentCard(session: SessionSummary, onOpen: () -> Unit, onLongPressDelete: () -> Unit) {
    GlassCard(
        corner = 16.dp,
        modifier = Modifier.combinedClickable(
            onClick = onOpen,
            onLongClick = onLongPressDelete,
            onLongClickLabel = stringResource(R.string.session_delete),
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(126.dp)
                .background(
                    // 上深下浅的灰，模拟一张没有图的封面
                    Brush.verticalGradient(listOf(Color(0xFF9A9A9A), Color(0xFFBDBDBD))),
                ),
            contentAlignment = Alignment.BottomStart,
        ) {
            Column(modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp)) {
                Text(
                    text = session.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = sessionMeta(session),
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(0xE6FFFFFF),
                    maxLines = 1,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = session.preview.orEmpty(),
                style = MaterialTheme.typography.bodyMedium,
                color = MirageColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(10.dp))
            Surface(
                shape = CircleShape,
                // 用正文色当底、页面色当字：浅色主题下是黑底白字（和整体拉开对比），
                // 深色主题下自动变成浅底深字。写死黑底的话，深色下就成了黑底黑字
                color = MirageColors.TextPrimary,
                modifier = Modifier.clickable(onClick = onOpen),
            ) {
                Text(
                    text = stringResource(R.string.story_continue),
                    style = MaterialTheme.typography.labelLarge,
                    // 跟着上面那个底色走，两边一起翻
                    color = MirageColors.Background,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
    }
}

/** 全部故事里的一行。 */
@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun SessionRow(
    session: SessionSummary,
    current: Boolean,
    onOpen: () -> Unit,
    onLongPressDelete: () -> Unit,
) {
    GlassCard(
        corner = 14.dp,
        modifier = Modifier.combinedClickable(
            onClick = onOpen,
            onLongClick = onLongPressDelete,
            onLongClickLabel = stringResource(R.string.session_delete),
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 缩略图位：用首字顶着，和角色页、最近阅读卡的处理一致
            Surface(
                shape = RoundedCornerShape(9.dp),
                color = MirageColors.SurfaceVariant,
                modifier = Modifier.size(52.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = session.title.take(1),
                        style = MaterialTheme.typography.titleMedium,
                        color = MirageColors.TextTertiary,
                    )
                }
            }

            Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
                Text(
                    text = session.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MirageColors.TextPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = sessionMeta(session),
                    style = MaterialTheme.typography.bodySmall,
                    color = MirageColors.TextSecondary,
                    maxLines = 1,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }

            if (current) {
                Text(
                    text = stringResource(R.string.story_current_tag),
                    style = MaterialTheme.typography.labelSmall,
                    color = MirageColors.Accent,
                    modifier = Modifier.padding(end = 6.dp),
                )
            }

            Image(
                painter = painterResource(R.drawable.icon_right_arrow_gray),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(14.dp).clickable(onClick = onLongPressDelete),
            )
        }
    }
}

/** 一行副标题：「条数 · 时间」。 */
private fun sessionMeta(session: SessionSummary): String =
    "${session.messageCount} 条 · " + formatTime(session.updatedAt)

/** 一个存档都没有的时候。 */
@Composable
private fun EmptyStories() {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.story_empty),
            style = MaterialTheme.typography.bodyLarge,
            color = MirageColors.TextSecondary,
        )
        Text(
            text = stringResource(R.string.story_empty_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MirageColors.TextTertiary,
            modifier = Modifier.padding(top = 6.dp),
        )
    }
}

/** 有存档、但搜索词一条都没匹配上。 */
@Composable
private fun NoMatch() {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = stringResource(R.string.story_no_match),
            style = MaterialTheme.typography.bodyLarge,
            color = MirageColors.TextSecondary,
        )
    }
}

/** 时间戳转成「月-日 时:分」。列表只需要看个大概。 */
private fun formatTime(timestamp: Long): String =
    SimpleDateFormat("MM-dd HH:mm", Locale.getDefault()).format(Date(timestamp))
