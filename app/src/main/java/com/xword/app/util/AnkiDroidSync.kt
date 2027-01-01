package com.xword.app.util

import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.content.ContextCompat
import com.xword.app.data.VocabEntry

/**
 * Lightweight, zero-dependency direct sync bridge to AnkiDroid via its public
 * FlashCardsContract ContentProvider API (`com.ichi2.anki.flashcards`).
 *
 * Creates/reuses the "XWord" deck, avoids duplicate cards by sort-field matching,
 * and formats rich HTML front/back fields with highlighted example sentences and AI notes.
 */
object AnkiDroidSync {

    const val ANKI_PACKAGE = "com.ichi2.anki"
    const val AUTHORITY = "com.ichi2.anki.flashcards"
    const val READ_WRITE_PERMISSION = "com.ichi2.anki.permission.READ_WRITE_DATABASE"
    const val DEFAULT_DECK_NAME = "XWord"

    private const val FIELD_SEPARATOR = "\u001f"

    private val AUTHORITY_URI: Uri by lazy { Uri.parse("content://$AUTHORITY") }
    private val NOTES_URI: Uri by lazy { Uri.withAppendedPath(AUTHORITY_URI, "notes") }
    private val DECKS_URI: Uri by lazy { Uri.withAppendedPath(AUTHORITY_URI, "decks") }
    private val MODELS_URI: Uri by lazy { Uri.withAppendedPath(AUTHORITY_URI, "models") }

    data class SyncResult(
        val added: Int,
        val skipped: Int,
        val deckName: String,
        val failed: Int = 0
    )

    fun isAnkiDroidAvailable(context: Context): Boolean {
        return try {
            context.packageManager.resolveContentProvider(AUTHORITY, 0) != null
        } catch (_: Throwable) {
            false
        }
    }

    fun hasPermission(context: Context): Boolean {
        return ContextCompat.checkSelfPermission(context, READ_WRITE_PERMISSION) ==
            PackageManager.PERMISSION_GRANTED
    }

    fun syncEntries(
        context: Context,
        entries: List<VocabEntry>,
        deckName: String = DEFAULT_DECK_NAME
    ): Result<SyncResult> {
        if (entries.isEmpty()) {
            return Result.failure(IllegalArgumentException("当前没有可同步的生词"))
        }
        if (!isAnkiDroidAvailable(context)) {
            return Result.failure(IllegalStateException("未检测到 AnkiDroid，请先安装 AnkiDroid（或使用下方 .tsv 文件导出）"))
        }
        if (!hasPermission(context)) {
            return Result.failure(SecurityException("请先授予 XWord 访问 AnkiDroid 数据库的权限"))
        }

        return try {
            val resolver = context.contentResolver
            val deckId = findOrCreateDeck(context, deckName)
                ?: return Result.failure(RuntimeException("无法在 AnkiDroid 中创建或读取「$deckName」牌组，请确认已在 AnkiDroid 高级设置中开启 API"))

            val (modelId, fieldCount) = findBasicModel(context)
                ?: return Result.failure(RuntimeException("未找到可用的 AnkiDroid 笔记模板（需要至少 2 个字段）"))

            val existingFronts = queryExistingSortKeys(context, deckName)

            var added = 0
            var skipped = 0
            var failed = 0

            for (entry in entries) {
                val dedupKey = entry.word.trim().lowercase()
                if (dedupKey in existingFronts) {
                    skipped++
                    continue
                }

                val frontHtml = buildFrontHtml(entry)
                val backHtml = buildBackHtml(entry)

                val fields = Array(fieldCount) { idx ->
                    when (idx) {
                        0 -> frontHtml
                        1 -> backHtml
                        else -> ""
                    }
                }

                val tags = buildList {
                    add("XWord")
                    if (entry.tags.contains("X高频") || entry.tags.contains("xhot", ignoreCase = true)) {
                        add("X高频")
                    }
                }.joinToString(" ")

                val values = ContentValues().apply {
                    put("mid", modelId)
                    put("flds", fields.joinToString(FIELD_SEPARATOR))
                    put("tags", tags)
                }

                val newNoteUri = resolver.insert(NOTES_URI, values)
                if (newNoteUri == null) {
                    failed++
                    continue
                }
                moveNoteCardsToDeck(context, newNoteUri, deckId)
                existingFronts.add(dedupKey)
                added++
            }

            Result.success(SyncResult(added = added, skipped = skipped, deckName = deckName, failed = failed))
        } catch (se: SecurityException) {
            Result.failure(SecurityException("AnkiDroid 拒绝访问，请重新授予数据库权限或在 AnkiDroid 设置中启用第三方 API"))
        } catch (e: Exception) {
            Result.failure(RuntimeException("同步到 AnkiDroid 失败：${e.message ?: e.javaClass.simpleName}"))
        }
    }

