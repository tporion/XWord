package com.xword.app.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import com.xword.app.data.BackupReviewDay
import com.xword.app.data.BackupWordRecord
import com.xword.app.data.SrsScheduler
import com.xword.app.data.VocabBackupData
import com.xword.app.data.VocabEntry
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class ExportFormat(val ext: String, val mime: String, val label: String) {
    JSON_BACKUP("json", "application/json", "完整备份（含遗忘曲线，可恢复）(.json)"),
    PLAIN_WORDS("txt", "text/plain", "纯单词列表 (墨墨/欧路/百词斩)"),
    ANKI_TSV("tsv", "text/tab-separated-values", "AnkiDroid 制表符卡片 (.tsv)"),
    CSV("csv", "text/csv", "Excel / Notion 表格 (.csv)"),
    MARKDOWN("md", "text/markdown", "Markdown 笔记 (.md)")
}

object VocabExporter {

    const val BACKUP_SCHEMA_VERSION = 1
    private const val MAX_KEPT_EXPORT_FILES = 5
    private const val MAX_BACKUP_FILE_BYTES = 10 * 1024 * 1024 // 10 MB hard cap
    private const val MAX_BACKUP_WORDS = 50_000
    private const val MAX_BACKUP_SENTENCES_PER_WORD = 20
    private const val MAX_BACKUP_REVIEW_DAYS = 10_000

