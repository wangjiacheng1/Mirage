package com.mirage.android.page.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.mirage.android.R
import com.mirage.android.ui.errorText
import com.mirage.android.ui.groupedModels
import com.mirage.android.ui.theme.MirageColors
import com.mirage.engine.llm.ModelInfo

/** 手动刷新入口与打开模型选择器的按钮。 */
@Composable
fun ModelPickerControls(
    state: ModelCatalogUiState,
    providerId: String,
    onRefresh: () -> Unit,
    onSelect: (String) -> Unit,
    onToggleFavorite: (String) -> Unit,
) {
    var picking by remember { mutableStateOf(false) }

    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onRefresh, enabled = !state.loading) {
            Text(
                stringResource(
                    when {
                        state.loading -> R.string.model_catalog_loading
                        state.models.isEmpty() -> R.string.model_catalog_fetch
                        else -> R.string.model_catalog_refresh
                    },
                ),
            )
        }
        if (state.models.isNotEmpty()) {
            TextButton(onClick = { picking = true }) {
                Text(stringResource(R.string.model_catalog_choose, state.models.size))
            }
        }
    }

    state.error?.let { error ->
        Text(
            text = stringResource(R.string.model_catalog_failed, errorText(error)),
            style = MaterialTheme.typography.bodySmall,
            color = MirageColors.Error,
        )
        Text(
            text = stringResource(R.string.model_catalog_manual_fallback),
            style = MaterialTheme.typography.bodySmall,
            color = MirageColors.TextSecondary,
        )
    }

    if (picking) {
        ModelPickerDialog(
            models = state.models,
            favorites = state.favorites,
            providerGroup = providerId,
            onSelect = { model ->
                onSelect(model.id)
                picking = false
            },
            onToggleFavorite = onToggleFavorite,
            onClose = { picking = false },
        )
    }
}

/** 支持搜索、供应商分组和收藏置顶的模型选择器。 */
@Composable
private fun ModelPickerDialog(
    models: List<ModelInfo>,
    favorites: Set<String>,
    providerGroup: String,
    onSelect: (ModelInfo) -> Unit,
    onToggleFavorite: (String) -> Unit,
    onClose: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    val groups = groupedModels(models, favorites, providerGroup).map { group ->
        group.copy(models = group.models.filter { model ->
            query.isBlank() || model.id.contains(query, ignoreCase = true) || model.name?.contains(query, ignoreCase = true) == true
        })
    }.filter { it.models.isNotEmpty() }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.model_catalog_select_title)) },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 480.dp)) {
                if (models.size > 5) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text(stringResource(R.string.model_catalog_search)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (groups.isEmpty()) {
                    Text(
                        text = stringResource(R.string.model_catalog_search_empty),
                        modifier = Modifier.padding(vertical = 20.dp),
                        color = MirageColors.TextSecondary,
                    )
                } else {
                    LazyColumn {
                        groups.forEach { group ->
                            item(key = "header-${group.title ?: "favorites"}") {
                                Text(
                                    text = group.title ?: stringResource(R.string.model_catalog_favorites),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MirageColors.TextSecondary,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(vertical = 8.dp),
                                )
                            }
                            items(group.models, key = { it.id }) { model ->
                                ModelRow(
                                    model = model,
                                    favorite = model.id in favorites,
                                    onSelect = { onSelect(model) },
                                    onToggleFavorite = { onToggleFavorite(model.id) },
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) { Text(stringResource(R.string.card_cancel)) }
        },
    )
}

/** 模型选择器里的一行，点正文选择，点右侧图标只改收藏。 */
@Composable
private fun ModelRow(
    model: ModelInfo,
    favorite: Boolean,
    onSelect: () -> Unit,
    onToggleFavorite: () -> Unit,
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth().clickable(onClick = onSelect),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(
                    text = model.name ?: model.id,
                    color = MirageColors.TextPrimary,
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (model.name != null) {
                    Text(
                        text = model.id,
                        color = MirageColors.TextSecondary,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    imageVector = if (favorite) Icons.Default.Favorite else Icons.Default.FavoriteBorder,
                    contentDescription = stringResource(
                        if (favorite) R.string.model_catalog_unfavorite else R.string.model_catalog_favorite,
                    ),
                    tint = if (favorite) MirageColors.Accent else MirageColors.TextTertiary,
                )
            }
        }
        HorizontalDivider(color = MirageColors.Divider.copy(alpha = 0.5f))
    }
}
