package app.murmur.voice.keyboard

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import androidx.core.view.WindowCompat
import app.murmur.voice.MainActivity
import app.murmur.voice.MurmurApp
import app.murmur.voice.PermissionActivity
import app.murmur.voice.R
import app.murmur.voice.asr.ModelRepository
import app.murmur.voice.asr.Recorder
import app.murmur.voice.asr.TinyAsrBridge
import app.murmur.voice.asr.TranscriptEvents
import app.murmur.voice.asr.TranscriptState
import app.murmur.voice.autocorrect.AutocorrectEngine
import app.murmur.voice.data.KeyboardSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

class MurmurInputMethodService : android.inputmethodservice.InputMethodService(), MurmurKeyboardView.Listener {
    private lateinit var settings: KeyboardSettings
    private lateinit var models: ModelRepository
    private lateinit var keyboard: MurmurKeyboardView
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val recorder = Recorder()
    private val autoCorrect: AutocorrectEngine? by lazy {
        try {
            val model = assets.open("autocorrect/student.bin").use { it.readBytes() }
            val words = assets.open("autocorrect/words.txt").use { it.readBytes().decodeToString() }
            AutocorrectEngine(model, words).also { engine ->
                settings.userWords.forEach { engine.addUserWord(it) }
            }
        } catch (_: Exception) {
            null
        }
    }
    private var session = 0L
    private var recording = false
    private var starting = false
    private var stopRequested = false
    private var finishing = false
    private var transcript = TranscriptState()
    private var recordingFile: File? = null
    private var lastHaptic = 0L
    private var pendingSuffix = ""
    private var lastCorrection: Triple<String, String, Long>? = null

    override fun onCreate() {
        super.onCreate()
        val container = (application as MurmurApp).container
        settings = container.settingsKeyboard
        models = container.models
        scope.launch { models.initialize(); ensureLanguage(); refreshKeyboardLanguage() }
    }

    override fun onCreateInputView(): View {
        window?.window?.let { WindowCompat.setDecorFitsSystemWindows(it, true) }
        keyboard = MurmurKeyboardView(this, settings)
        keyboard.listener = this
        refreshKeyboardLanguage()
        return keyboard
    }

    override fun onWindowShown() {
        super.onWindowShown()
    }

    override fun onEvaluateInputViewShown(): Boolean {
        super.onEvaluateInputViewShown()
        return true
    }

    override fun onShowInputRequested(flags: Int, configChange: Boolean): Boolean = true

