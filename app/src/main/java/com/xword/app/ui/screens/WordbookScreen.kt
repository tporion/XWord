package com.xword.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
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
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import com.xword.app.data.SrsScheduler
import com.xword.app.data.VocabEntry
import com.xword.app.data.VocabFilter
import com.xword.app.data.VocabStats
import com.xword.app.ui.apple.AppleCard
import com.xword.app.ui.apple.AppleHairlineDivider
import com.xword.app.ui.apple.AppleIcons
import com.xword.app.ui.apple.AppleSectionHeader
import com.xword.app.ui.apple.AppleTheme
import java.util.Calendar

/**
 * Tab 2 (Center): Ultra-clean Apple Vocabulary Book (词本)
 * - Single-row header: Large Title "词本" + [👁 遮挡] + [筛选 ▾]
 * - Removed redundant "推文原句" segmented tab & removed all @author text.
 * - Floating Apple popover menu anchored right under the [筛选 ▾] pill.
 */
@Composable
fun WordbookScreen(
    vocabList: List<VocabEntry>,
    stats: VocabStats,
    selectedFilter: VocabFilter,
    onSelectFilter: (VocabFilter) -> Unit,
    onSpeakWord: (String) -> Unit,
    onOpenWordDetail: (VocabEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppleTheme.colors
    var maskMeanings by remember { mutableStateOf(false) }
    var filterMenuExpanded by remember { mutableStateOf(false) }
    val peekedWordIds = remember { mutableStateMapOf<Long, Boolean>() }

    val filterLabel = when (selectedFilter) {
        VocabFilter.ALL -> "全部"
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

    val groupedWords = remember(vocabList) { groupVocabByDate(vocabList) }

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 14.dp,
                bottom = 120.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Single clean header row
            item(key = "header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        BasicText(
                            text = "词本",
                            style = TextStyle(
                                color = colors.label,
                                fontSize = 32.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.6).sp
                            )
                        )
                        BasicText(
                            text = "共 ${stats.total} 词",
                            style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp)
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier
                                .clip(Capsule())
                                .background(if (maskMeanings) colors.accent.copy(alpha = 0.16f) else colors.secondaryFill)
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
                                colorFilter = ColorFilter.tint(if (maskMeanings) colors.accent else colors.secondaryLabel),
                                modifier = Modifier.size(14.dp)
                            )
                            BasicText(
                                text = if (maskMeanings) "已遮" else "遮挡",
                                style = TextStyle(
                                    color = if (maskMeanings) colors.accent else colors.label,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            )
                        }

                        Row(
                            modifier = Modifier
                                .clip(Capsule())
                                .background(
                                    if (selectedFilter != VocabFilter.ALL) colors.accent.copy(alpha = 0.16f)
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
                                    if (selectedFilter != VocabFilter.ALL) colors.accent else colors.secondaryLabel
                                ),
                                modifier = Modifier.size(13.dp)
                            )
                            BasicText(
                                text = filterLabel,
                                style = TextStyle(
                                    color = if (selectedFilter != VocabFilter.ALL) colors.accent else colors.label,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            )
                        }
                    }
                }
            }

            if (vocabList.isEmpty()) {
                item(key = "empty_words") {
                    EmptyListCard(
                        title = if (selectedFilter == VocabFilter.ALL) "还没有收录生词" else "该筛选下暂无生词",
                        subtitle = "在 X 推文中长按不认识的英文单词并点「查词」，单词和完整例句会自动按日期整理在这里；也可以点右下角 🔍 直接搜词查词。"
                    )
                }
            } else {
                groupedWords.forEach { (sectionTitle, entries) ->
                    item(key = "sec_$sectionTitle") {
                        Column {
                            AppleSectionHeader(title = "$sectionTitle · ${entries.size} 词")
                            AppleCard(modifier = Modifier.fillMaxWidth(), cornerRadius = 20.dp) {
                                entries.forEachIndexed { idx, entry ->
                                    val isMasked = maskMeanings && peekedWordIds[entry.id] != true
                                    CompactWordRow(
                                        entry = entry,
                                        isMasked = isMasked,
                                        onPeekToggle = {
                                            peekedWordIds[entry.id] = !(peekedWordIds[entry.id] ?: false)
                                        },
                                        onSpeak = { onSpeakWord(entry.word) },
                                        onOpenDetail = { onOpenWordDetail(entry) }
                                    )
                                    if (idx < entries.lastIndex) {
                                        AppleHairlineDivider(startIndent = 16.dp)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Apple-style floating Popover Menu for Filter (replaces full-width bottom sheet!)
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
                val popShape = RoundedRectangle(18.dp)
                Column(
                    modifier = Modifier
                        .width(210.dp)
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
                                .padding(horizontal = 15.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            BasicText(
                                text = label,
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
                }
            }
        }
    }
}

@Composable
private fun CompactWordRow(
    entry: VocabEntry,
    isMasked: Boolean,
    onPeekToggle: () -> Unit,
    onSpeak: () -> Unit,
    onOpenDetail: () -> Unit
) {
    val colors = AppleTheme.colors
    val primaryLine = remember(entry.translation) {
        entry.translation.lines().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
    }
    val ctxSnippet = entry.primarySentence?.text?.ifBlank { entry.contextSentence } ?: entry.contextSentence
    val statusBadge = remember(entry.mastered, entry.stage, entry.nextReviewAt) {
        SrsScheduler.formatStatusBadge(entry)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenDetail)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                BasicText(
                    text = entry.word,
                    style = TextStyle(color = colors.label, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                )
                if (entry.phonetic.isNotBlank()) {
                    BasicText(
                        text = "/${entry.phonetic}/",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = colors.secondaryLabel, fontSize = 12.5.sp),
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
                if (entry.lookupCount > 1) {
                    Box(
                        modifier = Modifier
                            .clip(Capsule())
                            .background(colors.accent.copy(alpha = 0.12f))
                            .padding(horizontal = 6.dp, vertical = 1.5.dp)
                    ) {
                        BasicText(
                            text = "×${entry.lookupCount}",
                            style = TextStyle(color = colors.accent, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                        )
                    }
                }
                val badgeColor = when {
                    entry.mastered -> colors.green
                    statusBadge == "今日到期" -> colors.orange
                    else -> colors.tertiaryLabel
                }
                BasicText(
                    text = statusBadge,
                    style = TextStyle(color = badgeColor, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                )
            }

            Spacer(Modifier.height(4.dp))

            if (isMasked) {
                Box(
                    modifier = Modifier
                        .clip(RoundedRectangle(6.dp))
                        .background(colors.secondaryFill)
                        .clickable(onClick = onPeekToggle)
                        .padding(horizontal = 10.dp, vertical = 3.dp)
                ) {
                    BasicText(
                        text = "轻点偷看释义",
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

            if (ctxSnippet.isNotBlank()) {
                Spacer(Modifier.height(5.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    BasicText(
                        text = "“$ctxSnippet”",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = TextStyle(color = colors.accent.copy(alpha = 0.85f), fontSize = 12.sp),
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (entry.sentences.size > 1) {
                        BasicText(
                            text = "${entry.sentences.size}句",
                            style = TextStyle(color = colors.tertiaryLabel, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                        )
                    }
                }
            }
        }

        Spacer(Modifier.width(10.dp))

        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(colors.accent.copy(alpha = 0.10f))
                .clickable(onClick = onSpeak),
            contentAlignment = Alignment.Center
        ) {
            Image(
                imageVector = AppleIcons.Speaker,
                contentDescription = "播放发音",
                colorFilter = ColorFilter.tint(colors.accent),
                modifier = Modifier.size(18.dp)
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

private fun groupVocabByDate(entries: List<VocabEntry>): List<Pair<String, List<VocabEntry>>> {
    val cal = Calendar.getInstance()
    cal.set(Calendar.HOUR_OF_DAY, 0)
    cal.set(Calendar.MINUTE, 0)
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    val startOfToday = cal.timeInMillis
    val startOfYesterday = startOfToday - 24L * 3600L * 1000L
    val startOfWeek = startOfToday - 7L * 24L * 3600L * 1000L

    val buckets = LinkedHashMap<String, MutableList<VocabEntry>>()
    entries.forEach { e ->
        val label = when {
            e.updatedAt >= startOfToday -> "今天"
            e.updatedAt >= startOfYesterday -> "昨天"
            e.updatedAt >= startOfWeek -> "近 7 天"
            else -> "更早"
        }
        buckets.getOrPut(label) { mutableListOf() }.add(e)
    }
    return buckets.entries.map { it.key to it.value }
}