    private fun findOrCreateDeck(context: Context, deckName: String): Long? {
        val resolver = context.contentResolver
        resolver.query(DECKS_URI, arrayOf("deck_id", "deck_name"), null, null, null)?.use { c ->
            val idIdx = c.getColumnIndex("deck_id")
            val nameIdx = c.getColumnIndex("deck_name")
            while (c.moveToNext()) {
                if (idIdx >= 0 && nameIdx >= 0) {
                    val name = c.getString(nameIdx).orEmpty()
                    if (name.equals(deckName, ignoreCase = true)) {
                        return c.getLong(idIdx)
                    }
                }
            }
        }
        val values = ContentValues().apply { put("deck_name", deckName) }
        val inserted = resolver.insert(DECKS_URI, values) ?: return null
        return inserted.lastPathSegment?.toLongOrNull()
    }

    private fun findBasicModel(context: Context): Pair<Long, Int>? {
        val resolver = context.contentResolver
        var fallback: Pair<Long, Int>? = null
        resolver.query(MODELS_URI, arrayOf("_id", "name", "field_names"), null, null, null)?.use { c ->
            val idIdx = c.getColumnIndex("_id")
            val nameIdx = c.getColumnIndex("name")
            val fieldsIdx = c.getColumnIndex("field_names")
            while (c.moveToNext()) {
                if (idIdx < 0 || fieldsIdx < 0) continue
                val id = c.getLong(idIdx)
                val name = if (nameIdx >= 0) c.getString(nameIdx).orEmpty() else ""
                val rawFields = c.getString(fieldsIdx).orEmpty()
                val numFields = rawFields.split(FIELD_SEPARATOR).size
                if (numFields < 2) continue

                if (name.equals("Basic", ignoreCase = true) ||
                    name.equals("基础", ignoreCase = true) ||
                    name.startsWith("Basic", ignoreCase = true)
                ) {
                    return id to numFields
                }
                val fb = fallback
                if (fb == null || numFields < fb.second) {
                    fallback = id to numFields
                }
            }
        }
        return fallback
    }

    private fun queryExistingSortKeys(context: Context, deckName: String): MutableSet<String> {
        val set = HashSet<String>()
        try {
            val escapedDeck = deckName.replace("\"", "\\\"")
            context.contentResolver.query(
                NOTES_URI,
                arrayOf("_id", "sfld"),
                "deck:\"$escapedDeck\"",
                null,
                null
            )?.use { c ->
                val sfldIdx = c.getColumnIndex("sfld")
                while (c.moveToNext()) {
                    if (sfldIdx < 0) continue
                    val raw = c.getString(sfldIdx).orEmpty()
                    val wordOnly = extractPlainSortWord(raw)
                    if (wordOnly.isNotEmpty()) set.add(wordOnly)
                }
            }
        } catch (_: Throwable) {
        }
        return set
    }

    internal fun extractPlainSortWord(rawHtml: String): String {
        if (rawHtml.isBlank()) return ""
        val withBreaks = BLOCK_TAG_BREAK_REGEX.replace(rawHtml, "\n")
        val stripped = HTML_TAG_REGEX.replace(withBreaks, "")
        val decoded = decodeHtmlEntities(stripped)
        val firstLine = decoded.lines().firstOrNull { it.isNotBlank() }?.trim().orEmpty()
        return firstLine.substringBefore("/").trim().lowercase()
    }

