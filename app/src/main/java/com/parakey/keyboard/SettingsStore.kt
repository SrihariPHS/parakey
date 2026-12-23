package com.parakey.keyboard

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class SettingsStore(context: Context) {

    private val prefs = context.getSharedPreferences("parakey_settings", Context.MODE_PRIVATE)

    var language: Int
        get() = prefs.getInt("language", 0).coerceIn(0, 4)
        set(value) { prefs.edit().putInt("language", value.coerceIn(0, 4)).apply() }

    var layoutMode: Int
        get() = prefs.getInt("layoutMode", 0).coerceIn(0, 2)
        set(value) { prefs.edit().putInt("layoutMode", value.coerceIn(0, 2)).apply() }

    var spacing: Int
        get() = prefs.getInt("spacing", 5).coerceIn(0, 8)
        set(value) { prefs.edit().putInt("spacing", value.coerceIn(0, 8)).apply() }

    var curve: Int
        get() = prefs.getInt("curve", 11).coerceIn(0, 22)
        set(value) { prefs.edit().putInt("curve", value.coerceIn(0, 22)).apply() }

    var appAware: Boolean
        get() = prefs.getBoolean("appAware", false)
        set(value) { prefs.edit().putBoolean("appAware", value).apply() }

    var silenceStop: Boolean
        get() = prefs.getBoolean("silenceStop", false)
        set(value) { prefs.edit().putBoolean("silenceStop", value).apply() }

    var grammar: Boolean
        get() = prefs.getBoolean("grammar", false)
        set(value) { prefs.edit().putBoolean("grammar", value).apply() }

    var expandShortcuts: Boolean
        get() = prefs.getBoolean("expandShortcuts", false)
        set(value) { prefs.edit().putBoolean("expandShortcuts", value).apply() }

    var rememberTouch: Boolean
        get() = prefs.getBoolean("rememberTouch", true)
        set(value) { prefs.edit().putBoolean("rememberTouch", value).apply() }

    var keyPreviews: Boolean
        get() = prefs.getBoolean("keyPreviews", true)
        set(value) { prefs.edit().putBoolean("keyPreviews", value).apply() }

    var cleanFillers: Boolean
        get() = prefs.getBoolean("cleanFillers", false)
        set(value) { prefs.edit().putBoolean("cleanFillers", value).apply() }

    var formatVoice: Boolean
        get() = prefs.getBoolean("formatVoice", false)
        set(value) { prefs.edit().putBoolean("formatVoice", value).apply() }

    var voiceEdits: Boolean
        get() = prefs.getBoolean("voiceEdits", false)
        set(value) { prefs.edit().putBoolean("voiceEdits", value).apply() }

    var customHaptics: Boolean
        get() = prefs.getBoolean("customHaptics", false)
        set(value) { prefs.edit().putBoolean("customHaptics", value).apply() }

    var correctionLevel: Int
        get() = prefs.getInt("correctionLevel", 1).coerceIn(0, 2)
        set(value) { prefs.edit().putInt("correctionLevel", value.coerceIn(0, 2)).apply() }

    var hapticPower: Int
        get() = prefs.getInt("hapticPower", 45).coerceIn(5, 100)
        set(value) { prefs.edit().putInt("hapticPower", value.coerceIn(5, 100)).apply() }

    var hapticLength: Int
        get() = prefs.getInt("hapticLength", 10).coerceIn(5, 40)
        set(value) { prefs.edit().putInt("hapticLength", value.coerceIn(5, 40)).apply() }

    var holdDelay: Int
        get() = prefs.getInt("holdDelay", 400).coerceIn(200, 650)
        set(value) { prefs.edit().putInt("holdDelay", value.coerceIn(200, 650)).apply() }

    var cursorStep: Int
        get() = prefs.getInt("cursorStep", 16).coerceIn(8, 24)
        set(value) { prefs.edit().putInt("cursorStep", value.coerceIn(8, 24)).apply() }

    var learnPhrases: Boolean
        get() = prefs.getBoolean("learn_phrases", false)
        set(value) { prefs.edit().putBoolean("learn_phrases", value).apply() }

    var heightPercent: Int
        get() = prefs.getInt("row_percent", 100).coerceIn(80, 125)
        set(value) { prefs.edit().putInt("row_percent", value.coerceIn(80, 125)).apply() }

    var widthPercent: Int
        get() = prefs.getInt("width_percent", 100).coerceIn(75, 100)
        set(value) { prefs.edit().putInt("width_percent", value.coerceIn(75, 100)).apply() }

    var alignment: Int
        get() = prefs.getInt("alignment", 0).coerceIn(-1, 1)
        set(value) { prefs.edit().putInt("alignment", value.coerceIn(-1, 1)).apply() }

    var theme: String
        get() = prefs.getString("theme", "system") ?: "system"
        set(value) {
            prefs.edit().putString("theme", value).apply()
        }

    var accent: String
        get() = prefs.getString("accent", "mint") ?: "mint"
        set(value) {
            prefs.edit().putString("accent", value).apply()
        }

    var numberRowEnabled: Boolean
        get() = prefs.getBoolean("number_row", true)
        set(value) {
            prefs.edit().putBoolean("number_row", value).apply()
        }

    var autoUpdateCheck: Boolean
        get() = prefs.getBoolean("auto_update_check", true)
        set(value) {
            prefs.edit().putBoolean("auto_update_check", value).apply()
        }

    var autoUpdateDownload: Boolean
        get() = prefs.getBoolean("auto_update_download", false)
        set(value) {
            prefs.edit().putBoolean("auto_update_download", value).apply()
        }

    var updateChannel: String
        get() = prefs.getString("update_channel", "stable") ?: "stable"
        set(value) {
            prefs.edit().putString("update_channel", value).apply()
        }

    var lastUpdateCheck: Long
        get() = prefs.getLong("last_update_check", 0L)
        set(value) {
            prefs.edit().putLong("last_update_check", value).apply()
        }

    var dismissedUpdateVersion: String
        get() = prefs.getString("dismissed_update_version", "") ?: ""
        set(value) {
            prefs.edit().putString("dismissed_update_version", value).apply()
        }

    var smartPunctuation: Boolean
        get() = prefs.getBoolean("smart_punctuation", true)
        set(value) {
            prefs.edit().putBoolean("smart_punctuation", value).apply()
        }

    var numericPadEnabled: Boolean
        get() = prefs.getBoolean("numeric_pad", true)
        set(value) {
            prefs.edit().putBoolean("numeric_pad", value).apply()
        }

    var hapticsEnabled: Boolean
        get() = prefs.getBoolean("haptics", true)
        set(value) {
            prefs.edit().putBoolean("haptics", value).apply()
        }

    var soundEnabled: Boolean
        get() = prefs.getBoolean("sound", true)
        set(value) {
            prefs.edit().putBoolean("sound", value).apply()
        }

    var showLivePreview: Boolean
        get() = prefs.getBoolean("live_preview", false)
        set(value) {
            prefs.edit().putBoolean("live_preview", value).apply()
        }

    var hasCompletedOnboarding: Boolean
        get() = prefs.getBoolean("onboarding_done", false)
        set(value) {
            prefs.edit().putBoolean("onboarding_done", value).apply()
        }

    var autocorrectEnabled: Boolean
        get() = prefs.getBoolean("autocorrect", true)
        set(value) {
            prefs.edit().putBoolean("autocorrect", value).apply()
        }

    var suggestionsEnabled: Boolean
        get() = prefs.getBoolean("suggestions", true)
        set(value) {
            prefs.edit().putBoolean("suggestions", value).apply()
        }

    var autoCapitalizeEnabled: Boolean
        get() = prefs.getBoolean("auto_capitalize", true)
        set(value) {
            prefs.edit().putBoolean("auto_capitalize", value).apply()
        }

    private val listSeparator = "\u001F"

    private var personalSource: String? = null
    private var personalParsed: Set<String> = emptySet()

    // Read on every key, so only parse it again when the saved text changes.
    var personalWords: Set<String>
        get() {
            val saved = prefs.getString("personal_words", "").orEmpty()
            if (saved != personalSource) {
                personalParsed = saved.split(listSeparator).map { it.trim() }.filter { it.isNotBlank() }.toSet()
                personalSource = saved
            }
            return personalParsed
        }
        set(value) {
            prefs.edit().putString("personal_words", value.take(250).joinToString(listSeparator)).apply()
        }

    val voiceAliases: Map<String, String>
        get() {
            val aliases = JSONObject(prefs.getString("voice_aliases", "{}") ?: "{}")
            val words = personalWords
            return aliases.keys().asSequence().filter { aliases.optString(it) in words }
                .associateWith { aliases.getString(it) }
        }

    fun addPersonalWord(word: String, spokenAs: String = "") {
        val clean = word.trim()
        if (clean.length < 2) return
        personalWords = setOf(clean) + personalWords
        val phrase = spokenAs.trim().lowercase()
        if (phrase.isNotEmpty() && phrase.length <= 64) {
            val aliases = JSONObject(voiceAliases.filterValues { it != clean })
            aliases.put(phrase, clean)
            prefs.edit().putString("voice_aliases", aliases.toString()).apply()
        }
    }

    fun removePersonalWord(word: String) {
        personalWords = personalWords - word
        prefs.edit().putString("voice_aliases", JSONObject(voiceAliases).toString()).apply()
    }

    var glideTyping: Boolean
        get() = prefs.getBoolean("glide", false)
        set(value) { prefs.edit().putBoolean("glide", value).apply() }

    var adaptiveTouch: Boolean
        get() = prefs.getBoolean("adaptive_touch", true)
        set(value) { prefs.edit().putBoolean("adaptive_touch", value).apply() }

    var compactKeys: Boolean
        get() = prefs.getBoolean("compact_keys", false)
        set(value) { prefs.edit().putBoolean("compact_keys", value).apply() }

    var roundedKeys: Boolean
        get() = prefs.getBoolean("rounded_keys", true)
        set(value) { prefs.edit().putBoolean("rounded_keys", value).apply() }

    var spokenPunctuation: Boolean
        get() = prefs.getBoolean("spoken_punctuation", false)
        set(value) { prefs.edit().putBoolean("spoken_punctuation", value).apply() }

    var keepClips: Boolean
        get() = prefs.getBoolean("keep_clips", true)
        set(value) {
            prefs.edit().putBoolean("keep_clips", value).apply()
            if (!value) clearClipboardHistory()
        }

    // Existing saved clips remain available until the user switches history off.
    data class Clip(val text: String, val saved: Long, val pinned: Boolean = false)

    internal fun clips(now: Long = System.currentTimeMillis()): List<Clip> {
        val json = prefs.getString("clips", null)
        if (json == null) {
            val legacy = prefs.getString("clipboard_history", "").orEmpty().split('\u001F')
                .filter { it.isNotEmpty() }.map { Clip(it, now) }
            if (legacy.isNotEmpty()) saveClips(legacy)
            return legacy
        }
        val data = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        val items = buildList {
            for (i in 0 until data.length()) {
                val item = data.optJSONObject(i) ?: continue
                val clip = Clip(item.optString("text"), item.optLong("saved"), item.optBoolean("pin"))
                if (clip.pinned || now - clip.saved in 0 until 3_600_000L) add(clip)
            }
        }
        if (items.size != data.length()) saveClips(items)
        return items
    }

    private fun saveClips(items: List<Clip>) {
        val data = JSONArray()
        for (item in items) data.put(JSONObject().put("text", item.text).put("saved", item.saved).put("pin", item.pinned))
        prefs.edit().remove("clipboard_history").putString("clips", data.toString()).apply()
    }

    val clipboardHistory: List<String> get() = clips().map { it.text }

    fun addClipboardHistory(text: String) {
        if (!keepClips || text.isEmpty() || text.length > 4096) return
        val items = clips()
        if (items.any { it.pinned && it.text == text }) return
        saveClips(items.filter { it.pinned } + Clip(text, System.currentTimeMillis()) +
            items.filter { !it.pinned && it.text != text }.take(9))
    }

    private fun clearClipboardHistory() = saveClips(emptyList())

    var emojiRecents: List<String>
        get() = prefs.getString("emoji_recents", "")
            .orEmpty()
            .split(listSeparator)
            .filter { it.isNotBlank() }
        set(value) {
            prefs.edit().putString("emoji_recents", value.take(8).joinToString(listSeparator)).apply()
        }

    fun addEmojiRecent(emoji: String) {
        val clean = emoji.trim()
        if (clean.isEmpty()) return
        emojiRecents = listOf(clean) + emojiRecents.filter { it != clean }
    }
}
