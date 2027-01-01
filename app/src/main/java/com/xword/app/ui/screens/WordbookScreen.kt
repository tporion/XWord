package com.xword.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xword.app.data.SrsScheduler
import com.xword.app.data.VocabFilter
import com.xword.app.data.VocabStats
import com.xword.app.data.VocabSummary
import com.xword.app.data.WordSortOrder
import com.xword.app.data.WordbookSection
import com.xword.app.ui.apple.AppleCard
import com.xword.app.ui.apple.AppleDimens
import com.xword.app.ui.apple.AppleGroupedRowContainer
import com.xword.app.ui.apple.AppleHairlineDivider
import com.xword.app.ui.apple.AppleIcons
import com.xword.app.ui.apple.AppleShapes
import com.xword.app.ui.apple.AppleTheme
import com.xword.app.ui.apple.WordSpeakCircleButton
import com.xword.app.ui.apple.appleRowPosition

/**
 * Tab 2 (Center): High-scale Apple Vocabulary Book (词本)
 * - True LazyColumn row virtualization for smooth 60fps scrolling at 5,000+ words.
 * - Month-based collapsible archive sections (auto-collapsed when >40 words).
 * - Long-press or popover multi-select batch toolbar (Mark Mastered / Unmaster / Delete).
 */
@Composable
fun WordbookScreen(
    sections: List<WordbookSection>,
    flatItems: List<VocabSummary>,
    totalFilteredCount: Int,
    useDateGrouping: Boolean,
    collapsedSections: Set<String>,
    stats: VocabStats,
    selectedFilter: VocabFilter,
    selectedSort: WordSortOrder,
    selectionMode: Boolean,
    selectedIds: Set<Long>,
    onToggleSection: (String) -> Unit,
    onSelectFilter: (VocabFilter) -> Unit,
    onSelectSort: (WordSortOrder) -> Unit,
    onEnterSelection: (Long?) -> Unit,
    onToggleSelect: (Long) -> Unit,
    onSelectAllVisible: () -> Unit,
    onExitSelection: () -> Unit,
    onBatchMaster: (Boolean) -> Unit,
    onBatchDelete: () -> Unit,
    onSpeakWord: (String) -> Unit,
    onOpenWordDetail: (VocabSummary) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppleTheme.colors
    var maskMeanings by remember { mutableStateOf(false) }
    var filterMenuExpanded by remember { mutableStateOf(false) }
    val peekedWordIds = remember { mutableStateMapOf<Long, Boolean>() }

    BackHandler(enabled = filterMenuExpanded) { filterMenuExpanded = false }
    BackHandler(enabled = selectionMode && !filterMenuExpanded) { onExitSelection() }

    val filterLabel = when (selectedFilter) {
        VocabFilter.ALL -> if (selectedSort == WordSortOrder.RECENT) "全部" else selectedSort.label
        VocabFilter.LEARNING -> "待复习"
        VocabFilter.FREQUENT -> "高频"
        VocabFilter.WITH_CONTEXT -> "含例句"
        VocabFilter.MASTERED -> "已掌握"
    }

    val filterOptions = listOf(
        VocabFilter.ALL to "全部单词 (${stats.total})",
        VocabFilter.LEARNING to "待复习 (${stats.learning})",
        VocabFilter.FREQUENT to "高频易忘 (≥2次)",
        VocabFilter.WITH_CONTEXT to "含例句 (${stats.withContext})",
        VocabFilter.MASTERED to "已掌握 (${stats.mastered})"
    )

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            contentPadding = PaddingValues(
                start = AppleDimens.ScreenHorizontalPadding,
                end = AppleDimens.ScreenHorizontalPadding,
                top = 14.dp,
                bottom = 120.dp
            )
        ) {
            // Single clean header row (swaps to batch selection bar in selectionMode)
            item(key = "header") {
                if (selectionMode) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BasicText(
                            text = "取消",
                            style = TextStyle(
                                color = colors.accent,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            modifier = Modifier
                                .clip(AppleShapes.Pill)
                                .clickable(onClick = onExitSelection)
                                .padding(horizontal = 6.dp, vertical = 6.dp)
                        )
                        BasicText(
                            text = "已选 ${selectedIds.size} 词",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(
                                color = colors.label,
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 12.dp)
                        )
                        BasicText(
                            text = "全选",
                            style = TextStyle(
                                color = colors.accent,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            modifier = Modifier
                                .clip(AppleShapes.Pill)
                                .clickable(onClick = onSelectAllVisible)
                                .padding(horizontal = 6.dp, vertical = 6.dp)
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            BasicText(
                                text = "词本",
                                maxLines = 1,
                                style = TextStyle(
                                    color = colors.label,
                                    fontSize = 32.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = (-0.6).sp
                                )
                            )
                            BasicText(
                                text = if (selectedFilter == VocabFilter.ALL) "共 ${stats.total} 词"
                                else "筛选 $totalFilteredCount / ${stats.total} 词",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp)
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier
                                    .clip(AppleShapes.Pill)
                                    .background(
                                        if (maskMeanings) colors.accent.copy(alpha = 0.16f)
                                        else colors.secondaryFill
                                    )
                                    .clickable {
                                        maskMeanings = !maskMeanings
                                        peekedWordIds.clear()
                                    }
                                    .padding(horizontal = 11.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Image(
                                    imageVector = if (maskMeanings) AppleIcons.EyeOff else AppleIcons.Eye,
                                    contentDescription = null,
                                    colorFilter = ColorFilter.tint(
                                        if (maskMeanings) colors.accent else colors.secondaryLabel
                                    ),
                                    modifier = Modifier.size(14.dp)
                                )
                                BasicText(
                                    text = if (maskMeanings) "已遮" else "遮挡",
                                    maxLines = 1,
                                    style = TextStyle(
                                        color = if (maskMeanings) colors.accent else colors.label,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                )
                            }

                            val filterActive = selectedFilter != VocabFilter.ALL ||
                                selectedSort != WordSortOrder.RECENT
                            Row(
                                modifier = Modifier
                                    .clip(AppleShapes.Pill)
                                    .background(
                                        if (filterActive) colors.accent.copy(alpha = 0.16f)
                                        else colors.secondaryFill
                                    )
                                    .clickable { filterMenuExpanded = !filterMenuExpanded }
                                    .padding(horizontal = 11.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Image(
                                    imageVector = AppleIcons.Filter,
                                    contentDescription = null,
                                    colorFilter = ColorFilter.tint(
                                        if (filterActive) colors.accent else colors.secondaryLabel
                                    ),
                                    modifier = Modifier.size(13.dp)
                                )
                                BasicText(
                                    text = filterLabel,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = TextStyle(
                                        color = if (filterActive) colors.accent else colors.label,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                )
                            }
                        }
                    }
                }
            }

            if (totalFilteredCount == 0) {
                item(key = "empty_words") {
                    Spacer(Modifier.height(12.dp))
                    EmptyListCard(
                        title = if (selectedFilter == VocabFilter.ALL) "还没有收录生词" else "该筛选下暂无生词",
                        subtitle = "在 X 推文中长按不认识的英文单词并点「查词」，单词和完整例句会自动按日期整理在这里；也可以点右下角 🔍 直接搜词查词。"
                    )
                }
            } else if (useDateGrouping) {
                sections.forEach { section ->
                    val isCollapsed = section.key in collapsedSections
                    item(key = "hdr_${section.key}") {
                        CollapsibleSectionHeader(
                            title = section.title,
                            count = section.items.size,
                            isCollapsed = isCollapsed,
                            onClick = { onToggleSection(section.key) }
                        )
                    }
                    if (!isCollapsed) {
                        itemsIndexed(
                            items = section.items,
                            key = { _, e -> e.id }
                        ) { idx, summary ->
                            val isMasked = maskMeanings && peekedWordIds[summary.id] != true && !selectionMode
                            val isSelected = summary.id in selectedIds
                            AppleGroupedRowContainer(
                                position = appleRowPosition(idx, section.items.size),
                                dividerIndent = if (selectionMode) 48.dp else 16.dp
                            ) {
                                CompactWordRow(
                                    summary = summary,
                                    isMasked = isMasked,
                                    selectionMode = selectionMode,
                                    isSelected = isSelected,
                                    onPeekToggle = {
                                        peekedWordIds[summary.id] = !(peekedWordIds[summary.id] ?: false)
                                    },
                                    onSpeak = { onSpeakWord(summary.word) },
                                    onClick = {
                                        if (selectionMode) onToggleSelect(summary.id)
                                        else onOpenWordDetail(summary)
                                    },
                                    onLongClick = {
                                        if (!selectionMode) onEnterSelection(summary.id)
                                    }
                                )
                            }
                        }
                    }
                }
            } else {
                item(key = "hdr_flat") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 8.dp, end = 8.dp, top = 16.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BasicText(
                            text = "${selectedSort.label} · ${flatItems.size} 词",
                            maxLines = 1,
                            style = TextStyle(
                                color = colors.secondaryLabel,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                        )
                    }
                }
                itemsIndexed(
                    items = flatItems,
                    key = { _, e -> e.id }
                ) { idx, summary ->
                    val isMasked = maskMeanings && peekedWordIds[summary.id] != true && !selectionMode
                    val isSelected = summary.id in selectedIds
                    AppleGroupedRowContainer(
                        position = appleRowPosition(idx, flatItems.size),
                        dividerIndent = if (selectionMode) 48.dp else 16.dp
                    ) {
                        CompactWordRow(
                            summary = summary,
                            isMasked = isMasked,
                            selectionMode = selectionMode,
                            isSelected = isSelected,
                            onPeekToggle = {
                                peekedWordIds[summary.id] = !(peekedWordIds[summary.id] ?: false)
                            },
                            onSpeak = { onSpeakWord(summary.word) },
                            onClick = {
                                if (selectionMode) onToggleSelect(summary.id)
                                else onOpenWordDetail(summary)
                            },
                            onLongClick = {
                                if (!selectionMode) onEnterSelection(summary.id)
                            }
                        )
                    }
                }
            }
        }

        // Floating Batch Action Bar (replaces Liquid Glass dock while in multi-select mode)
        AnimatedVisibility(
            visible = selectionMode,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp)
        ) {
            val hasSelection = selectedIds.isNotEmpty()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(
                        elevation = if (colors.isDark) 6.dp else 16.dp,
                        shape = AppleShapes.Pill,
                        ambientColor = Color.Black.copy(alpha = 0.16f),
                        spotColor = Color.Black.copy(alpha = 0.16f)
                    )
                    .clip(AppleShapes.Pill)
                    .background(colors.elevatedCard)
                    .border(
                        0.6.dp,
                        if (colors.isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.06f),
                        AppleShapes.Pill
                    )
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BatchActionPill(
                    label = "标为掌握",
                    fg = if (hasSelection) colors.green else colors.tertiaryLabel,
                    bg = if (hasSelection) colors.green.copy(alpha = 0.13f) else colors.secondaryFill,
                    enabled = hasSelection,
                    onClick = { onBatchMaster(true) },
                    modifier = Modifier.weight(1f)
                )
                BatchActionPill(
                    label = "待复习",
                    fg = if (hasSelection) colors.accent else colors.tertiaryLabel,
                    bg = if (hasSelection) colors.accent.copy(alpha = 0.13f) else colors.secondaryFill,
                    enabled = hasSelection,
                    onClick = { onBatchMaster(false) },
                    modifier = Modifier.weight(1f)
                )
                BatchActionPill(
                    label = "删除",
                    fg = if (hasSelection) colors.red else colors.tertiaryLabel,
                    bg = if (hasSelection) colors.red.copy(alpha = 0.13f) else colors.secondaryFill,
                    enabled = hasSelection,
                    onClick = onBatchDelete,
                    modifier = Modifier.weight(0.9f)
                )
            }
        }

        // Apple-style floating Popover Menu for Filter, Sort & Batch Manage
        if (filterMenuExpanded) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { filterMenuExpanded = false }
                    )
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(top = 66.dp, end = 20.dp),
            contentAlignment = Alignment.TopEnd
        ) {
            AnimatedVisibility(
                visible = filterMenuExpanded,
                enter = fadeIn() + scaleIn(
                    initialScale = 0.88f,
                    transformOrigin = TransformOrigin(1f, 0f)
                ),
                exit = fadeOut() + scaleOut(
                    targetScale = 0.90f,
                    transformOrigin = TransformOrigin(1f, 0f)
                )
            ) {
                val popShape = AppleShapes.Card16
                Column(
                    modifier = Modifier
                        .width(216.dp)
                        .shadow(
                            elevation = if (colors.isDark) 8.dp else 18.dp,
                            shape = popShape,
                            ambientColor = Color.Black.copy(alpha = 0.16f),
                            spotColor = Color.Black.copy(alpha = 0.16f)
                        )
                        .clip(popShape)
                        .background(colors.elevatedCard)
                        .border(
                            0.6.dp,
                            if (colors.isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.06f),
                            popShape
                        )
                ) {
                    filterOptions.forEachIndexed { idx, (filter, label) ->
                        val selected = filter == selectedFilter
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectFilter(filter)
                                    filterMenuExpanded = false
                                }
                                .padding(horizontal = 15.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            BasicText(
                                text = label,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = TextStyle(
                                    color = if (selected) colors.accent else colors.label,
                                    fontSize = 14.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            if (selected) {
                                Image(
                                    imageVector = AppleIcons.Check,
                                    contentDescription = null,
                                    colorFilter = ColorFilter.tint(colors.accent),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                        if (idx < filterOptions.lastIndex) {
                            AppleHairlineDivider(startIndent = 15.dp)
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .background(colors.secondaryFill)
                    )
                    BasicText(
                        text = "排序方式",
                        style = TextStyle(color = colors.tertiaryLabel, fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                        modifier = Modifier.padding(start = 15.dp, top = 8.dp, bottom = 3.dp)
                    )
                    val sortOptions = WordSortOrder.entries
                    sortOptions.forEachIndexed { idx, order ->
                        val selected = order == selectedSort
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectSort(order)
                                    filterMenuExpanded = false
                                }
                                .padding(horizontal = 15.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            BasicText(
                                text = order.label,
                                maxLines = 1,
                                style = TextStyle(
                                    color = if (selected) colors.accent else colors.label,
                                    fontSize = 13.5.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            if (selected) {
                                Image(
                                    imageVector = AppleIcons.Check,
                                    contentDescription = null,
                                    colorFilter = ColorFilter.tint(colors.accent),
                                    modifier = Modifier.size(15.dp)
                                )
                            }
                        }
                        if (idx < sortOptions.lastIndex) {
                            AppleHairlineDivider(startIndent = 15.dp)
                        }
                    }

                    if (totalFilteredCount > 0) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .background(colors.secondaryFill)
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    filterMenuExpanded = false
                                    onEnterSelection(null)
                                }
                                .padding(horizontal = 15.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            BasicText(
                                text = "批量管理",
                                maxLines = 1,
                                style = TextStyle(
                                    color = colors.accent,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                ),
                                modifier = Modifier.weight(1f)
                            )
                            Image(
                                imageVector = AppleIcons.ChevronRight,
                                contentDescription = null,
                                colorFilter = ColorFilter.tint(colors.tertiaryLabel),
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CollapsibleSectionHeader(
    title: String,
    count: Int,
    isCollapsed: Boolean,
    onClick: () -> Unit
) {
    val colors = AppleTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 14.dp, bottom = 4.dp)
            .clip(AppleShapes.Card10)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BasicText(
            text = "$title · $count 词",
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(
                color = colors.secondaryLabel,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 0.2.sp
            ),
            modifier = Modifier.weight(1f)
        )
        BasicText(
            text = if (isCollapsed) "展开 ▾" else "收起 ▴",
            maxLines = 1,
            style = TextStyle(
                color = colors.tertiaryLabel,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium
            )
        )
    }
}

@Composable
private fun BatchActionPill(
    label: String,
    fg: Color,
    bg: Color,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(AppleShapes.Pill)
            .background(bg)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 11.dp),
        contentAlignment = Alignment.Center
    ) {
        BasicText(
            text = label,
            maxLines = 1,
            style = TextStyle(color = fg, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CompactWordRow(
    summary: VocabSummary,
    isMasked: Boolean,
    selectionMode: Boolean,
    isSelected: Boolean,
    onPeekToggle: () -> Unit,
    onSpeak: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val colors = AppleTheme.colors
    val primaryLine = remember(summary.translation) {
        summary.translation.lines().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
    }
    val statusBadge = remember(summary.mastered, summary.stage, summary.nextReviewAt) {
        SrsScheduler.formatStatusBadge(summary)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (selectionMode) {
            Box(
                modifier = Modifier
                    .padding(end = 12.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(if (isSelected) colors.accent else Color.Transparent)
                    .border(
                        width = if (isSelected) 0.dp else 1.5.dp,
                        color = if (isSelected) Color.Transparent else colors.tertiaryLabel.copy(alpha = 0.7f),
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (isSelected) {
                    Image(
                        imageVector = AppleIcons.Check,
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(Color.White),
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
        }

        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                BasicText(
                    text = summary.word,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = colors.label, fontSize = 16.5.sp, fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (summary.phonetic.isNotBlank()) {
                    BasicText(
                        text = "/${summary.phonetic}/",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = colors.secondaryLabel, fontSize = 12.sp),
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
                if (summary.lookupCount > 1) {
                    Box(
                        modifier = Modifier
                            .clip(AppleShapes.Pill)
                            .background(colors.accent.copy(alpha = 0.12f))
                            .padding(horizontal = 6.dp, vertical = 1.5.dp)
                    ) {
                        BasicText(
                            text = "×${summary.lookupCount}",
                            maxLines = 1,
                            style = TextStyle(color = colors.accent, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                        )
                    }
                }
                val badgeColor = when {
                    summary.mastered -> colors.green
                    statusBadge == "今日到期" -> colors.orange
                    else -> colors.tertiaryLabel
                }
                BasicText(
                    text = statusBadge,
                    maxLines = 1,
                    style = TextStyle(color = badgeColor, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                )
            }

            Spacer(Modifier.height(3.dp))

            if (isMasked) {
                Box(
                    modifier = Modifier
                        .clip(AppleShapes.Card10)
                        .background(colors.secondaryFill)
                        .clickable(onClick = onPeekToggle)
                        .padding(horizontal = 10.dp, vertical = 3.dp)
                ) {
                    BasicText(
                        text = "轻点偷看释义",
                        maxLines = 1,
                        style = TextStyle(color = colors.tertiaryLabel, fontSize = 12.5.sp)
                    )
                }
            } else {
                BasicText(
                    text = primaryLine.ifBlank { "暂无释义" },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = colors.secondaryLabel, fontSize = 13.5.sp)
                )
            }

            if (summary.contextSentence.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    BasicText(
                        text = "“${summary.contextSentence}”",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = colors.accent.copy(alpha = 0.85f), fontSize = 12.sp),
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (summary.sentenceCount > 1) {
                        BasicText(
                            text = "${summary.sentenceCount}句",
                            maxLines = 1,
                            style = TextStyle(color = colors.tertiaryLabel, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                        )
                    }
                }
            }
        }

        if (!selectionMode) {
            Spacer(Modifier.width(10.dp))
            WordSpeakCircleButton(
                word = summary.word,
                size = 36.dp,
                iconSize = 18.dp,
                onClick = onSpeak
            )
        }
    }
}

@Composable
private fun EmptyListCard(title: String, subtitle: String) {
    val colors = AppleTheme.colors
    AppleCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 22.dp) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 34.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            BasicText(
                text = title,
                style = TextStyle(color = colors.label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            )
            Spacer(Modifier.height(8.dp))
            BasicText(
                text = subtitle,
                style = TextStyle(color = colors.secondaryLabel, fontSize = 13.5.sp, lineHeight = 20.sp)
            )
        }
    }
}
