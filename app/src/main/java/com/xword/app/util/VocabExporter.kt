package com.xword.app.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.core.content.FileProvider
import com.xword.app.data.VocabEntry
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class ExportFormat(val ext: String, val mime: String, val label: String) {
    PLAIN_WORDS("txt", "text/plain", "纯单词列表 (墨墨/欧路/百词斩)"),
    ANKI_TSV("tsv", "text/tab-separated-values", "AnkiDroid 制表符卡片 (.tsv)"),
    CSV("csv", "text/csv", "Excel / Notion 表格 (.csv)"),
    MARKDOWN("md", "text/markdown", "Markdown 笔记 (.md)")
}

object VocabExporter {

    private val dateFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)
    private val fileDateFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd_HHmm", Locale.US)
    private const val MAX_KEPT_EXPORT_FILES = 5

    private fun formatEpoch(ms: Long): String =
        Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).format(dateFmt)

    private fun allSentencesOf(e: VocabEntry): List<Pair<String, String>> {
        if (e.sentences.isNotEmpty()) {
            return e.sentences.map { it.text to it.author }
        }
        return if (e.contextSentence.isNotBlank()) {
            listOf(e.contextSentence to e.author)
        } else {
            emptyList()
        }
    }

    fun render(entries: List<VocabEntry>, format: ExportFormat): String {
        return when (format) {
            ExportFormat.PLAIN_WORDS -> entries.joinToString("\n") { it.word }

            ExportFormat.ANKI_TSV -> buildString {
                for (e in entries) {
                    val front = cleanTsv(e.word)
                    val back = cleanTsv(buildString {
                        if (e.phonetic.isNotBlank()) append("/${e.phonetic}/<br>")
                        append(e.translation.replace("\n", "<br>"))
                    })
                    val extra = cleanTsv(buildString {
                        val sentences = allSentencesOf(e)
                        sentences.forEachIndexed { idx, (text, _) ->
                            if (idx > 0) append("<br>")
                            val highlighted = if (e.word.isNotBlank()) {
                                text.replace(
                                    Regex("(?i)\\b${Regex.escape(e.word)}\\w*"),
                                    "<b>$0</b>"
                                )
                            } else {
                                text
                            }
                            append(highlighted)
                        }
                        if (e.aiNote.isNotBlank()) {
                            if (isNotEmpty()) append("<br><br>")
                            append("AI: ${e.aiNote.replace("\n", "<br>")}")
                        }
                        if (e.userNote.isNotBlank()) {
                            if (isNotEmpty()) append("<br>")
                            append("笔记: ${e.userNote.replace("\n", "<br>")}")
                        }
                    })
                    append("$front\t$back\t$extra\n")
                }
            }

            ExportFormat.CSV -> buildString {
                append('\uFEFF')
                append("Word,Phonetic,Translation,Tags,TweetContexts,AINote,UserNote,LookupCount,Mastered,UpdatedAt\n")
                for (e in entries) {
                    val ctxCombined = allSentencesOf(e).joinToString(" || ") { (t, _) -> t }
                    val cols = listOf(
                        e.word,
                        e.phonetic,
                        e.translation.replace("\n", " | "),
                        e.tags,
                        ctxCombined.replace("\n", " "),
                        e.aiNote.replace("\n", " "),
                        e.userNote.replace("\n", " "),
                        e.lookupCount.toString(),
                        if (e.mastered) "已掌握" else "待复习",
                        formatEpoch(e.updatedAt)
                    )
                    append(cols.joinToString(",") { csvEscape(it) })
                    append("\n")
                }
            }

            ExportFormat.MARKDOWN -> buildString {
                append("# XWord 英语生词本\n\n")
                append("> 导出时间：${LocalDateTime.now().format(dateFmt)} · 共 ${entries.size} 词\n\n")
                for (e in entries) {
                    val phonetic = if (e.phonetic.isNotBlank()) " `/${e.phonetic}/`" else ""
                    val count = if (e.lookupCount > 1) " *(查 ${e.lookupCount} 次)*" else ""
                    val status = if (e.mastered) " ✅" else ""
                    append("### ${e.word}$phonetic$count$status\n")
                    if (e.tags.isNotBlank()) {
                        append("- **标签**：${e.tags}\n")
                    }
                    if (e.translation.isNotBlank()) {
                        append("- **释义**：${e.translation.replace("\n", "；")}\n")
                    }
                    val sentences = allSentencesOf(e)
                    if (sentences.isNotEmpty()) {
                        append("- **例句**：\n")
                        sentences.forEach { (text, _) ->
                            append("  > ${text.replace("\n", "\n  > ")}\n")
                        }
                    }
                    if (e.aiNote.isNotBlank()) {
                        append("- **AI 语境解析**：${e.aiNote.replace("\n", " ")}\n")
                    }
                    if (e.userNote.isNotBlank()) {
                        append("- **个人笔记**：${e.userNote}\n")
                    }
                    append("\n")
                }
            }
        }
    }

    fun copyToClipboard(context: Context, content: String, label: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText(label, content))
    }

    /**
     * Renders and writes the export file (call on Dispatchers.IO), pruning old export files
     * so cacheDir/exports never grows unbounded.
     */
    fun prepareExportFile(context: Context, entries: List<VocabEntry>, format: ExportFormat): File {
        val content = render(entries, format)
        val dir = File(context.cacheDir, "exports").apply { mkdirs() }
        pruneOldExports(dir)
        val fileName = "xword_${LocalDateTime.now().format(fileDateFmt)}.${format.ext}"
        val file = File(dir, fileName)
        file.writeText(content, Charsets.UTF_8)
        return file
    }

    fun launchShareIntent(context: Context, file: File, format: ExportFormat) {
        try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = format.mime
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "XWord 生词本导出 (${file.name})")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "导出 ${format.label}"))
        } catch (_: Throwable) {
            Toast.makeText(context, "无法调起系统分享菜单", Toast.LENGTH_SHORT).show()
        }
    }

    private fun pruneOldExports(dir: File) {
        try {
            val files = dir.listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }.orEmpty()
            files.drop(MAX_KEPT_EXPORT_FILES - 1).forEach { it.delete() }
        } catch (_: Throwable) {
        }
    }

    private fun cleanTsv(s: String): String = s.replace("\t", " ").replace("\r", "").replace("\n", "<br>").trim()

    private fun csvEscape(value: String): String {
        val escaped = value.replace("\"", "\"\"")
        return "\"$escaped\""
    }
}
