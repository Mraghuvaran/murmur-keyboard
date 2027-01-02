package app.murmur.voice.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit

class KeyboardSettings(context: Context) {
    private val prefs = context.getSharedPreferences("keyboard_settings", Context.MODE_PRIVATE)
    var haptics by mutableStateOf(prefs.getBoolean("haptics", true)); private set
    var numberRow by mutableStateOf(prefs.getBoolean("number_row", true)); private set
    var largeText by mutableStateOf(prefs.getBoolean("large_text", false)); private set
    var autoCapitalize by mutableStateOf(prefs.getBoolean("auto_capitalize", true)); private set
    var keyboardHeight by mutableStateOf(prefs.getInt("keyboard_height", 1)); private set
    var typedPreferred by mutableStateOf(prefs.getBoolean("typed_preferred", false)); private set
    var autocorrect by mutableStateOf(prefs.getBoolean("autocorrect", true)); private set
    var suggestions by mutableStateOf(prefs.getBoolean("suggestions", true)); private set
    var keySounds by mutableStateOf(prefs.getBoolean("key_sounds", true)); private set
    var rainbowTaps by mutableStateOf(prefs.getBoolean("rainbow_taps", true)); private set
    var userWords: Set<String> by mutableStateOf(prefs.getStringSet("user_words", emptySet()) ?: emptySet()); private set
    var languageCode by mutableStateOf(prefs.getString("language", "en") ?: "en"); private set

    fun updateHaptics(value: Boolean) { prefs.edit { putBoolean("haptics", value) }; haptics = value }
    fun updateNumberRow(value: Boolean) { prefs.edit { putBoolean("number_row", value) }; numberRow = value }
    fun updateLargeText(value: Boolean) { prefs.edit { putBoolean("large_text", value) }; largeText = value }
    fun updateAutoCapitalize(value: Boolean) { prefs.edit { putBoolean("auto_capitalize", value) }; autoCapitalize = value }
    fun updateKeyboardHeight(value: Int) { prefs.edit { putInt("keyboard_height", value) }; keyboardHeight = value }
    fun updateTypedPreferred(value: Boolean) { prefs.edit { putBoolean("typed_preferred", value) }; typedPreferred = value }
    fun updateAutocorrect(value: Boolean) { prefs.edit { putBoolean("autocorrect", value) }; autocorrect = value }
    fun updateSuggestions(value: Boolean) { prefs.edit { putBoolean("suggestions", value) }; suggestions = value }
    fun updateKeySounds(value: Boolean) { prefs.edit { putBoolean("key_sounds", value) }; keySounds = value }
    fun updateRainbowTaps(value: Boolean) { prefs.edit { putBoolean("rainbow_taps", value) }; rainbowTaps = value }
    fun addUserWord(word: String) {
        val lower = word.lowercase()
        if (lower.length < 2) return
        val next = userWords + lower
        prefs.edit { putStringSet("user_words", next) }
        userWords = next
    }
    fun updateLanguage(value: String) { prefs.edit { putString("language", value) }; languageCode = value }

    fun reload() {
        haptics = prefs.getBoolean("haptics", true)
        numberRow = prefs.getBoolean("number_row", true)
        largeText = prefs.getBoolean("large_text", false)
        autoCapitalize = prefs.getBoolean("auto_capitalize", true)
        keyboardHeight = prefs.getInt("keyboard_height", 1)
        typedPreferred = prefs.getBoolean("typed_preferred", false)
        autocorrect = prefs.getBoolean("autocorrect", true)
        suggestions = prefs.getBoolean("suggestions", true)
        keySounds = prefs.getBoolean("key_sounds", true)
        rainbowTaps = prefs.getBoolean("rainbow_taps", true)
        userWords = prefs.getStringSet("user_words", emptySet()) ?: emptySet()
        languageCode = prefs.getString("language", "en") ?: "en"
    }
}
