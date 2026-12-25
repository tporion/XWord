# XWord

> 刷 X (Twitter) 时的无感划词查词、原句收藏与艾宾浩斯磁卡复习工具（Android + LSPosed / Vector 模块）

在 X 推文中长按选中不认识的英文单词，点击工具栏「**查词**」即可在当前页面弹出释义卡片——**自动抓取该条推文的完整原句**，毫秒级离线查词，并按遗忘曲线安排每日复习。

[![Release](https://img.shields.io/github/v/release/tporion/XWord?style=flat-square)](https://github.com/tporion/XWord/releases/latest)
[![License](https://img.shields.io/github/license/tporion/XWord?style=flat-square)](LICENSE)

---

## 下载安装

前往 [Releases](https://github.com/tporion/XWord/releases/latest) 下载最新的 **`XWord-v0.4.8.apk`** 安装即可。

### 激活步骤
1. 安装 APK 后，打开 **LSPosed / Vector** 管理器，启用 **XWord** 模块。
2. 在作用域中勾选 **X (`com.twitter.android`)**（如需在其他英文阅读 App 中使用，也可一并勾选）。
3. **强行停止 X 并重新打开**，使 Hook 生效。
4. 在英文推文中长按选中单词，点击悬浮菜单中的「**查词**」即可弹窗查词并自动保存原句。

> 未激活 Xposed 模块时，也可通过系统文本选中菜单的「查词（PROCESS_TEXT）」进行单独查词。

---

## 核心特性

- **无感划词 & 空间坐标原句抓取**
  - 在 X 文本选中悬浮菜单注入「**查词**」入口。
  - 结合 `ActionMode.Callback2.onGetContentRect`、Framework 渲染缓冲（`StaticLayout` / `BoringLayout` / `TextView`）与 Jetpack Compose `SemanticsNode` 屏幕坐标，精准锁定当前选中推文的完整原句，不会被下方回复中的相同单词干扰。
  - 自动清洗推文中的纯装饰性 Emoji、特殊符号、URL 链接以及「显示更多 / Show more」等界面杂项，保留干净易读的原句文本。

- **30 万+ 离线大词库 & 例句点词即查**
  - 内置压缩离线词库（`307,163` 词条：26.1 万+ 英文单词 + 4.5 万+ 短语与固定搭配），并额外收录 X / AI / 科技 / 创业 / 社媒高频词（带 `X高频` 标签，如 `vibe coding`、`dogfooding`、`hallucination`、`enshittification` 等）。
  - 弹窗自动识别上下文短语：即使只选中单个词（如 `go` 或 `doubled`），也会提示一键切换为完整短语（如 `go out` / `double down`）。
  - 弹窗内**轻点例句中的任意英文单词即可原地切词**并关联到同一例句，释义区锁定高度，连续点查稳固不跳动。

- **免费免配置的自然神经语音（Edge Neural TTS）**
  - 内置微软 Edge 神经语音（5 款美式/英式男女声精选音色），**无需任何 API Key**，单词与例句统一自然人声朗读。
  - 支持后台静默预缓存、三态按钮反馈（`朗读` / `合成中…` / `停止`）、单飞防重入、**LRU 本地音频缓存上限（30 / 50 / 100 MB / 不限）**与一键清理。
  - 断网或服务波动时自动回退至词典真人音频与系统离线 TTS。

- **Apple 风格液态玻璃 UI、预测性返回 & 艾宾浩斯磁卡复习**
  - 大标题布局、AGSL 实时液态玻璃悬浮底栏、iOS 风格横向 Push 二级页面，以及 Android 14+ 原生圆角预测性返回手势。
  - 首页二元滑动磁卡（左滑「不认识」本轮重现 / 右滑「记住了」按 SM-2 曲线安排间隔），支持单步弹性撤回与每日定量提醒。

- **多协议自定义 AI 语境解析**
  - 纯自定义配置，支持 **OpenAI 兼容**、**Anthropic** 与 **Gemini 原生** 协议（支持自动拉取模型列表与连通性测试），结合推文语境解释熟词僻义与地道表达。

- **AnkiDroid 直连同步、多格式导出 & 在线检查更新**
  - 通过 AnkiDroid 公开 `FlashCardsContract` API 一键写入「XWord」牌组（自动跳过重复词），卡片内置高亮例句、AI 解析与笔记。
  - 同时支持导出纯单词（`.txt`，适配墨墨 / 欧路 / 百词斩）、Anki `.tsv`、`.csv` 和 Markdown 笔记。
  - 内置「设置 → 关于 XWord → 检查更新」，直连 GitHub Releases 检查新版本并可一键下载 APK 或跳转发布页。

---

## 环境要求

- Android 8.0+（`minSdk = 26`，`targetSdk = 35`）
- Root 环境（KernelSU / Magisk）+ **LSPosed** 或 **Vector** 框架

---

## 从源码构建

```bash
git clone https://github.com/tporion/XWord.git
cd XWord
./gradlew assembleRelease --no-daemon
```

构建产物位于 `app/build/outputs/apk/release/app-release.apk`。

---

## 开源致谢

- [skywind3000/ECDICT](https://github.com/skywind3000/ECDICT) (MIT) — 离线英汉词典基础数据
- [Kyant0/AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) (Apache-2.0) — 液态玻璃折射与连续圆角组件
- [XposedBridge API](https://github.com/rovo89/XposedBridge) (Apache-2.0) — 模块 Hook 接口
- [AnkiDroid](https://github.com/ankidroid/Anki-Android) — 公开 `FlashCardsContract` 数据同步接口规范

详细第三方许可说明见 [NOTICE](NOTICE)。本项目以 [MIT License](LICENSE) 开源。

> 说明：本项目在设计与开发过程中借助 **Google Gemini** 辅助完成代码编写与问题排查。
