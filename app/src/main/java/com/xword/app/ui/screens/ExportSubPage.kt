package com.xword.app.ui.screens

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.shapes.Capsule
import com.xword.app.data.VocabStats
import com.xword.app.ui.apple.AppleCard
import com.xword.app.ui.apple.AppleHairlineDivider
import com.xword.app.ui.apple.AppleSectionHeader
import com.xword.app.ui.apple.AppleSubPageScaffold
import com.xword.app.ui.apple.AppleSwitch
import com.xword.app.ui.apple.AppleTheme
import com.xword.app.util.AnkiDroidSync
import com.xword.app.util.ExportFormat

@Composable
fun ExportSubPage(
    stats: VocabStats,
    onlyLearning: Boolean,
    importingBackup: Boolean,
    onOnlyLearningChange: (Boolean) -> Unit,
    onExportJsonBackup: () -> Unit,
    onImportJsonBackup: () -> Unit,
    onSyncAnkiDroid: () -> Unit,
    onExport: (format: ExportFormat, asFile: Boolean) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val colors = AppleTheme.colors
    val ankiInstalled = remember { AnkiDroidSync.isAnkiDroidAvailable(context) }
    val formats = listOf(
        Triple(ExportFormat.PLAIN_WORDS, "纯单词列表 (.txt)", "墨墨背单词 / 欧路词典 / 百词斩"),
        Triple(ExportFormat.ANKI_TSV, "AnkiDroid 卡片 (.tsv)", "含全部例句高亮与 AI 解析"),
        Triple(ExportFormat.CSV, "Excel / Notion 表格 (.csv)", "UTF-8 BOM，含音标与多条例句"),
        Triple(ExportFormat.MARKDOWN, "Markdown 笔记 (.md)", "Obsidian / Notion 排版友好")
    )

    AppleSubPageScaffold(title = "备份与导出", backLabel = "设置", onBack = onBack) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Complete Lossless JSON Backup & Restore (always full wordbook + SRS stages + review history, zero secrets)
            Column {
                AppleSectionHeader(title = "完整备份与恢复（换机 / 重装不丢进度）")
                AppleCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        BasicText(
                            text = "XWord 完整备份 (.json)",
                            style = TextStyle(color = colors.label, fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
                        )
                        Spacer(Modifier.height(3.dp))
                        BasicText(
                            text = "包含全部 ${stats.total} 词、关联例句、笔记、遗忘曲线阶段与打卡记录（不包含 API Key 等隐私配置）。导入时智能合并，不覆盖已有更高进度。",
                            style = TextStyle(color = colors.secondaryLabel, fontSize = 12.sp, lineHeight = 17.sp)
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                modifier = Modifier
                                    .clip(Capsule())
                                    .background(colors.accent)
                                    .clickable(onClick = onExportJsonBackup)
                                    .padding(horizontal = 15.dp, vertical = 8.dp)
                            ) {
                                BasicText(
                                    text = "导出备份",
                                    style = TextStyle(color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(Capsule())
                                    .background(colors.secondaryFill)
                                    .clickable(enabled = !importingBackup, onClick = onImportJsonBackup)
                                    .padding(horizontal = 15.dp, vertical = 8.dp)
                            ) {
                                BasicText(
                                    text = if (importingBackup) "正在恢复..." else "从文件恢复",
                                    style = TextStyle(color = colors.label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                )
                            }
                        }
                    }
                }
            }

            // Export scope switch (applies to Anki & third-party formats below)
            AppleCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOnlyLearningChange(!onlyLearning) }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        BasicText(
                            text = "仅导出待复习生词",
                            style = TextStyle(color = colors.label, fontSize = 15.5.sp)
                        )
                        BasicText(
                            text = if (onlyLearning) "下方导出将包含 ${stats.learning} 个待复习词" else "下方导出将包含全部 ${stats.total} 词",
                            style = TextStyle(color = colors.secondaryLabel, fontSize = 12.sp)
                        )
                    }
                    AppleSwitch(checked = onlyLearning, onCheckedChange = onOnlyLearningChange)
                }
            }

            // One-tap direct AnkiDroid API sync card
            Column {
                AppleSectionHeader(title = "AnkiDroid 直连")
                AppleCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            BasicText(
                                text = "一键同步到 AnkiDroid",
                                style = TextStyle(color = colors.label, fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
                            )
                            Spacer(Modifier.height(2.dp))
                            BasicText(
                                text = if (ankiInstalled) {
                                    "直接写入「XWord」牌组（含高亮例句与 AI 解析，自动跳过已存在单词）"
                                } else {
                                    "未检测到 AnkiDroid；安装后可免导文件直接制卡"
                                },
                                style = TextStyle(color = colors.secondaryLabel, fontSize = 12.sp, lineHeight = 17.sp)
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Box(
                            modifier = Modifier
                                .clip(Capsule())
                                .background(
                                    if (ankiInstalled) colors.accent
                                    else colors.secondaryFill
                                )
                                .clickable(onClick = onSyncAnkiDroid)
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            BasicText(
                                text = "一键同步",
                                style = TextStyle(
                                    color = if (ankiInstalled) Color.White else colors.secondaryLabel,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            )
                        }
                    }
                }
            }

            Column {
                AppleSectionHeader(title = "导出格式（可直接分享文件或复制）")
                AppleCard(modifier = Modifier.fillMaxWidth()) {
                    formats.forEachIndexed { idx, (fmt, title, sub) ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 13.dp)
                        ) {
                            BasicText(
                                text = title,
                                style = TextStyle(color = colors.label, fontSize = 15.5.sp, fontWeight = FontWeight.Medium)
                            )
                            Spacer(Modifier.height(2.dp))
                            BasicText(
                                text = sub,
                                style = TextStyle(color = colors.secondaryLabel, fontSize = 12.sp)
                            )
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(
                                    modifier = Modifier
                                        .clip(Capsule())
                                        .background(colors.accent.copy(alpha = 0.14f))
                                        .clickable { onExport(fmt, true) }
                                        .padding(horizontal = 14.dp, vertical = 7.dp)
                                ) {
                                    BasicText(
                                        text = "分享文件",
                                        style = TextStyle(color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(Capsule())
                                        .background(colors.secondaryFill)
                                        .clickable { onExport(fmt, false) }
                                        .padding(horizontal = 14.dp, vertical = 7.dp)
                                ) {
                                    BasicText(
                                        text = "复制内容",
                                        style = TextStyle(color = colors.label, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                                    )
                                }
                            }
                        }
                        if (idx < formats.lastIndex) AppleHairlineDivider()
                    }
                }
            }
        }
    }
}
