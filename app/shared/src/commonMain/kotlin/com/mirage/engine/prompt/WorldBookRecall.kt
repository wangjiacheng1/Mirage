package com.mirage.engine.prompt

import com.mirage.engine.card.WorldBookEntry

/** 按书里的扫描范围和条目条件挑中这一轮需要的普通世界书内容。 */
fun recallWorldEntries(
    entries: List<WorldBookEntry>,
    recentTexts: List<String>,
    scanDepth: Int? = null,
): List<WorldBookEntry> = entries.filter { entry ->
    // 没写新配置的导入卡沿用原来的最近 4 条，旧快照不会被悄悄改变行为。
    val depth = entry.scanDepth ?: scanDepth ?: LEGACY_RECENT_SCAN_MESSAGES
    val text = if (depth > 0) recentTexts.takeLast(depth).joinToString("\n") else ""
    entry.enabled && (entry.constant || (depth > 0 && WorldBookKeywordMatcher.matches(entry, text)))
}

/** 决定一个条目触发词是否真的命中。 */
object WorldBookKeywordMatcher {

    fun matches(entry: WorldBookEntry, text: String): Boolean {
        val primary = entry.keys.any { key -> matchesKey(key, text) }
        if (!primary) return false
        val secondary = entry.secondaryKeys.map { matchesKey(it, text) }
        return when {
            !entry.selective || entry.secondaryKeys.isEmpty() -> true
            entry.selectiveLogic == 1 -> secondary.any { !it }
            entry.selectiveLogic == 2 -> secondary.isEmpty() || secondary.none { it }
            entry.selectiveLogic == 3 -> entry.secondaryKeys.isNotEmpty() && secondary.all { it }
            else -> secondary.any { it }
        }
    }

    /** 主、次关键词都按原来的子串匹配。递归、正则和预算调速留到后面的兼容批次。 */
    private fun matchesKey(key: String, text: String): Boolean =
        key.isNotBlank() && text.contains(key, ignoreCase = true)
}

private const val LEGACY_RECENT_SCAN_MESSAGES = 4
