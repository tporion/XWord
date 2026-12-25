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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.xword.app.XWordApp
import com.xword.app.data.VocabStats
import com.xword.app.ui.apple.AppleCard
import com.xword.app.ui.apple.AppleHairlineDivider
import com.xword.app.ui.apple.AppleIcons
import com.xword.app.ui.apple.AppleSectionHeader
import com.xword.app.ui.apple.AppleSwitch
import com.xword.app.ui.apple.AppleTheme
import com.xword.app.xposed.XWordHookStatus

/**
 * Tab 3: Clean Apple System Settings Page.
 * Every detail row pushes smoothly into a native full-screen Apple secondary page.
 */
@Composable
fun SettingsScreen(
    hookActive: Boolean,
    stats: VocabStats,
    dailyLimit: Int,
    reminderEnabled: Boolean,
    reminderTimeLabel: String,
    pronunciationLabel: String,
    aiStatusLabel: String,
    onOpenDailyLimit: () -> Unit,
    onToggleReminder: (Boolean) -> Unit,
    onOpenReminderTime: () -> Unit,
    onOpenPronunciation: () -> Unit,
    onOpenModuleInfo: () -> Unit,
    onOpenAiConfig: () -> Unit,
    onOpenExport: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = AppleTheme.colors
    val prefs = XWordApp.instance.prefs

    var autoSave by remember { mutableStateOf(prefs.autoSaveOnLookup) }
    var autoSpeak by remember { mutableStateOf(prefs.autoSpeakOnLookup) }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 14.dp,
            bottom = 120.dp
        ),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item(key = "title") {
            BasicText(
                text = "设置",
                style = TextStyle(
                    color = colors.label,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.6).sp
                ),
                modifier = Modifier.padding(horizontal = 4.dp)
            )
        }

        // Group 1: Learning & Reminder
        item(key = "learning_group") {
            Column {
                AppleSectionHeader(title = "学习与提醒")
                AppleCard(modifier = Modifier.fillMaxWidth()) {
                    SettingsNavRow(
                        title = "每日复习量",
                        trailingValue = if (dailyLimit <= 0) "不限" else "$dailyLimit 词/天",
                        onClick = onOpenDailyLimit
                    )
                    AppleHairlineDivider()
                    SettingsSwitchRow(
                        title = "每日复习提醒",
                        subtitle = "有到期生词时定时推送轻量提醒",
                        checked = reminderEnabled,
                        onCheckedChange = onToggleReminder
                    )
                    if (reminderEnabled) {
                        AppleHairlineDivider()
                        SettingsNavRow(
                            title = "提醒时间",
                            trailingValue = reminderTimeLabel,
                            onClick = onOpenReminderTime
                        )
                    }
                }
            }
        }

        // Group 2: Audio & Lookup
        item(key = "audio_group") {
            Column {
                AppleSectionHeader(title = "朗读与查词")
                AppleCard(modifier = Modifier.fillMaxWidth()) {
                    SettingsNavRow(
                        title = "朗读与发音",
                        trailingValue = pronunciationLabel,
                        onClick = onOpenPronunciation
                    )
                    AppleHairlineDivider()
                    SettingsSwitchRow(
                        title = "查词时自动收录",
                        subtitle = "自动保存单词、关联例句并去重",
                        checked = autoSave,
                        onCheckedChange = {
                            autoSave = it
                            prefs.autoSaveOnLookup = it
                        }
                    )
                    AppleHairlineDivider()
                    SettingsSwitchRow(
                        title = "弹窗查词时自动发音",
                        subtitle = "查词卡片弹出后自动播放英语读音",
                        checked = autoSpeak,
                        onCheckedChange = {
                            autoSpeak = it
                            prefs.autoSpeakOnLookup = it
                        }
                    )
                }
            }
        }

        // Group 3: Module & Extensions
        item(key = "extensions_group") {
            Column {
                AppleSectionHeader(title = "模块与扩展")
                AppleCard(modifier = Modifier.fillMaxWidth()) {
                    SettingsNavRow(
                        title = "Vector / LSPosed 模块",
                        trailingValue = if (hookActive) "已激活 v${XWordHookStatus.hookVersion()}" else "未激活",
                        trailingDotColor = if (hookActive) colors.green else colors.orange,
                        onClick = onOpenModuleInfo
                    )
                    AppleHairlineDivider()
                    SettingsNavRow(
                        title = "AI 语境解析",
                        trailingValue = aiStatusLabel,
                        onClick = onOpenAiConfig
                    )
                    AppleHairlineDivider()
                    SettingsNavRow(
                        title = "导出生词本",
                        trailingValue = "${stats.total} 词",
                        onClick = onOpenExport
                    )
                }
            }
        }

        item(key = "footer_version") {
            BasicText(
                text = "XWord v0.4.2",
                style = TextStyle(color = colors.tertiaryLabel, fontSize = 12.sp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .padding(horizontal = 8.dp)
            )
        }
    }
}

@Composable
private fun SettingsNavRow(
    title: String,
    trailingValue: String,
    trailingDotColor: Color? = null,
    onClick: () -> Unit
) {
    val colors = AppleTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BasicText(
            text = title,
            style = TextStyle(color = colors.label, fontSize = 15.5.sp),
            modifier = Modifier.weight(1f)
        )
        if (trailingDotColor != null) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(trailingDotColor)
            )
            Spacer(Modifier.width(6.dp))
        }
        BasicText(
            text = trailingValue,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(color = colors.secondaryLabel, fontSize = 14.sp),
            modifier = Modifier.padding(start = 8.dp)
        )
        Spacer(Modifier.width(6.dp))
        Image(
            imageVector = AppleIcons.ChevronRight,
            contentDescription = null,
            colorFilter = ColorFilter.tint(colors.tertiaryLabel),
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = AppleTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            BasicText(
                text = title,
                style = TextStyle(color = colors.label, fontSize = 15.5.sp)
            )
            Spacer(Modifier.height(2.dp))
            BasicText(
                text = subtitle,
                style = TextStyle(color = colors.secondaryLabel, fontSize = 12.sp)
            )
        }
        Spacer(Modifier.width(12.dp))
        AppleSwitch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