    private fun decodeHtmlEntities(input: String): String {
        if ('&' !in input) return input
        val named = input
            .replace("&nbsp;", " ")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
        val numericDecoded = NUMERIC_ENTITY_REGEX.replace(named) { m ->
            val raw = m.groupValues[1]
            val code = if (raw.startsWith("x", ignoreCase = true)) {
                raw.substring(1).toIntOrNull(16)
            } else {
                raw.toIntOrNull(10)
            }
            if (code != null && code in 1..0xFFFF) code.toChar().toString() else m.value
        }
        return numericDecoded.replace("&amp;", "&")
    }

    private val BLOCK_TAG_BREAK_REGEX = Regex("(?i)(?:<br\\s*/?>|</div\\s*>|</p\\s*>|</li\\s*>)")
    private val HTML_TAG_REGEX = Regex("<[^>]*>")
    private val NUMERIC_ENTITY_REGEX = Regex("&#(x[0-9A-Fa-f]+|[0-9]+);")

    private fun moveNoteCardsToDeck(context: Context, noteUri: Uri, deckId: Long) {
        val resolver = context.contentResolver
        val cardsUri = Uri.withAppendedPath(noteUri, "cards")
        resolver.query(cardsUri, null, null, null, null)?.use { c ->
            val ordIdx = c.getColumnIndex("ord")
            while (c.moveToNext()) {
                val ord = if (ordIdx >= 0) c.getString(ordIdx) else "0"
                val cardUri = Uri.withAppendedPath(cardsUri, ord)
                val cv = ContentValues().apply { put("deck_id", deckId) }
                resolver.update(cardUri, cv, null, null)
            }
        }
    }

    private fun buildFrontHtml(e: VocabEntry): String {
        val sb = StringBuilder()
        sb.append("<div style='font-size:24px;font-weight:700;'>").append(escapeHtml(e.word)).append("</div>")
        if (e.phonetic.isNotBlank()) {
            sb.append("<div style='color:#007AFF;font-size:14px;margin-top:4px;'>/")
                .append(escapeHtml(e.phonetic))
                .append("/</div>")
        }
        val sentence = e.primarySentence?.text?.ifBlank { e.contextSentence } ?: e.contextSentence
        if (sentence.isNotBlank()) {
            val highlighted = highlightWordHtml(sentence, e.word)
            sb.append("<div style='margin-top:12px;font-size:15px;line-height:1.5;color:#333;'>")
                .append(highlighted)
                .append("</div>")
        }
        return sb.toString()
    }

    private fun buildBackHtml(e: VocabEntry): String {
        val sb = StringBuilder()
        sb.append("<div style='font-size:16px;line-height:1.6;'>")
            .append(escapeHtml(e.translation).replace("\n", "<br>"))
            .append("</div>")

        val extraSentences = e.sentences.drop(1)
        if (extraSentences.isNotEmpty()) {
            sb.append("<hr style='border:none;border-top:1px solid #ddd;margin:10px 0;'>")
            extraSentences.forEach { s ->
                sb.append("<div style='font-size:14px;color:#555;margin-top:6px;'>")
                    .append(highlightWordHtml(s.text, e.word))
                    .append("</div>")
            }
        }

        if (e.aiNote.isNotBlank()) {
            sb.append("<div style='margin-top:10px;padding:8px 10px;background:#F2F2F7;border-radius:8px;font-size:13.5px;'>")
                .append("<b>AI 语境解析：</b><br>")
                .append(escapeHtml(e.aiNote).replace("\n", "<br>"))
                .append("</div>")
        }

        if (e.userNote.isNotBlank()) {
            sb.append("<div style='margin-top:8px;font-size:13px;color:#666;'>")
                .append("<b>笔记：</b>").append(escapeHtml(e.userNote).replace("\n", "<br>"))
                .append("</div>")
        }
        return sb.toString()
    }

    internal fun highlightWordHtml(sentence: String, word: String): String {
        val escaped = escapeHtml(sentence)
        val escapedWord = escapeHtml(word.trim())
        if (escapedWord.isEmpty()) return escaped
        val regex = Regex("(?i)(?<![A-Za-z0-9])${Regex.escape(escapedWord)}(?![A-Za-z0-9])")
        return regex.replace(escaped) { m ->
            "<b style='color:#007AFF;'>${m.value}</b>"
        }
    }

    private fun escapeHtml(text: String): String =
        text.replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
}
