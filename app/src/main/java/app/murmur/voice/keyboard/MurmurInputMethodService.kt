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
import app.murmur.voice.Diagnostics
import app.murmur.voice.MainActivity
import app.murmur.voice.MurmurApp
import app.murmur.voice.PermissionActivity
import app.murmur.voice.R
import app.murmur.voice.asr.ModelGate
import app.murmur.voice.asr.ModelLease
import app.murmur.voice.asr.ModelRepository
import app.murmur.voice.asr.Recorder
import app.murmur.voice.asr.TinyAsrEngine
import app.murmur.voice.autocorrect.AutocorrectEngine
import app.murmur.voice.data.KeyboardSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "MurmurIme"

class MurmurInputMethodService : android.inputmethodservice.InputMethodService(), MurmurKeyboardView.Listener {
    private lateinit var settings: KeyboardSettings
    private lateinit var models: ModelRepository
    private lateinit var keyboard: MurmurKeyboardView
    private val coroutineFailureHandler = CoroutineExceptionHandler { _, error ->
        Diagnostics.log(TAG, "uncaught coroutine failure", error)
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + coroutineFailureHandler)
    private val recorder = Recorder()
    private val autoCorrect: AutocorrectEngine? by lazy {
        try {
            val model = assets.open("autocorrect/student.bin").use { it.readBytes() }
            val words = assets.open("autocorrect/words.txt").use { it.readBytes().decodeToString() }
            AutocorrectEngine(model, words).also { engine ->
                settings.userWords.forEach { engine.addUserWord(it) }
            }
        } catch (t: Throwable) {
            Diagnostics.log(TAG, "autocorrect model unavailable", t)
            null
        }
    }
    private var lastHaptic = 0L
    private var pendingSuffix = ""
    private var lastCorrection: Triple<String, String, Long>? = null

    /** Pins the installed model for one dictation (ref-counted in [ModelRepository], so it cannot be freed mid-session). */
    private val modelGate = object : ModelGate {
        override suspend fun acquire(language: String): ModelLease {
            // The pack list only exists after initialization; await it instead of failing the first dictation.
            models.initialize()
            withContext(Dispatchers.Main.immediate) {
                ensureLanguage()
                refreshKeyboardLanguage()
            }
            val effective = settings.languageCode
            val pack = models.packs.value.firstOrNull {
                it.id in models.installed.value && it.languages.any { lang -> lang.code == effective }
            } ?: error("Install this language pack in Murmur settings first.")
            return ModelLease(models.acquire(pack.id), effective)
        }

        override fun release(handle: Long) = models.releaseHandle(handle)
    }

    /** Mirrors the controller's dictation state onto the keyboard view. Always called on the main thread. */
    private val dictationUi = object : DictationUi {
        override fun setDictation(preview: String, active: Boolean, processing: Boolean) {
            if (::keyboard.isInitialized) keyboard.setDictation(preview, active, processing)
        }

        override fun amplitude(level: Float) {
            if (::keyboard.isInitialized) keyboard.amplitude = level
        }

        override fun showError(message: String) {
            if (::keyboard.isInitialized) keyboard.setDictation(message, false, false)
            Toast.makeText(this@MurmurInputMethodService, message, Toast.LENGTH_LONG).show()
        }
    }

    private val dictation: DictationController by lazy {
        DictationController(
            engine = TinyAsrEngine,
            recorder = recorder,
            models = modelGate,
            ui = dictationUi,
            scope = scope,
            ioDispatcher = Dispatchers.IO,
            language = { settings.languageCode },
            onCommit = ::commitDictation,
            onHaptic = ::haptic,
        )
    }

    override fun onCreate() {
        super.onCreate()
        val container = (application as MurmurApp).container
        settings = container.settingsKeyboard
        models = container.models
        scope.launch {
            try {
                models.initialize()
                ensureLanguage()
                refreshKeyboardLanguage()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                // A broken asset or a full disk must not take the keyboard process down.
                Diagnostics.log(TAG, "model initialization failed", t)
            }
        }
    }

    override fun onCreateInputView(): View {
        window?.window?.let { WindowCompat.setDecorFitsSystemWindows(it, true) }
        keyboard = MurmurKeyboardView(this, settings)
        keyboard.listener = this
        // A recreated input view starts fresh; apply the persisted mode before it is shown so a
        // view recreation can never silently fall back to the voice canvas.
        if (settings.typedPreferred) keyboard.showKeyboard() else keyboard.showVoice()
        refreshKeyboardLanguage()
        // ...and re-apply any dictation that is still running so the new view shows it (and stays in the same
        // typed/voice mode: restoreUi only touches the dictation preview, never the mode).
        dictation.restoreUi()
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
        dictation.cancel()
        super.onFinishInput()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        // Hiding the keyboard (app auto-hide on send, back gesture, another IME taking over) ends any dictation:
        // the mic must not stay hot while the voice panel is not even visible.
        dictation.cancel()
        super.onFinishInputView(finishingInput)
    }

    override fun onWindowHidden() {
        dictation.cancel()
        super.onWindowHidden()
    }

    override fun onDestroy() {
        dictation.cancel()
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
        if (dictation.state != DictationState.IDLE) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            startActivity(Intent(this, PermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        dictation.onMicDown()
    }

    override fun onMicUp() {
        dictation.onMicUp()
    }

    /** Commits a finished dictation at the cursor, exactly as before. Text is dropped (and logged) without a connection. */
    private fun commitDictation(text: String) {
        val connection = currentInputConnection
        if (connection == null) {
            Diagnostics.log(TAG, "dictation text dropped: no input connection")
            return
        }
        val separator = if (connection.getTextBeforeCursor(1, 0)?.lastOrNull()?.isWhitespace() == false) " " else ""
        connection.commitText(separator + text + " ", 1)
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
