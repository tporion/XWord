package com.xword.app.ui.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xword.app.data.DayActivity
import com.xword.app.data.DayForecast
import com.xword.app.data.MemoryCurveData
import com.xword.app.data.SrsScheduler
import com.xword.app.data.StageBucket
import com.xword.app.data.VocabSummary
import com.xword.app.ui.apple.AppleCard
import com.xword.app.ui.apple.AppleDimens
import com.xword.app.ui.apple.AppleGroupedRowContainer
import com.xword.app.ui.apple.AppleHairlineDivider
import com.xword.app.ui.apple.AppleIcons
import com.xword.app.ui.apple.AppleSegmentedControl
import com.xword.app.ui.apple.AppleShapes
import com.xword.app.ui.apple.AppleSubPageScaffold
import com.xword.app.ui.apple.AppleTheme
import com.xword.app.ui.apple.WordSpeakCircleButton
import com.xword.app.ui.apple.appleRowPosition

/**
 * Apple Health-style Memory Curve & Review Forecast SubPage.
 * Clean 2-card design built for 50 to 5,000+ words:
 *  - Card 1: Real-data stage distribution bars + smooth cubic-Bezier retention stability curve
 *  - Card 2: Dual-segment switcher between 7-day Upcoming Forecast and 14-day Review History
 *  - All word lists collapsed by default; overflow navigates to virtualized CurveWordListSubPage.
 */
