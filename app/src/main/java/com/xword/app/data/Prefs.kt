package com.xword.app.data

import android.content.Context

class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("xword_prefs", Context.MODE_PRIVATE)

    var autoSaveOnLookup: Boolean
        get() = sp.getBoolean("auto_save", true)
        set(value) = sp.edit().putBoolean("auto_save", value).apply()

    var autoSpeakOnLookup: Boolean
        get() = sp.getBoolean("auto_speak", false)
        set(value) = sp.edit().putBoolean("auto_speak", value).apply()

    /** 2 = US English (美音), 1 = UK English (英音) */
    var accentType: Int
        get() = sp.getInt("accent_type", 2)
        set(value) = sp.edit().putInt("accent_type", value).apply()

    /** Daily review goal: 10 / 20 / 30 / 50 / 0 (unlimited) */
    var dailyReviewLimit: Int
        get() = sp.getInt("daily_review_limit", 20)
        set(value) = sp.edit().putInt("daily_review_limit", value).apply()

    var reminderEnabled: Boolean
        get() = sp.getBoolean("reminder_enabled", false)
        set(value) = sp.edit().putBoolean("reminder_enabled", value).apply()

    var reminderHour: Int
        get() = sp.getInt("reminder_hour", 21)
        set(value) = sp.edit().putInt("reminder_hour", value.coerceIn(0, 23)).apply()

    var reminderMinute: Int
        get() = sp.getInt("reminder_minute", 0)
        set(value) = sp.edit().putInt("reminder_minute", value.coerceIn(0, 59)).apply()

    var debugCaptureBanner: Boolean
        get() = sp.getBoolean("debug_capture_banner", false)
        set(value) = sp.edit().putBoolean("debug_capture_banner", value).apply()

    var aiAutoExplain: Boolean
        get() = sp.getBoolean("ai_auto_explain", false)
        set(value) = sp.edit().putBoolean("ai_auto_explain", value).apply()

    /** Protocol tag: "openai" | "anthropic" | "gemini" */
    var aiProtocol: String
        get() = sp.getString("ai_protocol", AiProtocol.OPENAI.id).orEmpty().ifBlank { AiProtocol.OPENAI.id }
        set(value) = sp.edit().putString("ai_protocol", value).apply()

    var aiBaseUrl: String
        get() = sp.getString("ai_base_url", "").orEmpty()
        set(value) = sp.edit().putString("ai_base_url", value.trim()).apply()

    var aiApiKey: String
        get() = sp.getString("ai_api_key", "").orEmpty()
        set(value) = sp.edit().putString("ai_api_key", value.trim()).apply()

    var aiModel: String
        get() = sp.getString("ai_model", "").orEmpty()
        set(value) = sp.edit().putString("ai_model", value.trim()).apply()

    fun isAiConfigured(): Boolean = aiBaseUrl.isNotBlank() && aiApiKey.isNotBlank() && aiModel.isNotBlank()

    // ==================== AI TTS Preferences ====================

    var aiTtsEnabled: Boolean
        get() = sp.getBoolean("ai_tts_enabled", false)
        set(value) = sp.edit().putBoolean("ai_tts_enabled", value).apply()

    /** Protocol tag: "openai" | "gemini" */
    var aiTtsProtocol: String
        get() = sp.getString("ai_tts_protocol", TtsProtocol.OPENAI.id).orEmpty().ifBlank { TtsProtocol.OPENAI.id }
        set(value) = sp.edit().putString("ai_tts_protocol", value).apply()

    var aiTtsReuseAiCredentials: Boolean
        get() = sp.getBoolean("ai_tts_reuse_ai_creds", true)
        set(value) = sp.edit().putBoolean("ai_tts_reuse_ai_creds", value).apply()

    var aiTtsBaseUrl: String
        get() = sp.getString("ai_tts_base_url", "").orEmpty()
        set(value) = sp.edit().putString("ai_tts_base_url", value.trim()).apply()

    var aiTtsApiKey: String
        get() = sp.getString("ai_tts_api_key", "").orEmpty()
        set(value) = sp.edit().putString("ai_tts_api_key", value.trim()).apply()

    var aiTtsModel: String
        get() = sp.getString("ai_tts_model", "").orEmpty()
        set(value) = sp.edit().putString("ai_tts_model", value.trim()).apply()

    var aiTtsVoice: String
        get() = sp.getString("ai_tts_voice", "").orEmpty()
        set(value) = sp.edit().putString("ai_tts_voice", value.trim()).apply()

    /** Scope tag: "sentence_only" | "all" */
    var aiTtsScope: String
        get() = sp.getString("ai_tts_scope", TtsScope.SENTENCE_ONLY.id).orEmpty().ifBlank { TtsScope.SENTENCE_ONLY.id }
        set(value) = sp.edit().putString("ai_tts_scope", value).apply()

    /** Audio cache cap in MB: 30 / 50 (default) / 100 / 0 (unlimited) */
    var audioCacheLimitMb: Int
        get() = sp.getInt("audio_cache_limit_mb", 50)
        set(value) = sp.edit().putInt("audio_cache_limit_mb", value.coerceAtLeast(0)).apply()

    fun effectiveTtsBaseUrl(): String = if (aiTtsReuseAiCredentials) aiBaseUrl else aiTtsBaseUrl

    fun effectiveTtsApiKey(): String = if (aiTtsReuseAiCredentials) aiApiKey else aiTtsApiKey

    fun isAiTtsConfigured(): Boolean =
        aiTtsEnabled && effectiveTtsBaseUrl().isNotBlank() && effectiveTtsApiKey().isNotBlank() && aiTtsModel.isNotBlank()

    fun formattedReminderTime(): String = "%02d:%02d".format(reminderHour, reminderMinute)
}
