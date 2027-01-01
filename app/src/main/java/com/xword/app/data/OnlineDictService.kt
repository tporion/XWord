package com.xword.app.data

import com.xword.app.util.TextSanitizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Online fallback dictionary (Youdao Suggest + Free Dictionary API)
 * and multi-protocol AI contextual explainer supporting:
 *   - OpenAI compatible (`/v1/chat/completions`, `/v1/models`)
 *   - Anthropic Messages API (`/v1/messages`, `/v1/models`)
 *   - Gemini native API (`/v1beta/models/{model}:generateContent`, `/v1beta/models`)
 */
object OnlineDictService {

    private val NON_CHAT_MODEL_HINTS = listOf(
        "embedding", "embed", "whisper", "tts", "transcribe", "dall-e",
        "moderation", "imagen", "veo", "aqa", "babbage", "davinci", "realtime", "audio"
    )

    suspend fun lookupOnline(word: String): DictEntry? = withContext(Dispatchers.IO) {
        val cleaned = word.trim()
        if (cleaned.isEmpty()) return@withContext null

        queryYoudaoSuggest(cleaned) ?: queryFreeDictionary(cleaned)
    }

    private fun queryYoudaoSuggest(word: String): DictEntry? {
        return try {
            val encoded = URLEncoder.encode(word, "UTF-8")
            val url = URL("https://dict.youdao.com/suggest?num=3&ver=3.0&doctype=json&cache=false&le=en&q=$encoded")
            val body = httpGet(url, timeoutMs = 4500) ?: return null
            val root = JSONObject(body)
            val data = root.optJSONObject("data") ?: return null
            val entries = data.optJSONArray("entries") ?: return null
            if (entries.length() == 0) return null

            var best: JSONObject? = null
            for (i in 0 until entries.length()) {
                val item = entries.optJSONObject(i) ?: continue
                if (item.optString("entry").equals(word, ignoreCase = true)) {
                    best = item
                    break
                }
            }
            if (best == null) best = entries.optJSONObject(0)
            val explain = best?.optString("explain")?.trim().orEmpty()
            if (explain.isEmpty()) return null

            DictEntry(
                word = best?.optString("entry")?.ifBlank { word } ?: word,
                translation = explain.replace("; ", "\n"),
                source = "在线词典 (有道)"
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun queryFreeDictionary(word: String): DictEntry? {
        return try {
            val encoded = URLEncoder.encode(word.lowercase(), "UTF-8")
            val url = URL("https://api.dictionaryapi.dev/api/v2/entries/en/$encoded")
            val body = httpGet(url, timeoutMs = 4500) ?: return null
            val arr = JSONArray(body)
            if (arr.length() == 0) return null
            val first = arr.getJSONObject(0)
            val phonetic = first.optString("phonetic").trim().trim('/')
            val meanings = first.optJSONArray("meanings")
            val lines = mutableListOf<String>()
            if (meanings != null) {
                for (i in 0 until minOf(meanings.length(), 3)) {
                    val m = meanings.getJSONObject(i)
                    val pos = m.optString("partOfSpeech")
                    val defs = m.optJSONArray("definitions")
                    if (defs != null && defs.length() > 0) {
                        val def = defs.getJSONObject(0).optString("definition")
                        if (def.isNotBlank()) {
                            lines.add(if (pos.isNotBlank()) "[$pos] $def" else def)
                        }
                    }
                }
            }
            if (lines.isEmpty()) return null
            DictEntry(
                word = first.optString("word", word),
                phonetic = phonetic,
                translation = lines.joinToString("\n"),
                source = "在线词典 (EN)"
            )
        } catch (_: Exception) {
            null
        }
    }

    // ==================== URL Normalization Helpers ====================

    private fun validateHttpUrl(rawUrl: String): URL {
        val uri = java.net.URI(rawUrl)
        val scheme = uri.scheme?.lowercase()
        if (scheme != "http" && scheme != "https") {
            throw IllegalArgumentException("接口地址必须以 http:// 或 https:// 开头")
        }
        if (uri.host.isNullOrBlank()) {
            throw IllegalArgumentException("接口地址缺少有效域名或主机地址")
        }
        return uri.toURL()
    }

    private fun ensureHttpScheme(rawBase: String): String {
        val trimmed = rawBase.trim().trimEnd('/')
        if (trimmed.isEmpty()) return ""
        val withScheme = if (trimmed.contains("://")) trimmed else "https://$trimmed"
        val lower = withScheme.lowercase()
        if (!lower.startsWith("http://") && !lower.startsWith("https://")) {
            throw IllegalArgumentException("仅支持 http:// 或 https:// 协议地址")
        }
        return withScheme
    }

    internal fun normalizeOpenAiBase(rawBase: String): String {
        var b = ensureHttpScheme(rawBase)
        when {
            b.endsWith("/chat/completions") -> b = b.removeSuffix("/chat/completions").trimEnd('/')
            b.endsWith("/audio/speech") -> b = b.removeSuffix("/audio/speech").trimEnd('/')
            b.endsWith("/models") -> b = b.removeSuffix("/models").trimEnd('/')
        }
        val path = try { validateHttpUrl(b).path } catch (_: Exception) { "" }
        if (path.isNullOrEmpty() || path == "/") {
            b = "$b/v1"
        }
        return b
    }

    internal fun normalizeAnthropicBase(rawBase: String): String {
        var b = ensureHttpScheme(rawBase)
        when {
            b.endsWith("/messages") -> b = b.removeSuffix("/messages").trimEnd('/')
            b.endsWith("/models") -> b = b.removeSuffix("/models").trimEnd('/')
        }
        if (!b.endsWith("/v1")) {
            b = "$b/v1"
        }
        return b
    }

    internal fun normalizeGeminiBase(rawBase: String): String {
        var b = ensureHttpScheme(rawBase)
        if (b.endsWith("/models")) {
            b = b.removeSuffix("/models").trimEnd('/')
        }
        val path = try { validateHttpUrl(b).path } catch (_: Exception) { "" }
        if (!path.contains("/v1beta") && !b.endsWith("/v1")) {
            b = "$b/v1beta"
        }
        return b
    }

    // ==================== Live Model Discovery ====================

    suspend fun fetchAvailableModels(
        protocol: AiProtocol,
        baseUrl: String,
        apiKey: String
    ): Result<List<String>> = withContext(Dispatchers.IO) {
        val cleanBase = baseUrl.trim()
        val cleanKey = apiKey.trim()
        if (cleanBase.isEmpty() || cleanKey.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("请先填写 API Base URL 和 API Key"))
        }
        var conn: HttpURLConnection? = null
        try {
            val modelsEndpoint = when (protocol) {
                AiProtocol.OPENAI -> "${normalizeOpenAiBase(cleanBase)}/models"
                AiProtocol.ANTHROPIC -> "${normalizeAnthropicBase(cleanBase)}/models"
                AiProtocol.GEMINI -> "${normalizeGeminiBase(cleanBase)}/models"
            }

            conn = (validateHttpUrl(modelsEndpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10000
                readTimeout = 15000
                setRequestProperty("Accept", "application/json")
                when (protocol) {
                    AiProtocol.OPENAI -> setRequestProperty("Authorization", "Bearer $cleanKey")
                    AiProtocol.ANTHROPIC -> {
                        setRequestProperty("x-api-key", cleanKey)
                        setRequestProperty("anthropic-version", "2023-06-01")
                    }
                    AiProtocol.GEMINI -> setRequestProperty("x-goog-api-key", cleanKey)
                }
            }

            val (code, body) = readResponse(conn, maxBytes = 2 * 1024 * 1024)
            conn = null

            if (code !in 200..299) {
                return@withContext Result.failure(RuntimeException("拉取失败 ($code): ${body.take(120)}"))
            }

            val root = JSONObject(body)
            val rawIds = LinkedHashSet<String>()

            root.optJSONArray("data")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val id = arr.optJSONObject(i)?.optString("id")?.trim().orEmpty()
                    if (id.isNotEmpty()) rawIds.add(id.removePrefix("models/"))
                }
            }
            root.optJSONArray("models")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val id = arr.optJSONObject(i)?.optString("name")?.trim().orEmpty()
                    if (id.isNotEmpty()) rawIds.add(id.removePrefix("models/"))
                }
            }

            val filtered = rawIds
                .filter { id ->
                    val low = id.lowercase()
                    NON_CHAT_MODEL_HINTS.none { hint -> low.contains(hint) }
                }
                .sortedDescending()

            val finalModels = if (filtered.isNotEmpty()) filtered else rawIds.toList().sorted()
            if (finalModels.isEmpty()) {
                Result.failure(RuntimeException("接口未返回可用模型，请手动输入模型名称"))
            } else {
                Result.success(finalModels)
            }
        } catch (e: Exception) {
            Result.failure(RuntimeException("拉取模型失败：${e.message}"))
        } finally {
            conn?.disconnect()
        }
    }

    // ==================== Connection Test & Explain ====================

    suspend fun testConnection(
        protocol: AiProtocol,
        baseUrl: String,
        apiKey: String,
        model: String
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleanBase = baseUrl.trim()
        val cleanKey = apiKey.trim()
        val cleanModel = model.trim()
        if (cleanBase.isEmpty() || cleanKey.isEmpty() || cleanModel.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("请先完整填写 Base URL、API Key 和模型名称"))
        }
        val start = System.currentTimeMillis()
        val res = dispatchCompletion(
            protocol = protocol,
            baseUrl = cleanBase,
            apiKey = cleanKey,
            model = cleanModel,
            prompt = "Reply with only OK."
        )
        val elapsed = System.currentTimeMillis() - start
        res.map { "连接成功 · ${elapsed}ms" }
    }

    suspend fun explainInContext(
        word: String,
        tweetContext: String,
        prefs: Prefs
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!prefs.isAiConfigured()) {
            return@withContext Result.failure(IllegalStateException("请先在「设置 → AI 服务」中填写接口信息"))
        }
        val prompt = buildString {
            append("你是一位精炼的英语学习助手。用户正在刷 X (Twitter)，查了单词/短语：「$word」。\n")
            if (tweetContext.isNotBlank()) {
                append("例句：「$tweetContext」\n")
            }
            append("请用简洁中文回答（总字数不超过120字，不要用 Markdown 标题）：\n")
            append("1. 在该语境下的精准释义（如涉及固定搭配或熟词僻义请直接点明）；\n")
            append("2. 一句自然的语境/用法点拨。")
        }
        dispatchCompletion(
            protocol = AiProtocol.fromId(prefs.aiProtocol),
            baseUrl = prefs.aiBaseUrl,
            apiKey = prefs.aiApiKey,
            model = prefs.aiModel,
            prompt = prompt
        )
    }

    // ==================== Sentence Translation (Google + AI) ====================

    suspend fun translateSentence(
        sentence: String,
        focusWord: String = "",
        engine: TranslationEngine,
        prefs: Prefs
    ): Result<String> = withContext(Dispatchers.IO) {
        val cleaned = sentence.trim()
        if (cleaned.isEmpty()) {
            return@withContext Result.failure(IllegalArgumentException("例句为空，无法翻译"))
        }
        if (!TextSanitizer.isTranslatableEnglishSentence(cleaned)) {
            return@withContext Result.failure(IllegalArgumentException("例句不含英文，无需翻译"))
        }
        when (engine) {
            TranslationEngine.GOOGLE -> translateWithGoogle(cleaned)
            TranslationEngine.AI -> translateWithAi(cleaned, focusWord.trim(), prefs)
        }
    }

    private fun translateWithGoogle(sentence: String): Result<String> {
        var conn: HttpURLConnection? = null
        return try {
            val encoded = URLEncoder.encode(sentence, "UTF-8")
            val endpoint = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=en&tl=zh-CN&dt=t&q=$encoded"
            conn = (validateHttpUrl(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6000
                readTimeout = 8000
                setRequestProperty("User-Agent", "Mozilla/5.0 (Android) XWord/0.5")
                setRequestProperty("Accept", "application/json")
            }
            val (code, body) = readResponse(conn, maxBytes = 256 * 1024)
            conn = null
            when {
                code == 429 -> Result.failure(RuntimeException("谷歌翻译请求频繁，请稍后重试或切换 AI 翻译"))
                code !in 200..299 -> Result.failure(RuntimeException("谷歌翻译失败 ($code)"))
                else -> {
                    val parsed = parseGoogleTranslateResponse(body)
                    if (parsed.isBlank()) {
                        Result.failure(RuntimeException("未获取到有效译文"))
                    } else {
                        Result.success(parsed)
                    }
                }
            }
        } catch (e: Exception) {
            Result.failure(RuntimeException("谷歌翻译失败：${e.message ?: "网络异常"}"))
        } finally {
            conn?.disconnect()
        }
    }

    private fun translateWithAi(
        sentence: String,
        focusWord: String,
        prefs: Prefs
    ): Result<String> {
        if (!prefs.isAiConfigured()) {
            return Result.failure(IllegalStateException("请先在「设置 → AI 服务」中填写接口信息"))
        }
        val prompt = buildString {
            append("请将下面这句英文准确、自然地翻译成简体中文。")
            if (focusWord.isNotBlank()) {
                append("注意结合句中「$focusWord」的语境含义。")
            }
            append("只输出最终中文译文，不要引号、解释、前缀或多余换行。\n\n")
            append(sentence)
        }
        return dispatchCompletion(
            protocol = AiProtocol.fromId(prefs.aiProtocol),
            baseUrl = prefs.aiBaseUrl,
            apiKey = prefs.aiApiKey,
            model = prefs.aiModel,
            prompt = prompt
        ).mapCatching { raw ->
            val cleaned = cleanAiTranslationOutput(raw)
            if (cleaned.isBlank()) throw RuntimeException("AI 未返回有效译文")
            cleaned
        }
    }

    internal fun parseGoogleTranslateResponse(rawJson: String): String {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return ""
        val root = JSONArray(trimmed)
        val segments = root.optJSONArray(0) ?: return ""
        return buildString {
            for (i in 0 until segments.length()) {
                val pair = segments.optJSONArray(i) ?: continue
                if (!pair.isNull(0)) {
                    val part = pair.optString(0, "")
                    if (part.isNotEmpty()) append(part)
                }
            }
        }.trim()
    }

    internal fun cleanAiTranslationOutput(raw: String): String {
        var text = raw.replace("\r\n", "\n").replace('\r', '\n').trim()
        if (text.isEmpty()) return ""
        if (text.startsWith("```") && text.endsWith("```") && text.length > 6) {
            val inner = text.removePrefix("```").removeSuffix("```").trim()
            val firstNewline = inner.indexOf('\n')
            text = if (firstNewline in 1..16 && inner.substring(0, firstNewline).all { it.isLetter() || it == '-' }) {
                inner.substring(firstNewline + 1).trim()
            } else {
                inner
            }
        }
        val prefixes = listOf(
            "中文译文：", "中文译文:", "译文：", "译文:", "翻译：", "翻译:", "Translation:", "translation:"
        )
        for (prefix in prefixes) {
            if (text.startsWith(prefix)) {
                text = text.removePrefix(prefix).trim()
                break
            }
        }
        val pairs = listOf('"' to '"', '“' to '”', '「' to '」', '『' to '』')
        for ((open, close) in pairs) {
            if (text.length >= 2 && text.first() == open && text.last() == close) {
                text = text.substring(1, text.length - 1).trim()
                break
            }
        }
        return text.lines().map { it.trim() }.filter { it.isNotEmpty() }.joinToString("\n")
    }

    private fun dispatchCompletion(
        protocol: AiProtocol,
        baseUrl: String,
        apiKey: String,
        model: String,
        prompt: String
    ): Result<String> = when (protocol) {
        AiProtocol.OPENAI -> postOpenAiChat(baseUrl, apiKey, model, prompt)
        AiProtocol.ANTHROPIC -> postAnthropicMessages(baseUrl, apiKey, model, prompt)
        AiProtocol.GEMINI -> postGeminiGenerate(baseUrl, apiKey, model, prompt)
    }

    private fun postOpenAiChat(
        baseUrl: String,
        apiKey: String,
        model: String,
        prompt: String
    ): Result<String> {
        var conn: HttpURLConnection? = null
        return try {
            val endpoint = "${normalizeOpenAiBase(baseUrl)}/chat/completions"
            conn = (validateHttpUrl(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10000
                readTimeout = 30000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("Authorization", "Bearer ${apiKey.trim()}")
            }
            val payload = JSONObject().apply {
                put("model", model.trim())
                put("messages", JSONArray().apply {
                    put(JSONObject().apply {
                        put("role", "user")
                        put("content", prompt)
                    })
                })
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()) }
            val (code, respText) = readResponse(conn)
            conn = null
            if (code !in 200..299) {
                return Result.failure(RuntimeException("OpenAI 请求失败 ($code): ${respText.take(160)}"))
            }
            val content = JSONObject(respText)
                .optJSONArray("choices")
                ?.optJSONObject(0)
                ?.optJSONObject("message")
                ?.optString("content")
                ?.trim()
                .orEmpty()
            if (content.isEmpty()) Result.failure(RuntimeException("AI 未返回内容"))
            else Result.success(content)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            conn?.disconnect()
        }
    }

    private fun postAnthropicMessages(
        baseUrl: String,
        apiKey: String,
        model: String,
        prompt: String
    ): Result<String> {
        var conn: HttpURLConnection? = null
        return try {
            val endpoint = "${normalizeAnthropicBase(baseUrl)}/messages"
            conn = (validateHttpUrl(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10000
                readTimeout = 30000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("x-api-key", apiKey.trim())
                setRequestProperty("anthropic-version", "2023-06-01")
            }
            val payload = JSONObject().apply {
                put("model", model.trim())
                put("max_tokens", 512)
                put("messages", JSONArray().apply {
                    put(JSONObject().apply {
                        put("role", "user")
                        put("content", prompt)
                    })
                })
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()) }
            val (code, respText) = readResponse(conn)
            conn = null
            if (code !in 200..299) {
                return Result.failure(RuntimeException("Anthropic 请求失败 ($code): ${respText.take(160)}"))
            }
            val arr = JSONObject(respText).optJSONArray("content")
            val text = buildString {
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val block = arr.optJSONObject(i) ?: continue
                        if (block.optString("type") == "text") {
                            append(block.optString("text"))
                        }
                    }
                }
            }.trim()
            if (text.isEmpty()) Result.failure(RuntimeException("AI 未返回内容"))
            else Result.success(text)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            conn?.disconnect()
        }
    }

    private fun postGeminiGenerate(
        baseUrl: String,
        apiKey: String,
        model: String,
        prompt: String
    ): Result<String> {
        var conn: HttpURLConnection? = null
        return try {
            val encodedModel = URLEncoder.encode(model.trim().removePrefix("models/"), "UTF-8")
            val endpoint = "${normalizeGeminiBase(baseUrl)}/models/$encodedModel:generateContent"
            conn = (validateHttpUrl(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10000
                readTimeout = 30000
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                setRequestProperty("x-goog-api-key", apiKey.trim())
            }
            val payload = JSONObject().apply {
                put("contents", JSONArray().apply {
                    put(JSONObject().apply {
                        put("parts", JSONArray().apply {
                            put(JSONObject().apply {
                                put("text", prompt)
                            })
                        })
                    })
                })
            }
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()) }
            val (code, respText) = readResponse(conn)
            conn = null
            if (code !in 200..299) {
                return Result.failure(RuntimeException("Gemini 请求失败 ($code): ${respText.take(160)}"))
            }
            val parts = JSONObject(respText)
                .optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
            val text = buildString {
                if (parts != null) {
                    for (i in 0 until parts.length()) {
                        val part = parts.optJSONObject(i) ?: continue
                        if (!part.optBoolean("thought", false)) {
                            append(part.optString("text"))
                        }
                    }
                }
            }.trim()
            if (text.isEmpty()) Result.failure(RuntimeException("AI 未返回内容"))
            else Result.success(text)
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            conn?.disconnect()
        }
    }

    private fun readResponse(conn: HttpURLConnection, maxBytes: Int = 512 * 1024): Pair<Int, String> {
        return try {
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.use { readBoundedUtf8(it, maxBytes) }.orEmpty()
            code to text
        } finally {
            conn.disconnect()
        }
    }

    private fun httpGet(url: URL, timeoutMs: Int): String? {
        val conn = (url.openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = timeoutMs
            readTimeout = timeoutMs
            setRequestProperty("User-Agent", "XWord/0.4")
        }
        return try {
            if (conn.responseCode in 200..299) {
                conn.inputStream.use { readBoundedUtf8(it, 512 * 1024) }
            } else {
                null
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun readBoundedUtf8(stream: java.io.InputStream, maxBytes: Int): String {
        val baos = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        while (total < maxBytes) {
            val toRead = minOf(buf.size, maxBytes - total)
            val n = stream.read(buf, 0, toRead)
            if (n <= 0) break
            baos.write(buf, 0, n)
            total += n
        }
        return baos.toString(Charsets.UTF_8.name())
    }
}