    override fun onEvaluateFullscreenMode(): Boolean = false

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        settings.reload()
        pendingSuffix = ""
        lastCorrection = null
        ensureLanguage()
        refreshKeyboardLanguage()
        if (settings.typedPreferred) keyboard.showKeyboard() else keyboard.showVoice()
        keyboard.setLetterHints(emptySet())
    }

    override fun onFinishInput() {
        pendingSuffix = ""
        lastCorrection = null
        cancelDictation()
        super.onFinishInput()
    }

    override fun onDestroy() {
        cancelDictation()
        scope.cancel()
        super.onDestroy()
    }

    override fun onText(text: String) {
        val connection = currentInputConnection ?: return
        if (pendingSuffix.isNotEmpty()) currentInputConnection?.setComposingText("", 1)
        pendingSuffix = ""
        lastCorrection = null
        if (text.length == 1 && text[0] in ".!?,;:") applyAutocorrect()
        val before = connection.getTextBeforeCursor(2, 0)?.toString().orEmpty()
        val capitalized = if (settings.autoCapitalize && (before.isEmpty() || before.last() in ".!?\n")) {
            text.uppercase()
        } else text
        connection.commitText(capitalized, 1)
        updateHints(connection)
        maybeSuggest(capitalized, connection)
    }

    override fun onBackspace() {
        if (pendingSuffix.isNotEmpty()) {
            currentInputConnection?.setComposingText("", 1)
            pendingSuffix = ""
            return
        }
        val connection = currentInputConnection ?: return
        val correction = lastCorrection
        if (correction != null && SystemClock.uptimeMillis() - correction.third < 12_000) {
            val before = connection.getTextBeforeCursor(correction.second.length, 0)?.toString()
            if (before == correction.second) {
                connection.deleteSurroundingText(correction.second.length, 0)
                connection.commitText(correction.first, 1)
                val lowered = correction.first.lowercase()
                autoCorrect?.addUserWord(lowered)
                settings.addUserWord(lowered)
                lastCorrection = null
                updateHints(connection)
                return
            }
            // Deleting the space right after a correction keeps the undo window open.
            if (connection.getTextBeforeCursor(1, 0)?.toString() == " ") {
                connection.deleteSurroundingText(1, 0)
                updateHints(connection)
                return
            }
        }
        lastCorrection = null
        val selected = connection.getSelectedText(0)
        if (!selected.isNullOrEmpty()) connection.commitText("", 1)
        else connection.deleteSurroundingText(1, 0)
        updateHints(connection)
    }

    override fun onEnter() {
        cancelSuggestion()
        applyAutocorrect()
        val connection = currentInputConnection ?: return
        val action = currentInputEditorInfo.imeOptions and EditorInfo.IME_MASK_ACTION
        if (action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            connection.performEditorAction(action)
        } else sendKey(KeyEvent.KEYCODE_ENTER)
    }

    override fun onSpace() {
        acceptSuggestion()
        applyAutocorrect()
        currentInputConnection?.commitText(" ", 1)
        updateHints(currentInputConnection)
    }

    private fun suggestionsEnabled(): Boolean =
        settings.suggestions && settings.languageCode.substringBefore("-") == "en"

    private fun cancelSuggestion() {
        if (pendingSuffix.isEmpty()) return
        currentInputConnection?.setComposingText("", 1)
        pendingSuffix = ""
    }

    private fun acceptSuggestion() {
        if (pendingSuffix.isEmpty()) return
        val suffix = pendingSuffix
        pendingSuffix = ""
        currentInputConnection?.commitText(suffix, 1)
    }

    /** Show the model's completion suffix as composing text after the typed word. */
    private fun maybeSuggest(typed: String, connection: InputConnection) {
        if (!suggestionsEnabled() || typed.length != 1) return
        if (typed[0].lowercaseChar() !in 'a'..'z') return
        val context = connection.getTextBeforeCursor(200, 0)?.toString() ?: return
        val suffix = autoCorrect?.completeWord(context) ?: return
        if (suffix.isEmpty()) return
        connection.setComposingText(suffix, 1)
        pendingSuffix = suffix
    }

    private fun updateHints(connection: InputConnection?) {
        if (!settings.suggestions || settings.languageCode.substringBefore("-") != "en") {
            keyboard.setLetterHints(emptySet())
            return
        }
        val context = connection?.getTextBeforeCursor(120, 0)?.toString()
        val hints = if (context == null) emptySet() else autoCorrect?.topNextLetters(context)?.toSet() ?: emptySet()
        keyboard.setLetterHints(hints)
    }

    private fun autocorrectEnabled(): Boolean =
        settings.autocorrect && settings.languageCode.substringBefore("-") == "en"

    /**
     * Retype the word just typed if the 36 KB makes-sense model is confident it is a slip.
     * Called just before a word boundary (space, punctuation, enter) is committed.
     */
    private fun applyAutocorrect() {
        if (!autocorrectEnabled()) return
        val connection = currentInputConnection ?: return
        val before = connection.getTextBeforeCursor(160, 0)?.toString() ?: return
        if (before.isEmpty() || before.last() == ' ') return
        val corrected = autoCorrect?.fix(before) ?: return
        val typed = before.substringAfterLast(' ')
        if (corrected == typed) return
        connection.deleteSurroundingText(typed.length, 0)
        connection.commitText(corrected, 1)
        lastCorrection = Triple(typed, corrected, SystemClock.uptimeMillis())
    }

    override fun onShift() = Unit
    override fun onSymbols() = Unit
    override fun onEmoji() = Unit

    override fun onLanguage() {
        cancelSuggestion()
        val options = installedLanguages()
        if (options.size < 2) {
            Toast.makeText(this, getString(R.string.toast_install_language), Toast.LENGTH_SHORT).show()
            return
        }
        val index = options.indexOf(settings.languageCode)
        settings.updateLanguage(options[(index + 1) % options.size])
        refreshKeyboardLanguage()
    }

    override fun onPaste() {
        cancelSuggestion()
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.primaryClip?.getItemAt(0)?.text?.let { currentInputConnection?.commitText(it, 1) }
    }

    override fun onCursor(left: Boolean) {
        sendKey(if (left) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT)
    }

    override fun onToggleKeyboard() {
        cancelSuggestion()
        val switchingToTyped = keyboard.voiceFirst
        if (switchingToTyped) keyboard.showKeyboard() else keyboard.showVoice()
        settings.updateTypedPreferred(switchingToTyped)
    }

    override fun onHideKeyboard() {
        requestHideSelf(0)
    }

    override fun onSettings() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun onMicDown() {
        if (recording || starting || finishing) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            startActivity(Intent(this, PermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        startDictation()
    }

    override fun onMicUp() {
        stopRequested = true
        if (recording && !finishing) finishDictation()
    }

    private fun startDictation() {
        starting = true
        stopRequested = false
        transcript = TranscriptState()
        keyboard.setDictation("", true, false)
        haptic()
        scope.launch {
            try {
                ensureLanguage()
                val language = settings.languageCode
                val pack = models.packs.value.firstOrNull {
                    it.id in models.installed.value && it.languages.any { lang -> lang.code == language }
                } ?: error("Install this language pack in Murmur settings first.")
                val model = withContext(Dispatchers.IO) { models.load(pack.id) }
                if (stopRequested) {
                    starting = false
                    keyboard.setDictation("", false, false)
                    return@launch
                }
                session = TinyAsrBridge.nativeNewSession(model, language, 4)
                check(session != 0L)
                val file = File(cacheDir, "dictation-${SystemClock.elapsedRealtime()}.wav")
                recordingFile = file
                recorder.start(
                    file,
                    onLevel = { level -> keyboard.post { keyboard.amplitude = level } },
                    onAudio = { pcm ->
                        val events = TinyAsrBridge.nativePush(session, pcm)
                        val next = TranscriptEvents.apply(transcript, events)
                        transcript = next
                        keyboard.post { keyboard.setDictation(next.text, true, false) }
                    },
                    onError = { message -> keyboard.post { showError(message) } },
                )
                recording = true
                starting = false
            } catch (e: Exception) {
                starting = false
                showError(e.message ?: "Could not start dictation")
            }
        }
    }

    private fun finishDictation() {
        finishing = true
        keyboard.setDictation(transcript.text, true, true)
        scope.launch {
            val text = try {
                withContext(Dispatchers.IO) {
                    recorder.stop()
                    val events = if (session != 0L) TinyAsrBridge.nativeFinish(session) else "[]"
                    TranscriptEvents.apply(transcript, events).text.trim()
                }
            } catch (e: Exception) {
                showError(e.message ?: "Could not finish dictation")
                ""
            } finally {
                cleanupSession()
            }
            if (text.isNotBlank()) {
                val connection = currentInputConnection
                if (connection != null) {
                    val separator = if (connection.getTextBeforeCursor(1, 0)?.lastOrNull()?.isWhitespace() == false) " " else ""
                    connection.commitText(separator + text + " ", 1)
                }
                keyboard.postDelayed({ keyboard.setDictation("", false, false) }, 900)
            } else keyboard.setDictation("", false, false)
            finishing = false
            haptic()
        }
    }

    private fun cancelDictation() {
        stopRequested = true
        if (recording || starting) recorder.abort()
        recording = false
        starting = false
        cleanupSession()
        if (::keyboard.isInitialized) keyboard.setDictation("", false, false)
    }

    private fun cleanupSession() {
        if (session != 0L) TinyAsrBridge.nativeFreeSession(session)
        session = 0
        recording = false
        recordingFile?.delete()
        recordingFile = null
    }

    private fun ensureLanguage() {
        val options = installedLanguages()
        if (options.isNotEmpty() && settings.languageCode !in options) settings.updateLanguage(options.first())
    }

    private fun installedLanguages(): List<String> = models.packs.value
        .filter { it.id in models.installed.value }
        .flatMap { it.languages }
        .map { it.code }
        .distinct()

    private fun refreshKeyboardLanguage() {
        if (::keyboard.isInitialized) keyboard.refreshLayout(settings.languageCode)
    }

    private fun showError(message: String) {
        keyboard.setDictation(message, false, false)
        Toast.makeText(this, message, Toast.LENGTH_LONG).show()
        cleanupSession()
        starting = false
        finishing = false
    }

    private fun haptic() {
        if (!settings.haptics) return
        val now = SystemClock.uptimeMillis()
        if (now - lastHaptic > 250) {
            keyboard.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
            lastHaptic = now
        }
    }

    private fun sendKey(keyCode: Int) {
        currentInputConnection?.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        currentInputConnection?.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }
}
