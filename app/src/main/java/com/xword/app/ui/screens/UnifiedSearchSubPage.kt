package com.xword.app.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xword.app.XWordApp
import com.xword.app.data.DictEntry
import com.xword.app.data.SrsScheduler
import com.xword.app.data.VocabSummary
import com.xword.app.data.WordbookOrganizer
import com.xword.app.ui.apple.AppleDimens
import com.xword.app.ui.apple.AppleGroupedRowContainer
import com.xword.app.ui.apple.AppleHairlineDivider
import com.xword.app.ui.apple.AppleIcons
import com.xword.app.ui.apple.AppleSectionHeader
import com.xword.app.ui.apple.AppleShapes
import com.xword.app.ui.apple.AppleTheme
import com.xword.app.ui.apple.appleRowPosition
import com.xword.app.util.TextSanitizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

@Composable
fun UnifiedSearchSubPage(
    allSummaries: List<VocabSummary>,
    onBack: () -> Unit,
    onLookupDictionary: (String) -> Unit,
    onSelectSavedWord: (VocabSummary) -> Unit
) {
    val colors = AppleTheme.colors
    val app = XWordApp.instance
    val queryState = rememberTextFieldState()
    val query = queryState.text.toString()
    val lookupValidation = remember(query) { TextSanitizer.validateEnglishLookupQuery(query) }

    // Background ranked search over 5,000+ lightweight VocabSummaries (never blocks Main thread)
    var savedMatches by remember { mutableStateOf(allSummaries.take(12)) }
    LaunchedEffect(query, allSummaries) {
        val q = query.trim()
        if (q.isEmpty()) {
            savedMatches = allSummaries.take(12)
            return@LaunchedEffect
        }
        delay(100L)
        savedMatches = withContext(Dispatchers.Default) {
            WordbookOrganizer.searchSummaries(allSummaries, q, limit = 200)
        }
    }

    // Real-time B-tree indexed offline 307k dictionary prefix suggestions (debounced 120ms on IO)
    var dictSuggestions by remember { mutableStateOf<List<DictEntry>>(emptyList()) }
    LaunchedEffect(query) {
        if (!lookupValidation.isValid || lookupValidation.cleanedWord.length < 2) {
            dictSuggestions = emptyList()
            return@LaunchedEffect
        }
        val cleanQ = lookupValidation.cleanedWord
        delay(120L)
        dictSuggestions = withContext(Dispatchers.IO) {
            app.offlineDict.suggestPrefix(cleanQ, limit = 6)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding()
    ) {
        // Inline iOS search bar header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = AppleDimens.ScreenHorizontalPadding, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
                    .clip(AppleShapes.Card12)
                    .background(colors.secondaryFill)
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Image(
                    imageVector = AppleIcons.Search,
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(colors.secondaryLabel),
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(8.dp))
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (query.isEmpty()) {
                        BasicText(
                            text = "搜索词本或查 30 万离线词库...",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(color = colors.tertiaryLabel, fontSize = 15.sp)
                        )
                    }
                    BasicTextField(
                        state = queryState,
                        lineLimits = TextFieldLineLimits.SingleLine,
                        textStyle = TextStyle(color = colors.label, fontSize = 15.sp),
                        cursorBrush = SolidColor(colors.accent),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (query.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(19.dp)
                            .clip(CircleShape)
                            .background(colors.tertiaryLabel.copy(alpha = 0.4f))
                            .clickable { queryState.clearText() },
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            imageVector = AppleIcons.Close,
                            contentDescription = "清除",
                            colorFilter = ColorFilter.tint(Color.White),
                            modifier = Modifier.size(11.dp)
                        )
                    }
                }
            }

            BasicText(
                text = "取消",
                style = TextStyle(color = colors.accent, fontSize = 16.sp, fontWeight = FontWeight.Medium),
                modifier = Modifier
                    .clickable(onClick = onBack)
                    .padding(horizontal = 4.dp, vertical = 6.dp)
            )
        }

        AppleHairlineDivider(startIndent = 0.dp)

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = AppleDimens.ScreenHorizontalPadding,
                end = AppleDimens.ScreenHorizontalPadding,
                top = 14.dp,
                bottom = 28.dp
            )
        ) {
            if (lookupValidation.isValid) {
                val cleanLookup = lookupValidation.cleanedWord
                item(key = "lookup_cta") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 12.dp)
                            .clip(AppleShapes.Pill)
                            .background(colors.accent)
                            .clickable { onLookupDictionary(cleanLookup) }
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        BasicText(
                            text = "在词典中查询「$cleanLookup」",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = TextStyle(color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        )
                    }
                }
            }

            if (dictSuggestions.isNotEmpty()) {
                item(key = "dict_hdr") {
                    AppleSectionHeader(title = "离线词库联想")
                }
                itemsIndexed(
                    items = dictSuggestions,
                    key = { _, d -> "dict_${d.word}" }
                ) { idx, dictItem ->
                    val shortDef = remember(dictItem.translation) {
                        dictItem.translation.lines().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
                    }
                    AppleGroupedRowContainer(
                        position = appleRowPosition(idx, dictSuggestions.size),
                        dividerIndent = 16.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onLookupDictionary(dictItem.word) }
                                .padding(horizontal = 16.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    BasicText(
                                        text = dictItem.word,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = TextStyle(
                                            color = colors.label,
                                            fontSize = 16.sp,
                                            fontWeight = FontWeight.SemiBold
                                        ),
                                        modifier = Modifier.weight(1f, fill = false)
                                    )
                                    if (dictItem.phonetic.isNotBlank()) {
                                        BasicText(
                                            text = "/${dictItem.phonetic}/",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            style = TextStyle(color = colors.tertiaryLabel, fontSize = 12.sp)
                                        )
                                    }
                                }
                                if (shortDef.isNotBlank()) {
                                    BasicText(
                                        text = shortDef,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp)
                                    )
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            BasicText(
                                text = "查词",
                                maxLines = 1,
                                style = TextStyle(color = colors.accent, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                            )
                        }
                    }
                }
                item(key = "dict_gap") {
                    Spacer(Modifier.height(14.dp))
                }
            }

            if (savedMatches.isNotEmpty()) {
                item(key = "saved_hdr") {
                    AppleSectionHeader(
                        title = if (query.isBlank()) "最近收录" else "词本匹配 (${savedMatches.size})"
                    )
                }
                itemsIndexed(
                    items = savedMatches,
                    key = { _, s -> "saved_${s.id}" }
                ) { idx, summary ->
                    val shortDef = remember(summary.translation) {
                        summary.translation.lines().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
                    }
                    AppleGroupedRowContainer(
                        position = appleRowPosition(idx, savedMatches.size),
                        dividerIndent = 16.dp
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onSelectSavedWord(summary) }
                                .padding(horizontal = 16.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                BasicText(
                                    text = summary.word,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = TextStyle(
                                        color = colors.label,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                )
                                BasicText(
                                    text = shortDef.ifBlank { "查看详情" },
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = TextStyle(color = colors.secondaryLabel, fontSize = 13.sp)
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            BasicText(
                                text = SrsScheduler.formatStatusBadge(summary),
                                maxLines = 1,
                                style = TextStyle(
                                    color = if (summary.mastered) colors.green else colors.tertiaryLabel,
                                    fontSize = 11.5.sp
                                )
                            )
                        }
                    }
                }
            }
        }
    }
}