    private val dateFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)
    private val fileDateFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd_HHmm", Locale.US)
    private val DAY_KEY_REGEX = Regex("^\\d{4}-\\d{2}-\\d{2}$")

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

    fun render(
        entries: List<VocabEntry>,
        format: ExportFormat,
        reviewLogs: List<BackupReviewDay> = emptyList()
    ): String {
        return when (format) {
            ExportFormat.JSON_BACKUP -> renderJsonBackup(entries, reviewLogs)

            ExportFormat.PLAIN_WORDS -> entries.joinToString("\n") { it.word }

            ExportFormat.ANKI_TSV -> buildString {
                for (e in entries) {
                    val front = cleanTsv(escapeHtml(e.word))
                    val back = cleanTsv(buildString {
                        if (e.phonetic.isNotBlank()) append("/${escapeHtml(e.phonetic)}/<br>")
                        append(escapeHtml(e.translation).replace("\n", "<br>"))
                    })
                    val extra = cleanTsv(buildString {
                        val sentences = allSentencesOf(e)
                        sentences.forEachIndexed { idx, (text, _) ->
                            if (idx > 0) append("<br>")
                            val escapedSentence = escapeHtml(text)
                            val escapedWord = escapeHtml(e.word)
                            val highlighted = if (escapedWord.isNotBlank()) {
                                escapedSentence.replace(
                                    Regex("(?i)\\b${Regex.escape(escapedWord)}\\w*"),
                                    "<b>$0</b>"
                                )
                            } else {
                                escapedSentence
                            }
                            append(highlighted)
                        }
                        if (e.aiNote.isNotBlank()) {
                            if (isNotEmpty()) append("<br><br>")
                            append("AI: ${escapeHtml(e.aiNote).replace("\n", "<br>")}")
                        }
                        if (e.userNote.isNotBlank()) {
                            if (isNotEmpty()) append("<br>")
                            append("笔记: ${escapeHtml(e.userNote).replace("\n", "<br>")}")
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

    /**
     * Renders a complete, secret-free JSON backup containing all words, linked sentences,
     * SRS Ebbinghaus memory stages, notes, and review_log study history.
     */
    fun renderJsonBackup(
        entries: List<VocabEntry>,
        reviewLogs: List<BackupReviewDay>
    ): String {
        val root = JSONObject().apply {
            put("app", "XWord")
            put("schemaVersion", BACKUP_SCHEMA_VERSION)
            put("exportedAt", System.currentTimeMillis())

            val wordsArr = JSONArray()
            for (e in entries) {
                val obj = JSONObject().apply {
                    put("word", e.word)
                    put("phonetic", e.phonetic)
                    put("translation", e.translation)
                    put("tags", e.tags)
                    put("contextSentence", e.contextSentence)
                    put("aiNote", e.aiNote)
                    put("userNote", e.userNote)
                    put("lookupCount", e.lookupCount)
                    put("mastered", e.mastered)
                    put("stage", e.stage)
                    put("easeFactor", e.easeFactor.toDouble())
                    put("nextReviewAt", e.nextReviewAt)
                    put("lastReviewedAt", e.lastReviewedAt)
                    put("createdAt", e.createdAt)
                    put("updatedAt", e.updatedAt)
                    val sArr = JSONArray()
                    allSentencesOf(e).forEach { (text, _) ->
                        if (text.isNotBlank()) sArr.put(text)
                    }
                    put("sentences", sArr)
                }
                wordsArr.put(obj)
            }
            put("words", wordsArr)

            val logArr = JSONArray()
            for (log in reviewLogs) {
                if (log.dayKey.isNotBlank() && log.reviewedCount > 0) {
                    logArr.put(
                        JSONObject().apply {
                            put("dayKey", log.dayKey)
                            put("reviewedCount", log.reviewedCount)
                        }
                    )
                }
            }
            put("reviewLogs", logArr)

            val sentenceTranslationsObj = JSONObject()
            for (e in entries) {
                for (s in e.sentences) {
                    val cleanText = s.text.trim()
                    val cleanTr = s.translation.trim()
                    if (cleanText.isNotEmpty() && cleanTr.isNotEmpty() && !sentenceTranslationsObj.has(cleanText)) {
                        sentenceTranslationsObj.put(cleanText, cleanTr)
                    }
                }
            }
            if (sentenceTranslationsObj.length() > 0) {
                put("sentenceTranslations", sentenceTranslationsObj)
            }
        }
        return root.toString(2)
    }

    /**
     * Reads and parses a JSON backup from an Android SAF [Uri] with strict 10 MB size guard.
     * Call on Dispatchers.IO.
     */
    fun readBackupFromUri(context: Context, uri: Uri): Result<VocabBackupData> {
        return try {
            val raw = context.contentResolver.openInputStream(uri)?.use { stream ->
                readBoundedUtf8Strict(stream, MAX_BACKUP_FILE_BYTES)
            } ?: return Result.failure(IllegalArgumentException("无法读取所选文件"))
            parseBackupJson(raw)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Pure JSON backup parser with strict security & boundary validation:
     * - Caps total words, sentences per word, review days, and individual string lengths
     * - Clamps SRS numeric ranges (stage, easeFactor, lookupCount, timestamps)
     * - Strips control characters & sanitizes sentences
     * - Validates `dayKey` strictly against ISO `YYYY-MM-DD`
     */
    fun parseBackupJson(rawJson: String): Result<VocabBackupData> {
        if (rawJson.isBlank()) {
            return Result.failure(IllegalArgumentException("备份文件内容为空"))
        }
        if (rawJson.length > MAX_BACKUP_FILE_BYTES) {
            return Result.failure(IllegalArgumentException("备份文件过大（上限 10 MB）"))
        }
        return try {
            val root = JSONObject(rawJson)
            val schemaVersion = root.optInt("schemaVersion", 1)
            if (schemaVersion !in 1..5) {
                return Result.failure(IllegalArgumentException("不支持的备份版本（v$schemaVersion），请升级 XWord 后重试"))
            }
            val wordsArr = root.optJSONArray("words")
                ?: return Result.failure(IllegalArgumentException("无效的 XWord 备份文件：缺少 words 字段"))

            val now = System.currentTimeMillis()
            val maxValidFuture = now + 365L * 10L * 24L * 3600L * 1000L
            val wordCount = minOf(wordsArr.length(), MAX_BACKUP_WORDS)
            val parsedWords = ArrayList<BackupWordRecord>(wordCount)

            for (i in 0 until wordCount) {
                val obj = wordsArr.optJSONObject(i) ?: continue
                val word = stripControlChars(obj.optString("word")).trim().take(120)
                if (word.isEmpty()) continue

                val phonetic = stripControlChars(obj.optString("phonetic")).trim().take(80)
                val translation = stripControlChars(obj.optString("translation"), keepNewlines = true).trim().take(4000)
                val tags = stripControlChars(obj.optString("tags")).trim().take(200)
                val rawCtx = obj.optString("contextSentence").trim()
                val contextSentence = if (rawCtx.isNotEmpty()) TextSanitizer.cleanSentence(rawCtx, maxLength = 600) else ""
                val aiNote = stripControlChars(obj.optString("aiNote"), keepNewlines = true).trim().take(2000)
                val userNote = stripControlChars(obj.optString("userNote"), keepNewlines = true).trim().take(2000)

                val lookupCount = obj.optInt("lookupCount", 1).coerceIn(1, 9999)
                val stage = obj.optInt("stage", 0).coerceIn(0, SrsScheduler.MASTERED_STAGE)
                val mastered = obj.optBoolean("mastered", false) || stage >= SrsScheduler.MASTERED_STAGE
                val easeRaw = obj.optDouble("easeFactor", 2.5)
                val easeFactor = if (easeRaw.isNaN() || easeRaw.isInfinite()) {
                    2.5f
                } else {
                    easeRaw.toFloat().coerceIn(1.3f, 3.0f)
                }

                val createdAt = sanitizeTimestamp(obj.optLong("createdAt", now), fallback = now, maxVal = now)
                val updatedAt = sanitizeTimestamp(obj.optLong("updatedAt", createdAt), fallback = createdAt, maxVal = now)
                val lastReviewedAt = sanitizeTimestamp(obj.optLong("lastReviewedAt", 0L), fallback = 0L, maxVal = now)
                val nextReviewAt = sanitizeTimestamp(obj.optLong("nextReviewAt", 0L), fallback = 0L, maxVal = maxValidFuture)

                val sentencesList = LinkedHashSet<String>()
                obj.optJSONArray("sentences")?.let { sArr ->
                    val sLimit = minOf(sArr.length(), MAX_BACKUP_SENTENCES_PER_WORD)
                    for (j in 0 until sLimit) {
                        val sRaw = sArr.optString(j).trim()
                        if (sRaw.isNotEmpty()) {
                            val clean = TextSanitizer.cleanSentence(sRaw, maxLength = 600)
                            if (clean.isNotEmpty()) sentencesList.add(clean)
                        }
                    }
                }
                if (contextSentence.isNotEmpty()) {
                    sentencesList.add(contextSentence)
                }

                parsedWords.add(
                    BackupWordRecord(
                        word = word,
                        phonetic = phonetic,
                        translation = translation,
                        tags = tags,
                        contextSentence = contextSentence.ifBlank { sentencesList.firstOrNull().orEmpty() },
                        aiNote = aiNote,
                        userNote = userNote,
                        lookupCount = lookupCount,
                        mastered = mastered,
                        stage = if (mastered) SrsScheduler.MASTERED_STAGE else stage,
                        easeFactor = easeFactor,
                        nextReviewAt = nextReviewAt,
                        lastReviewedAt = lastReviewedAt,
                        createdAt = createdAt,
                        updatedAt = updatedAt,
                        sentences = sentencesList.toList()
                    )
                )
            }

            val parsedLogs = ArrayList<BackupReviewDay>()
            root.optJSONArray("reviewLogs")?.let { logArr ->
                val logLimit = minOf(logArr.length(), MAX_BACKUP_REVIEW_DAYS)
                for (i in 0 until logLimit) {
                    val obj = logArr.optJSONObject(i) ?: continue
                    val dayKey = obj.optString("dayKey").trim()
                    if (!DAY_KEY_REGEX.matches(dayKey)) continue
                    val validDate = try {
                        LocalDate.parse(dayKey)
                        true
                    } catch (_: Exception) {
                        false
                    }
                    if (!validDate) continue
                    val count = obj.optInt("reviewedCount", 0).coerceIn(0, 10_000)
                    if (count > 0) {
                        parsedLogs.add(BackupReviewDay(dayKey = dayKey, reviewedCount = count))
                    }
                }
            }

            val parsedSentenceTranslations = LinkedHashMap<String, String>()
            root.optJSONObject("sentenceTranslations")?.let { trObj ->
                val keys = trObj.keys()
                var count = 0
                val maxEntries = MAX_BACKUP_WORDS * 2
                while (keys.hasNext() && count < maxEntries) {
                    val rawKey = keys.next()
                    val cleanKey = stripControlChars(rawKey).trim().take(600)
                    val cleanVal = stripControlChars(trObj.optString(rawKey), keepNewlines = true).trim().take(1200)
                    if (cleanKey.isNotEmpty() && cleanVal.isNotEmpty()) {
                        parsedSentenceTranslations[cleanKey] = cleanVal
                        count++
                    }
                }
            }

            Result.success(
                VocabBackupData(
                    schemaVersion = schemaVersion,
                    exportedAt = sanitizeTimestamp(root.optLong("exportedAt", now), fallback = now, maxVal = now),
                    words = parsedWords,
                    reviewLogs = parsedLogs,
                    sentenceTranslations = parsedSentenceTranslations
                )
            )
        } catch (e: Exception) {
            Result.failure(IllegalArgumentException("备份文件格式损坏或无法解析：${e.message}"))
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
    fun prepareExportFile(
        context: Context,
        entries: List<VocabEntry>,
        format: ExportFormat,
        reviewLogs: List<BackupReviewDay> = emptyList()
    ): File {
        val content = render(entries, format, reviewLogs)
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

    private fun readBoundedUtf8Strict(stream: InputStream, maxBytes: Int): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (true) {
            val n = stream.read(buf)
            if (n <= 0) break
            total += n
            if (total > maxBytes) {
                throw IllegalArgumentException("备份文件超过 10 MB 安全上限，已拒绝导入")
            }
            out.write(buf, 0, n)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private fun sanitizeTimestamp(value: Long, fallback: Long, maxVal: Long): Long {
        if (value <= 0L) return fallback
        return value.coerceAtMost(maxVal)
    }

    private fun stripControlChars(input: String, keepNewlines: Boolean = false): String {
        if (input.isEmpty()) return ""
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when {
                ch == '\n' && keepNewlines -> sb.append('\n')
                ch == '\t' -> sb.append(' ')
                ch.code >= 0x20 && ch.code != 0x7F -> sb.append(ch)
            }
        }
        return sb.toString()
    }

    private fun escapeHtml(raw: String): String {
        if (raw.isEmpty()) return ""
        return raw
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
    }

    private fun cleanTsv(s: String): String = s.replace("\t", " ").replace("\r", "").replace("\n", "<br>").trim()

    /**
     * Escapes CSV cell and defends against spreadsheet formula injection (=, +, -, @, tab, CR).
     */
    internal fun csvEscape(value: String): String {
        val neutralized = if (value.isNotEmpty() && value[0] in charArrayOf('=', '+', '-', '@', '\t', '\r')) {
            "'$value"
        } else {
            value
        }
        val escaped = neutralized.replace("\"", "\"\"")
        return "\"$escaped\""
    }
}
