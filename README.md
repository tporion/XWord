# XWord

在 X（Twitter）里遇到不认识的英文词，长按点一下「查词」，原句和释义直接弹出来，顺手收进词本，之后每天按遗忘曲线刷几张卡片记住。

[![Release](https://img.shields.io/github/v/release/tporion/XWord?style=flat-square)](https://github.com/tporion/XWord/releases/latest)
[![License](https://img.shields.io/github/license/tporion/XWord?style=flat-square)](LICENSE)

---

## 它能做什么

- **查词顺带存原句**：在 X 中选中英文单词或短语点「查词」，自动识别并清理当前这一句英文（支持过滤双语翻译插件的中文行、Emoji 和链接），并智能拦截误划的非英文、链接、`@用户`、`#标签` 和长句。句子里还有其他生词？直接在弹窗里点那个词就能原地切过去。
- **离线 30 万词库**：内置压缩词库（`307,163` 词条），断网秒查；额外补充了一批 X / AI / 科技圈常用词（带 `X高频` 标签），支持常见拉丁重音外来词（如 `café`、`naïve`）和句中短语提示。
- **例句双引擎翻译**：单词详情页支持免配置谷歌翻译和 AI 翻译（已配置 AI 服务时可一键切换对比），译文永久保存在本地，查看和离线复习无需重复请求。
- **自然人声朗读**：内置微软 Edge 神经语音（5 款美音/英音，无需填 Key），单词和例句统一朗读并支持音频缓存上限管理；断网时回退到词典音频或系统 TTS。
- **磁卡复习与记忆曲线**：首页左滑「不认识」本轮重现，右滑「记住了」按艾宾浩斯间隔排期；可查看记忆分布、未来 7 天排期和近 14 天打卡，也有不影响排期的「自由巩固」模式。
- **词本管理与备份**：按日期和月份归档、一键遮挡释义、长按多选批量管理（标为掌握 / 删除可撤销）、离线联想搜索，以及含例句译文与复习进度的 `.json` 完整备份恢复。
- **统一的 AI 服务与 Anki**：在「设置 → AI 服务」中可分别独立保存 OpenAI 兼容 / Anthropic / Gemini 三种协议配置，用于语境解析和例句翻译；可直连 AnkiDroid 同步牌组，或导出 `.txt` / `.tsv` / `.csv` / `.md`。

---

## 下载与激活

1. 前往 [Releases](https://github.com/tporion/XWord/releases/latest) 下载最新的 **`XWord-v0.5.2.2.apk`** 并安装。
2. 打开 **LSPosed / Vector**，启用 **XWord** 模块。
3. 在作用域中勾选 **X（`com.twitter.android`）**，按需也可勾选其他英文应用。
4. **强行停止 X 并重新打开**，使 Hook 生效。

> 未激活模块时，也可以通过系统选中文本菜单里的「查词」单独查词（但不含自动抓取原句）。

**环境要求**：Android 8.0+ · Root（KernelSU / Magisk）+ LSPosed / Vector

---

## 本地构建

```bash
git clone https://github.com/tporion/XWord.git
cd XWord
./gradlew assembleRelease --no-daemon
```

产物位于 `app/build/outputs/apk/release/app-release.apk`。

---

## 致谢与协议

- [skywind3000/ECDICT](https://github.com/skywind3000/ECDICT) (MIT) — 基础英汉词库
- [Kyant0/AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) (Apache-2.0) — 液态玻璃与连续圆角组件
- [XposedBridge API](https://github.com/rovo89/XposedBridge) (Apache-2.0) — Hook 接口
- [AnkiDroid](https://github.com/ankidroid/Anki-Android) — `FlashCardsContract` 同步接口

第三方许可详情见 [NOTICE](NOTICE)。本项目基于 [MIT License](LICENSE) 开源。
