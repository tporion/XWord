# XWord

> 刷 X (Twitter) 时的无感英语查词与沉浸式记忆伴侣（Android + LSPosed / Vector 模块）

在 X 推文中长按选中不认识的英文单词，点击工具栏「**查词**」即可在原页面弹出查词卡片——**自动抓取当前推文的完整原句**，离线毫秒级出释义，并排入艾宾浩斯遗忘曲线磁卡复习。

---

## 核心特性

- **无感查词 & 空间坐标原句抓取（Xposed / Vector Hook v4）**
  - 在 X 文本选中悬浮菜单注入「**查词**」入口。
  - 结合 `ActionMode.Callback2.onGetContentRect`、Framework 渲染缓冲（`StaticLayout` / `BoringLayout` / `TextView`）与 Jetpack Compose `SemanticsNode` 屏幕坐标，精准锁定当前选中推文原句，不会被下方回复同词干扰。
  - 自动过滤「显示更多 / Show more」等截断与 UI 杂项。
- **30 万+ 离线大词库 + X 高频词表**
  - 内置压缩离线词库（`307,163` 词条：26.1 万+ 单词 + 4.5 万+ 英文短语与固定搭配），并额外补充 X / AI / 科技 / 创业 / 社媒高频词（带 `X高频` 标签，如 `vibe coding`、`dogfooding`、`hallucination`、`enshittification` 等）。
  - 弹窗内置**上下文短语自动识别**：即使只选中单个词（如 `go` 或 `doubled`），也会自动提示一键切换为完整短语（`go out` / `double down`）。
  - 支持同句多词关联与轻点速查。
- **Apple 风格液态玻璃 UI & 艾宾浩斯磁卡复习**
  - 顶部大标题 + 底部悬浮液态玻璃（AGSL Liquid Glass）导航栏 + 原生 iOS 风格横向 Push 二级页面。
  - 首页二元滑动磁卡（左滑不认识本轮重现 / 右滑记住了按 SM-2 曲线安排间隔），支持单步弹性撤回与每日定量提醒。
- **多协议自定义 AI 语境解析 & 可选 AI TTS**
  - 支持完全自定义的 **OpenAI 兼容**、**Anthropic**、**Gemini 原生** 协议（支持自动拉取 `/models` 与连通性测试），结合推文语境解释熟词僻义与地道表达。
  - 支持可选 **AI TTS**（OpenAI `/v1/audio/speech` & Gemini 原生音频），默认仅用于例句朗读，配合 **LRU 本地音频缓存上限（30/50/100 MB / 不限）** 与一键清理。
- **AnkiDroid 直连同步 & 多格式导出**
  - 支持通过 AnkiDroid 公开 `FlashCardsContract` API 一键写入「XWord」牌组（自动去重）。
  - 支持导出纯单词（`.txt`，适配墨墨/欧路/百词斩）、Anki `.tsv`、`.csv` 和 Markdown 笔记。

---

## 环境要求

- Android 8.0+ (`minSdk = 26`, `targetSdk = 35`)
- 已 Root 设备（KernelSU / Magisk）+ **LSPosed** 或 **Vector** 框架（用于 X 内划词抓句；未激活模块时也可通过系统选中菜单「查词 / PROCESS_TEXT」单独查词）

---

## 安装与激活

1. 从 [Releases](../../releases) 下载最新的 `XWord-v*.apk` 并安装。
2. 打开 **Vector / LSPosed**，启用 **XWord** 模块，并在作用域中勾选 **X (`com.twitter.android`)**（及你希望支持的其他英文阅读 App）。
3. **强行停止 X 后重新打开**。
4. 在任意英文推文中长按选中单词，点击菜单中的「**查词**」即可使用。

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
