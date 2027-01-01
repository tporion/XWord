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

    var autoSpeakOnFlashcard: Boolean
        get() = sp.getBoolean("auto_speak_flashcard", false)
        set(value) = sp.edit().putBoolean("auto_speak_flashcard", value).apply()

    var wordCasingMigratedV1: Boolean
        get() = sp.getBoolean("word_casing_migrated_v1", false)
        set(value) = sp.edit().putBoolean("word_casing_migrated_v1", value).apply()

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
        set(value) = sp.edit().putString("ai_protocol", AiProtocol.fromId(value).id).apply()

    init {
        ensureAiProfilesMigrated()
    }

    private fun ensureAiProfilesMigrated() {
        if (sp.getBoolean("ai_profiles_migrated_v1", false)) return
        val legacyProtocol = AiProtocol.fromId(sp.getString("ai_protocol", AiProtocol.OPENAI.id)).id
        val legacyUrl = sp.getString("ai_base_url", "").orEmpty().trim()
        val legacyKey = sp.getString("ai_api_key", "").orEmpty().trim()
        val legacyModel = sp.getString("ai_model", "").orEmpty().trim()
        val editor = sp.edit()
        if (legacyUrl.isNotEmpty() && sp.getString("ai_base_url_$legacyProtocol", null).isNullOrEmpty()) {
            editor.putString("ai_base_url_$legacyProtocol", legacyUrl)
        }
        if (legacyKey.isNotEmpty() && sp.getString("ai_api_key_$legacyProtocol", null).isNullOrEmpty()) {
            editor.putString("ai_api_key_$legacyProtocol", legacyKey)
        }
        if (legacyModel.isNotEmpty() && sp.getString("ai_model_$legacyProtocol", null).isNullOrEmpty()) {
            editor.putString("ai_model_$legacyProtocol", legacyModel)
        }
        editor.putBoolean("ai_profiles_migrated_v1", true).apply()
    }

    fun getAiBaseUrl(protocol: AiProtocol): String =
        sp.getString("ai_base_url_${protocol.id}", "").orEmpty()

    fun getAiApiKey(protocol: AiProtocol): String =
        sp.getString("ai_api_key_${protocol.id}", "").orEmpty()

    fun getAiModel(protocol: AiProtocol): String =
        sp.getString("ai_model_${protocol.id}", "").orEmpty()

    fun saveAiProfile(protocol: AiProtocol, baseUrl: String, apiKey: String, model: String) {
        sp.edit()
            .putString("ai_base_url_${protocol.id}", baseUrl.trim())
            .putString("ai_api_key_${protocol.id}", apiKey.trim())
            .putString("ai_model_${protocol.id}", model.trim())
            .apply()
    }

    var aiBaseUrl: String
        get() = getAiBaseUrl(AiProtocol.fromId(aiProtocol))
        set(value) = sp.edit().putString("ai_base_url_${AiProtocol.fromId(aiProtocol).id}", value.trim()).apply()

    var aiApiKey: String
        get() = getAiApiKey(AiProtocol.fromId(aiProtocol))
        set(value) = sp.edit().putString("ai_api_key_${AiProtocol.fromId(aiProtocol).id}", value.trim()).apply()

    var aiModel: String
        get() = getAiModel(AiProtocol.fromId(aiProtocol))
        set(value) = sp.edit().putString("ai_model_${AiProtocol.fromId(aiProtocol).id}", value.trim()).apply()

    /** Default sentence translation engine: "google" | "ai" */
    var defaultTranslationEngine: String
        get() = TranslationEngine.fromId(
            sp.getString("default_translation_engine", TranslationEngine.GOOGLE.id)
        ).id
        set(value) = sp.edit()
            .putString("default_translation_engine", TranslationEngine.fromId(value).id)
            .apply()

    fun isAiConfigured(): Boolean = aiBaseUrl.isNotBlank() && aiApiKey.isNotBlank() && aiModel.isNotBlank()

    // ==================== Built-in Neural TTS Preferences (Zero-Config) ====================

    /** Free built-in Microsoft Edge Neural TTS (enabled by default for natural unified voice) */
    var neuralTtsEnabled: Boolean
        get() = sp.getBoolean("neural_tts_enabled", true)
        set(value) = sp.edit().putBoolean("neural_tts_enabled", value).apply()

    /** Neural voice ShortName (e.g. "en-US-EmmaMultilingualNeural") */
    var neuralVoice: String
        get() = sp.getString("neural_voice", NeuralVoice.US_EMMA.shortName)
            .orEmpty()
            .ifBlank { NeuralVoice.US_EMMA.shortName }
        set(value) = sp.edit().putString("neural_voice", value.trim()).apply()

    /** Scope tag: "all" (unified word + sentence) | "sentence_only" */
    var neuralTtsScope: String
        get() = sp.getString("neural_tts_scope", TtsScope.ALL.id).orEmpty().ifBlank { TtsScope.ALL.id }
        set(value) = sp.edit().putString("neural_tts_scope", value).apply()

    /** Audio cache cap in MB: 30 / 50 (default) / 100 / 0 (unlimited) */
    var audioCacheLimitMb: Int
        get() = sp.getInt("audio_cache_limit_mb", 50)
        set(value) = sp.edit().putInt("audio_cache_limit_mb", value.coerceAtLeast(0)).apply()

    fun formattedReminderTime(): String = "%02d:%02d".format(reminderHour, reminderMinute)
}