@Composable
fun MemoryCurveSubPage(
    data: MemoryCurveData,
    onOpenWordDetail: (VocabSummary) -> Unit,
    onOpenCurveWordList: (title: String, stageFilter: Int?, dayOffset: Int?) -> Unit,
    onBack: () -> Unit
) {
    val colors = AppleTheme.colors

    val defaultStage = remember(data.stageBuckets) {
        data.stageBuckets.firstOrNull { it.count > 0 }?.stage ?: 0
    }
    var selectedStage by remember(defaultStage) { mutableIntStateOf(defaultStage) }
    var stageListExpanded by remember { mutableStateOf(false) }

    var scheduleTab by remember { mutableIntStateOf(0) } // 0 = 未来排期, 1 = 历史打卡
    val defaultDay = remember(data.upcoming7Days) {
        data.upcoming7Days.firstOrNull { it.count > 0 }?.dayOffset ?: 0
    }
    var selectedDayOffset by remember(defaultDay) { mutableIntStateOf(defaultDay) }
    var forecastListExpanded by remember { mutableStateOf(false) }
    var selectedHistoryIdx by remember(data.recent14Days) {
        mutableIntStateOf((data.recent14Days.size - 1).coerceAtLeast(0))
    }

    val activeStageBucket = data.stageBuckets.getOrNull(selectedStage)
    val activeDayForecast = data.upcoming7Days.getOrNull(selectedDayOffset)
    val totalUpcoming = remember(data.upcoming7Days) { data.upcoming7Days.sumOf { it.count } }
    val total14Days = remember(data.recent14Days) { data.recent14Days.sumOf { it.reviewedCount } }

    val avgRetentionPct = remember(data.stageBuckets, data.totalWords) {
        if (data.totalWords <= 0) 0
        else {
            val weighted = data.stageBuckets.sumOf { it.count * SrsScheduler.stageRetentionPercent(it.stage) }
            weighted / data.totalWords
        }
    }

    AppleSubPageScaffold(
        title = "记忆曲线",
        backLabel = "复习",
        onBack = onBack
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = AppleDimens.ScreenHorizontalPadding, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Card 1: Apple Health-style Memory Consolidation Distribution + Smooth Retention Curve
            AppleCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            BasicText(
                                text = "记忆稳固度",
                                style = TextStyle(
                                    color = colors.secondaryLabel,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            )
                            Spacer(Modifier.height(2.dp))
                            Row(
                                verticalAlignment = Alignment.Bottom,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                BasicText(
                                    text = "${activeStageBucket?.count ?: 0}",
                                    style = TextStyle(
                                        color = colors.label,
                                        fontSize = 32.sp,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = (-0.8).sp
                                    )
                                )
                                BasicText(
                                    text = "词 · ${activeStageBucket?.title ?: ""}",
                                    style = TextStyle(
                                        color = colors.secondaryLabel,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.Medium
                                    ),
                                    modifier = Modifier.padding(bottom = 5.dp)
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .clip(AppleShapes.Pill)
                                .background(
                                    (if (selectedStage == SrsScheduler.MASTERED_STAGE) colors.green else colors.accent)
                                        .copy(alpha = 0.13f)
                                )
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            BasicText(
                                text = "保持率 ~${SrsScheduler.stageRetentionPercent(selectedStage)}%",
                                style = TextStyle(
                                    color = if (selectedStage == SrsScheduler.MASTERED_STAGE) colors.green else colors.accent,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    // Compact overview summary strip
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        SummaryMiniPill("总词 ${data.totalWords}", colors.secondaryFill, colors.label)
                        SummaryMiniPill("已掌握 ${data.masteredWords}", colors.green.copy(alpha = 0.12f), colors.green)
                        SummaryMiniPill(
                            text = if (data.totalWords > 0) "均值 ${avgRetentionPct}%" else "待积累",
                            bg = colors.accent.copy(alpha = 0.11f),
                            fg = colors.accent
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    StageDistributionBezierChart(
                        buckets = data.stageBuckets,
                        selectedStage = selectedStage,
                        accentColor = colors.accent,
                        greenColor = colors.green,
                        trackColor = colors.secondaryFill,
                        gridColor = colors.separator,
                        cardBg = colors.card,
                        onSelectStage = {
                            if (selectedStage == it) {
                                stageListExpanded = !stageListExpanded
                            } else {
                                selectedStage = it
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(148.dp)
                    )

                    Spacer(Modifier.height(6.dp))

                    // Clean horizontal stage labels aligned with the 8 chart bars
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        data.stageBuckets.forEach { bucket ->
                            val selected = bucket.stage == selectedStage
                            val tint = when {
                                selected && bucket.stage == SrsScheduler.MASTERED_STAGE -> colors.green
                                selected -> colors.accent
                                bucket.count > 0 -> colors.secondaryLabel
                                else -> colors.tertiaryLabel
                            }
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(AppleShapes.Card10)
                                    .clickable { selectedStage = bucket.stage }
                                    .padding(vertical = 4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                BasicText(
                                    text = bucket.intervalLabel,
                                    maxLines = 1,
                                    style = TextStyle(
                                        color = tint,
                                        fontSize = 10.5.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        textAlign = TextAlign.Center
                                    )
                                )
                                if (bucket.count > 0) {
                                    BasicText(
                                        text = "${bucket.count}",
                                        maxLines = 1,
                                        style = TextStyle(
                                            color = if (selected) tint else colors.tertiaryLabel,
                                            fontSize = 10.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    )
                                }
                            }
                        }
                    }
                }

                // Collapsed-by-default word drawer for selected stage
                if (activeStageBucket != null) {
                    AppleHairlineDivider(startIndent = 16.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = activeStageBucket.count > 0) {
                                stageListExpanded = !stageListExpanded
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BasicText(
                            text = if (activeStageBucket.count == 0) {
                                "${activeStageBucket.title}暂无单词"
                            } else if (stageListExpanded) {
                                "收起 ${activeStageBucket.title} 单词"
                            } else {
                                "查看 ${activeStageBucket.title} 单词（${activeStageBucket.count} 词）"
                            },
                            style = TextStyle(
                                color = if (activeStageBucket.count == 0) colors.tertiaryLabel else colors.accent,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        if (activeStageBucket.count > 0) {
                            BasicText(
                                text = if (stageListExpanded) "收起 ▴" else "展开 ▾",
                                style = TextStyle(color = colors.secondaryLabel, fontSize = 12.sp)
                            )
                        }
                    }

                    if (stageListExpanded && activeStageBucket.words.isNotEmpty()) {
                        AppleHairlineDivider(startIndent = 16.dp)
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                            val inlineWords = activeStageBucket.words.take(12)
                            inlineWords.forEachIndexed { idx, summary ->
                                CurveWordMiniRow(
                                    summary = summary,
                                    onClick = { onOpenWordDetail(summary) }
                                )
                                if (idx < inlineWords.lastIndex) {
                                    AppleHairlineDivider(startIndent = 0.dp)
                                }
                            }
                            if (activeStageBucket.count > 12) {
                                AppleHairlineDivider(startIndent = 0.dp)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            onOpenCurveWordList(
                                                activeStageBucket.title,
                                                activeStageBucket.stage,
                                                null
                                            )
                                        }
                                        .padding(vertical = 11.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    BasicText(
                                        text = "查看全部 ${activeStageBucket.count} 词 ›",
                                        style = TextStyle(
                                            color = colors.accent,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Card 2: Dual-segment Schedule Forecast | Study History
            AppleCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .animateContentSize()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    AppleSegmentedControl(
                        items = listOf("未来排期", "历史打卡"),
                        selectedIndex = scheduleTab,
                        onSelect = { scheduleTab = it },
                        modifier = Modifier.fillMaxWidth()
                    )

                    Spacer(Modifier.height(14.dp))

                    if (scheduleTab == 0) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Bottom
                        ) {
                            BasicText(
                                text = "${activeDayForecast?.count ?: 0}",
                                style = TextStyle(
                                    color = colors.label,
                                    fontSize = 28.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = (-0.6).sp
                                )
                            )
                            Spacer(Modifier.width(6.dp))
                            BasicText(
                                text = if (activeDayForecast != null) {
                                    "词 · ${activeDayForecast.shortLabel} (${activeDayForecast.dateLabel})"
                                } else {
                                    "词"
                                },
                                style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp),
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(bottom = 4.dp)
                            )
                            BasicText(
                                text = "7 天共 $totalUpcoming 词",
                                style = TextStyle(
                                    color = colors.tertiaryLabel,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                ),
                                modifier = Modifier.padding(bottom = 4.dp)
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Upcoming7DaysBarChart(
                            days = data.upcoming7Days,
                            selectedOffset = selectedDayOffset,
                            onSelect = { selectedDayOffset = it }
                        )
                    } else {
                        val activeHistory = data.recent14Days.getOrNull(selectedHistoryIdx)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.Bottom
                        ) {
                            BasicText(
                                text = "${activeHistory?.reviewedCount ?: data.reviewedToday}",
                                style = TextStyle(
                                    color = colors.green,
                                    fontSize = 28.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = (-0.6).sp
                                )
                            )
                            Spacer(Modifier.width(6.dp))
                            BasicText(
                                text = if (selectedHistoryIdx == data.recent14Days.lastIndex) {
                                    "次 · 今天"
                                } else {
                                    "次 · ${activeHistory?.shortLabel.orEmpty()}"
                                },
                                style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp),
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(bottom = 4.dp)
                            )
                            BasicText(
                                text = "14 天 $total14Days 次 · 连续 ${data.streakDays} 天",
                                style = TextStyle(
                                    color = colors.tertiaryLabel,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                ),
                                modifier = Modifier.padding(bottom = 4.dp)
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Recent14DaysChart(
                            days = data.recent14Days,
                            selectedIdx = selectedHistoryIdx,
                            onSelect = { selectedHistoryIdx = it }
                        )
                    }
                }

                // Collapsed-by-default forecast word drawer
                if (scheduleTab == 0 && activeDayForecast != null) {
                    AppleHairlineDivider(startIndent = 16.dp)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = activeDayForecast.count > 0) {
                                forecastListExpanded = !forecastListExpanded
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BasicText(
                            text = if (activeDayForecast.count == 0) {
                                "${activeDayForecast.shortLabel}暂无到期生词"
                            } else if (forecastListExpanded) {
                                "收起${activeDayForecast.shortLabel}单词"
                            } else {
                                "查看${activeDayForecast.shortLabel}待复习（${activeDayForecast.count} 词）"
                            },
                            style = TextStyle(
                                color = if (activeDayForecast.count == 0) colors.tertiaryLabel else colors.accent,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        if (activeDayForecast.count > 0) {
                            BasicText(
                                text = if (forecastListExpanded) "收起 ▴" else "展开 ▾",
                                style = TextStyle(color = colors.secondaryLabel, fontSize = 12.sp)
                            )
                        }
                    }

                    if (forecastListExpanded && activeDayForecast.words.isNotEmpty()) {
                        AppleHairlineDivider(startIndent = 16.dp)
                        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                            val inlineWords = activeDayForecast.words.take(10)
                            inlineWords.forEachIndexed { idx, summary ->
                                CurveWordMiniRow(
                                    summary = summary,
                                    onClick = { onOpenWordDetail(summary) }
                                )
                                if (idx < inlineWords.lastIndex) {
                                    AppleHairlineDivider(startIndent = 0.dp)
                                }
                            }
                            if (activeDayForecast.count > 10) {
                                AppleHairlineDivider(startIndent = 0.dp)
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            onOpenCurveWordList(
                                                "${activeDayForecast.shortLabel}待复习",
                                                null,
                                                activeDayForecast.dayOffset
                                            )
                                        }
                                        .padding(vertical = 11.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    BasicText(
                                        text = "查看全部 ${activeDayForecast.count} 词 ›",
                                        style = TextStyle(
                                            color = colors.accent,
                                            fontSize = 13.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Full virtualized list destination for overflowing Memory Curve stages or forecast days.
 */
@Composable
fun CurveWordListSubPage(
    title: String,
    words: List<VocabSummary>,
    onOpenWordDetail: (VocabSummary) -> Unit,
    onSpeakWord: (String) -> Unit,
    onBack: () -> Unit
) {
    val colors = AppleTheme.colors
    AppleSubPageScaffold(
        title = "$title（${words.size} 词）",
        backLabel = "曲线",
        onBack = onBack
    ) {
        if (words.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                BasicText(
                    text = "当前分类暂无单词",
                    style = TextStyle(color = colors.secondaryLabel, fontSize = 15.sp)
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = AppleDimens.ScreenHorizontalPadding,
                    end = AppleDimens.ScreenHorizontalPadding,
                    top = 14.dp,
                    bottom = 32.dp
                )
            ) {
                itemsIndexed(
                    items = words,
                    key = { _, item -> item.id }
                ) { idx, summary ->
                    val shortDef = remember(summary.translation) {
                        summary.translation.lines().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
                    }
                    AppleGroupedRowContainer(
                        position = appleRowPosition(idx, words.size),
                        dividerIndent = 16.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenWordDetail(summary) }
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    BasicText(
                                        text = summary.word,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = TextStyle(
                                            color = colors.label,
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    BasicText(
                                        text = SrsScheduler.formatStatusBadge(summary),
                                        maxLines = 1,
                                        style = TextStyle(
                                            color = if (summary.mastered) colors.green else colors.tertiaryLabel,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    )
                                }
                                if (shortDef.isNotBlank()) {
                                    Spacer(Modifier.height(2.dp))
                                    BasicText(
                                        text = shortDef,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp)
                                    )
                                }
                            }
                            Spacer(Modifier.width(10.dp))
                            WordSpeakCircleButton(
                                word = summary.word,
                                size = 34.dp,
                                iconSize = 17.dp,
                                onClick = { onSpeakWord(summary.word) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryMiniPill(text: String, bg: Color, fg: Color) {
    Box(
        modifier = Modifier
            .clip(AppleShapes.Pill)
            .background(bg)
            .padding(horizontal = 9.dp, vertical = 4.dp)
    ) {
        BasicText(
            text = text,
            maxLines = 1,
            style = TextStyle(color = fg, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
        )
    }
}

@Composable
private fun StageDistributionBezierChart(
    buckets: List<StageBucket>,
    selectedStage: Int,
    accentColor: Color,
    greenColor: Color,
    trackColor: Color,
    gridColor: Color,
    cardBg: Color,
    onSelectStage: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val count = buckets.size.coerceAtLeast(1)
    val maxWords = remember(buckets) { (buckets.maxOfOrNull { it.count } ?: 1).coerceAtLeast(1) }
    val latestBuckets by rememberUpdatedState(buckets)
    val latestOnSelectStage by rememberUpdatedState(onSelectStage)

    Canvas(
        modifier = modifier.pointerInput(count) {
            detectTapGestures { offset ->
                val slotW = size.width / count.toFloat()
                val idx = (offset.x / slotW).toInt().coerceIn(0, count - 1)
                latestBuckets.getOrNull(idx)?.let { latestOnSelectStage(it.stage) }
            }
        }
    ) {
        val padTop = 14.dp.toPx()
        val padBottom = 10.dp.toPx()
        val chartH = (size.height - padTop - padBottom).coerceAtLeast(1f)
        val bottomY = padTop + chartH
        val slotW = size.width / count.toFloat()
        val barW = (slotW * 0.44f).coerceIn(10.dp.toPx(), 24.dp.toPx())
        val cornerR = CornerRadius(barW / 2f, barW / 2f)

        // Subtle horizontal dashed reference guides (100%, 50%)
        val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f), 0f)
        listOf(0f, 0.5f).forEach { frac ->
            val y = padTop + chartH * frac
            drawLine(
                color = gridColor.copy(alpha = 0.5f),
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = 1f,
                pathEffect = dash
            )
        }

        // 1. Real-data rounded capsule bars representing live word count per SRS stage
        buckets.forEachIndexed { idx, bucket ->
            val cx = slotW * idx + slotW / 2f
            val isSelected = bucket.stage == selectedStage
            val isMastered = bucket.stage == SrsScheduler.MASTERED_STAGE
            val barColor = when {
                isSelected && isMastered -> greenColor
                isSelected -> accentColor
                bucket.count == 0 -> trackColor
                isMastered -> greenColor.copy(alpha = 0.36f)
                else -> accentColor.copy(alpha = 0.30f)
            }
            val frac = if (bucket.count == 0) 0.06f else (bucket.count.toFloat() / maxWords.toFloat()).coerceIn(0.14f, 0.88f)
            val bh = chartH * frac
            drawRoundRect(
                color = barColor,
                topLeft = Offset(cx - barW / 2f, bottomY - bh),
                size = Size(barW, bh),
                cornerRadius = cornerR
            )
        }

        // 2. Smooth cubic-Bezier retention stability curve (0..7)
        if (buckets.size >= 2) {
            val points = buckets.mapIndexed { idx, bucket ->
                val cx = slotW * idx + slotW / 2f
                val pct = SrsScheduler.stageRetentionPercent(bucket.stage) / 100f
                val cy = padTop + chartH * (1f - pct)
                Offset(cx, cy)
            }

            val curvePath = Path().apply {
                moveTo(points[0].x, points[0].y)
                for (i in 0 until points.lastIndex) {
                    val p0 = points[i]
                    val p1 = points[i + 1]
                    val midX = (p0.x + p1.x) / 2f
                    cubicTo(midX, p0.y, midX, p1.y, p1.x, p1.y)
                }
            }

            val fillPath = Path().apply {
                addPath(curvePath)
                lineTo(points.last().x, bottomY)
                lineTo(points.first().x, bottomY)
                close()
            }

            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    colors = listOf(accentColor.copy(alpha = 0.14f), Color.Transparent),
                    startY = padTop,
                    endY = bottomY
                )
            )
            drawPath(
                path = curvePath,
                color = accentColor.copy(alpha = 0.90f),
                style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
            )

            // Crisp stage nodes along the smooth Bezier curve
            points.forEachIndexed { idx, pt ->
                val bucket = buckets[idx]
                val isSelected = bucket.stage == selectedStage
                val nodeColor = if (bucket.stage == SrsScheduler.MASTERED_STAGE) greenColor else accentColor
                if (isSelected) {
                    drawCircle(color = nodeColor.copy(alpha = 0.22f), radius = 9.dp.toPx(), center = pt)
                }
                if (isSelected || bucket.count > 0) {
                    drawCircle(color = cardBg, radius = (if (isSelected) 5.5f else 4f).dp.toPx(), center = pt)
                    drawCircle(color = nodeColor, radius = (if (isSelected) 3.8f else 2.6f).dp.toPx(), center = pt)
                } else {
                    drawCircle(color = gridColor, radius = 2.2.dp.toPx(), center = pt)
                }
            }
        }
    }
}

@Composable
private fun Upcoming7DaysBarChart(
    days: List<DayForecast>,
    selectedOffset: Int,
    onSelect: (Int) -> Unit
) {
    val colors = AppleTheme.colors
    val maxCount = (days.maxOfOrNull { it.count } ?: 1).coerceAtLeast(1)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(120.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        days.forEach { day ->
            val isSelected = day.dayOffset == selectedOffset
            val barFraction = if (day.count == 0) 0.06f else (day.count.toFloat() / maxCount.toFloat()).coerceIn(0.16f, 1f)
            val barColor = when {
                isSelected && day.dayOffset == 0 && day.count > 0 -> colors.orange
                isSelected -> colors.accent
                day.count == 0 -> colors.secondaryFill
                day.dayOffset == 0 -> colors.orange.copy(alpha = 0.45f)
                else -> colors.accent.copy(alpha = 0.34f)
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(AppleShapes.Card10)
                    .background(if (isSelected) colors.accent.copy(alpha = 0.08f) else Color.Transparent)
                    .clickable { onSelect(day.dayOffset) }
                    .padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Bottom
            ) {
                BasicText(
                    text = if (day.count > 0) "${day.count}" else "·",
                    maxLines = 1,
                    style = TextStyle(
                        color = if (isSelected) colors.accent else colors.secondaryLabel,
                        fontSize = 11.5.sp,
                        fontWeight = if (isSelected || day.count > 0) FontWeight.SemiBold else FontWeight.Normal
                    )
                )
                Spacer(Modifier.height(5.dp))
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Box(
                        modifier = Modifier
                            .width(18.dp)
                            .fillMaxHeight(barFraction)
                            .clip(AppleShapes.Pill)
                            .background(barColor)
                    )
                }
                Spacer(Modifier.height(6.dp))
                BasicText(
                    text = day.shortLabel,
                    maxLines = 1,
                    style = TextStyle(
                        color = if (isSelected) colors.accent else colors.secondaryLabel,
                        fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        textAlign = TextAlign.Center
                    )
                )
            }
        }
    }
}

@Composable
private fun Recent14DaysChart(
    days: List<DayActivity>,
    selectedIdx: Int,
    onSelect: (Int) -> Unit
) {
    val colors = AppleTheme.colors
    val maxCount = (days.maxOfOrNull { it.reviewedCount } ?: 1).coerceAtLeast(1)

    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(100.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            days.forEachIndexed { idx, day ->
                val isSelected = idx == selectedIdx
                val isToday = idx == days.lastIndex
                val frac = if (day.reviewedCount == 0) 0.10f else (day.reviewedCount.toFloat() / maxCount.toFloat()).coerceIn(0.20f, 1f)
                val tint = when {
                    day.reviewedCount == 0 -> colors.secondaryFill
                    isSelected -> colors.green
                    isToday -> colors.green.copy(alpha = 0.80f)
                    else -> colors.green.copy(alpha = 0.45f)
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(AppleShapes.Card10)
                        .clickable { onSelect(idx) }
                        .padding(vertical = 2.dp),
                    contentAlignment = Alignment.BottomCenter
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.76f)
                            .fillMaxHeight(frac)
                            .clip(AppleShapes.Pill)
                            .background(tint)
                    )
                }
            }
        }
        Spacer(Modifier.height(7.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            BasicText(
                text = days.firstOrNull()?.shortLabel.orEmpty(),
                style = TextStyle(color = colors.tertiaryLabel, fontSize = 11.sp)
            )
            BasicText(
                text = days.getOrNull(days.size / 2)?.shortLabel.orEmpty(),
                style = TextStyle(color = colors.tertiaryLabel, fontSize = 11.sp)
            )
            BasicText(
                text = "今天",
                style = TextStyle(color = colors.green, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
            )
        }
    }
}

@Composable
private fun CurveWordMiniRow(
    summary: VocabSummary,
    onClick: () -> Unit
) {
    val colors = AppleTheme.colors
    val shortDef = remember(summary.translation) {
        summary.translation.lines().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                BasicText(
                    text = summary.word,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = colors.label, fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.weight(1f, fill = false)
                )
                BasicText(
                    text = SrsScheduler.formatStatusBadge(summary),
                    maxLines = 1,
                    style = TextStyle(
                        color = if (summary.mastered) colors.green else colors.tertiaryLabel,
                        fontSize = 11.sp
                    )
                )
            }
            if (shortDef.isNotBlank()) {
                BasicText(
                    text = shortDef,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = TextStyle(color = colors.secondaryLabel, fontSize = 12.5.sp)
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Image(
            imageVector = AppleIcons.ChevronRight,
            contentDescription = null,
            colorFilter = ColorFilter.tint(colors.tertiaryLabel),
            modifier = Modifier.size(15.dp)
        )
    }
}
