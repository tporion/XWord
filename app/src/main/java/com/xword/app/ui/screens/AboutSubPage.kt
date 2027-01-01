package com.xword.app.ui.screens

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.shapes.Capsule
import com.kyant.shapes.RoundedRectangle
import com.xword.app.BuildConfig
import com.xword.app.R
import com.xword.app.ui.apple.AppleCard
import com.xword.app.ui.apple.AppleHairlineDivider
import com.xword.app.ui.apple.AppleIcons
import com.xword.app.ui.apple.AppleSectionHeader
import com.xword.app.ui.apple.AppleSubPageScaffold
import com.xword.app.ui.apple.AppleTheme
import com.xword.app.util.AppUpdateChecker
import kotlinx.coroutines.launch

private sealed interface UpdateCheckUiState {
    data class Available(val info: AppUpdateChecker.ReleaseInfo) : UpdateCheckUiState
    data object UpToDate : UpdateCheckUiState
    data class Error(val message: String) : UpdateCheckUiState
}

@Composable
fun AboutSubPage(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = AppleTheme.colors
    val currentVersion = BuildConfig.VERSION_NAME

    var checking by remember { mutableStateOf(false) }
    var resultState by remember { mutableStateOf<UpdateCheckUiState?>(null) }
    var lastResult by remember { mutableStateOf<UpdateCheckUiState>(UpdateCheckUiState.UpToDate) }

    fun runUpdateCheck() {
        if (checking) return
        checking = true
        scope.launch {
            val res = AppUpdateChecker.checkLatestRelease(currentVersion)
            checking = false
            val next = res.fold(
                onSuccess = { info ->
                    if (info.hasUpdate) UpdateCheckUiState.Available(info)
                    else UpdateCheckUiState.UpToDate
                },
                onFailure = { err ->
                    UpdateCheckUiState.Error(err.message ?: "检查更新失败")
                }
            )
            lastResult = next
            resultState = next
        }
    }

    AppleSubPageScaffold(title = "关于 XWord", backLabel = "设置", onBack = onBack) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            // Hero card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val iconShape = RoundedRectangle(18.dp)
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .shadow(
                            elevation = if (colors.isDark) 4.dp else 14.dp,
                            shape = iconShape,
                            ambientColor = Color.Black.copy(alpha = 0.14f),
                            spotColor = Color.Black.copy(alpha = 0.14f)
                        )
                        .clip(iconShape)
                        .background(
                            Brush.linearGradient(
                                listOf(Color.White, Color(0xFFECEEF4))
                            )
                        )
                        .border(0.6.dp, Color.Black.copy(alpha = 0.06f), iconShape),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(R.drawable.ic_launcher_fg),
                        contentDescription = "XWord 图标",
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Spacer(Modifier.height(14.dp))

                BasicText(
                    text = "XWord",
                    style = TextStyle(
                        color = colors.label,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.4).sp
                    )
                )
                Spacer(Modifier.height(4.dp))
                BasicText(
                    text = "版本 v$currentVersion",
                    style = TextStyle(color = colors.secondaryLabel, fontSize = 13.5.sp)
                )
                Spacer(Modifier.height(4.dp))
                BasicText(
                    text = "刷 X 划词查词、原句收藏与艾宾浩斯复习",
                    style = TextStyle(color = colors.tertiaryLabel, fontSize = 12.5.sp)
                )
            }

            // Version update card
            Column {
                AppleSectionHeader(title = "版本更新")
                AppleCard(modifier = Modifier.fillMaxWidth().animateContentSize()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !checking) { runUpdateCheck() }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BasicText(
                            text = "检查更新",
                            style = TextStyle(
                                color = if (checking) colors.secondaryLabel else colors.label,
                                fontSize = 15.5.sp
                            ),
                            modifier = Modifier.weight(1f)
                        )
                        BasicText(
                            text = if (checking) "检查中…" else "v$currentVersion",
                            style = TextStyle(color = colors.secondaryLabel, fontSize = 14.sp),
                            modifier = Modifier.padding(end = 6.dp)
                        )
                        Image(
                            imageVector = AppleIcons.ChevronRight,
                            contentDescription = null,
                            colorFilter = ColorFilter.tint(colors.tertiaryLabel),
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    AnimatedVisibility(
                        visible = resultState != null,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        val state = resultState ?: lastResult
                        Column(modifier = Modifier.fillMaxWidth()) {
                            AppleHairlineDivider()
                            when (state) {
                                is UpdateCheckUiState.Available -> {
                                    val info = state.info
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Box(
                                                modifier = Modifier
                                                    .size(8.dp)
                                                    .clip(CircleShape)
                                                    .background(colors.green)
                                            )
                                            Spacer(Modifier.width(7.dp))
                                            BasicText(
                                                text = "发现新版本 ${info.tagName}",
                                                style = TextStyle(
                                                    color = colors.green,
                                                    fontSize = 14.5.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            )
                                        }
                                        val notes = info.body.trim().take(360)
                                        if (notes.isNotEmpty()) {
                                            BasicText(
                                                text = notes,
                                                style = TextStyle(
                                                    color = colors.secondaryLabel,
                                                    fontSize = 12.5.sp,
                                                    lineHeight = 18.sp
                                                )
                                            )
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(Capsule())
                                                    .background(colors.accent)
                                                    .clickable {
                                                        openExternalUrl(context, info.apkDownloadUrl ?: info.htmlUrl)
                                                    }
                                                    .padding(vertical = 10.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                BasicText(
                                                    text = "直接下载 APK",
                                                    style = TextStyle(
                                                        color = Color.White,
                                                        fontSize = 13.5.sp,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                )
                                            }
                                            Box(
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .clip(Capsule())
                                                    .background(colors.secondaryFill)
                                                    .clickable { openExternalUrl(context, info.htmlUrl) }
                                                    .padding(vertical = 10.dp),
                                                contentAlignment = Alignment.Center
                                            ) {
                                                BasicText(
                                                    text = "前往发布页",
                                                    style = TextStyle(
                                                        color = colors.label,
                                                        fontSize = 13.5.sp,
                                                        fontWeight = FontWeight.Medium
                                                    )
                                                )
                                            }
                                        }
                                    }
                                }

                                UpdateCheckUiState.UpToDate -> {
                                    BasicText(
                                        text = "当前已是最新版本（v$currentVersion）",
                                        style = TextStyle(
                                            color = colors.green,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Medium
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 12.dp)
                                    )
                                }

                                is UpdateCheckUiState.Error -> {
                                    BasicText(
                                        text = state.message,
                                        style = TextStyle(
                                            color = colors.red,
                                            fontSize = 13.sp,
                                            lineHeight = 18.sp
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 12.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Open source & project links
            Column {
                AppleSectionHeader(title = "开源与项目")
                AppleCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { openExternalUrl(context, AppUpdateChecker.REPO_URL) }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BasicText(
                            text = "GitHub 主页",
                            style = TextStyle(color = colors.label, fontSize = 15.5.sp),
                            modifier = Modifier.weight(1f)
                        )
                        BasicText(
                            text = "${AppUpdateChecker.REPO_OWNER}/${AppUpdateChecker.REPO_NAME}",
                            style = TextStyle(color = colors.secondaryLabel, fontSize = 14.sp),
                            modifier = Modifier.padding(end = 6.dp)
                        )
                        Image(
                            imageVector = AppleIcons.ChevronRight,
                            contentDescription = null,
                            colorFilter = ColorFilter.tint(colors.tertiaryLabel),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    AppleHairlineDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { openExternalUrl(context, AppUpdateChecker.RELEASES_URL) }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BasicText(
                            text = "版本发布记录",
                            style = TextStyle(color = colors.label, fontSize = 15.5.sp),
                            modifier = Modifier.weight(1f)
                        )
                        BasicText(
                            text = "Releases",
                            style = TextStyle(color = colors.secondaryLabel, fontSize = 14.sp),
                            modifier = Modifier.padding(end = 6.dp)
                        )
                        Image(
                            imageVector = AppleIcons.ChevronRight,
                            contentDescription = null,
                            colorFilter = ColorFilter.tint(colors.tertiaryLabel),
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    AppleHairlineDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BasicText(
                            text = "开源协议",
                            style = TextStyle(color = colors.label, fontSize = 15.5.sp),
                            modifier = Modifier.weight(1f)
                        )
                        BasicText(
                            text = "MIT License",
                            style = TextStyle(color = colors.secondaryLabel, fontSize = 14.sp)
                        )
                    }
                }
            }
        }
    }
}

private fun openExternalUrl(context: Context, url: String) {
    if (!AppUpdateChecker.isTrustedReleaseUrl(url)) {
        Toast.makeText(context, "链接地址未通过安全校验", Toast.LENGTH_SHORT).show()
        return
    }
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Throwable) {
        Toast.makeText(context, "未找到可用浏览器打开链接", Toast.LENGTH_SHORT).show()
    }
}
