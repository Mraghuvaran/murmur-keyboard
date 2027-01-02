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
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.Executors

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
    private var hintsJob: Job? = null
    private var typingAssistJob: Job? = null
    @Volatile private var assistGeneration = 0L
    @Volatile private var fixCache: FixCache? = null
    private val assistExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "murmur-assist").apply { isDaemon = true }
    }
    private val assistDispatcher = assistExecutor.asCoroutineDispatcher()
    private data class FixCache(val context: String, val result: String?)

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
            val resolved = models.resolve(effective)
                ?: error("Install this language pack in Murmur settings first.")
            return ModelLease(models.acquire(resolved.packId), resolved.language)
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
        ImeInputBridge.attach(this)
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
        // Parse the 36 KB autocorrect model before the first key press so typing never pays for it.
        scope.launch(Dispatchers.Default) {
            try {
                autoCorrect
            } catch (t: Throwable) {
                Diagnostics.log(TAG, "autocorrect warm-up failed", t)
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
        updateAutoCaps(currentInputConnection)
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
        invalidateAssists()
        ensureLanguage()
        refreshKeyboardLanguage()
        if (settings.typedPreferred) keyboard.showKeyboard() else keyboard.showVoice()
        keyboard.setLetterHints(emptySet())
        updateAutoCaps(currentInputConnection)
    }

    override fun onUpdateSelection(
        oldSelStart: Int,
        oldSelEnd: Int,
        newSelStart: Int,
        newSelEnd: Int,
        candidatesStart: Int,
        candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        if (newSelStart == newSelEnd) updateAutoCaps(currentInputConnection)
    }

    override fun onFinishInput() {
        pendingSuffix = ""
        lastCorrection = null
        invalidateAssists()
        dictation.cancel()
        super.onFinishInput()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        // Hiding the keyboard (app auto-hide on send, back gesture, another IME taking over) ends any dictation:
        // the mic must not stay hot while the voice panel is not even visible.
        invalidateAssists()
        dictation.cancel()
        super.onFinishInputView(finishingInput)
    }

    override fun onWindowHidden() {
        invalidateAssists()
        dictation.cancel()
        super.onWindowHidden()
    }

    override fun onDestroy() {
        ImeInputBridge.detach(this)
        dictation.cancel()
        invalidateAssists()
        scope.cancel()
        assistDispatcher.close()
        super.onDestroy()
    }

    override fun onText(text: String) {
        val connection = currentInputConnection ?: return
        if (pendingSuffix.isNotEmpty()) currentInputConnection?.setComposingText("", 1)
        pendingSuffix = ""
        lastCorrection = null
        if (text.length == 1 && text[0] in ".!?,;:") applyAutocorrect()
        // Case is already decided by the keyboard view's Shift / auto-shift state; commit verbatim.
        connection.commitText(text, 1)
        // Input is committed synchronously; language-model assists run off the main thread.
        val isLetter = text.length == 1 && text[0].lowercaseChar() in 'a'..'z'
        scheduleAssists(connection, allowTypingAssist = isLetter)
        updateAutoCaps(connection)
    }

    override fun onBackspace() {
        if (pendingSuffix.isNotEmpty()) {
            currentInputConnection?.setComposingText("", 1)
            pendingSuffix = ""
            updateAutoCaps(currentInputConnection)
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
                fixCache = null
                lastCorrection = null
                scheduleAssists(connection, allowTypingAssist = false)
                updateAutoCaps(connection)
                return
            }
            // Deleting the space right after a correction keeps the undo window open.
            if (connection.getTextBeforeCursor(1, 0)?.toString() == " ") {
                connection.deleteSurroundingText(1, 0)
                scheduleAssists(connection, allowTypingAssist = false)
                updateAutoCaps(connection)
                return
            }
        }
        lastCorrection = null
        val selected = connection.getSelectedText(0)
        if (!selected.isNullOrEmpty()) connection.commitText("", 1)
        else connection.deleteSurroundingText(1, 0)
        scheduleAssists(connection, allowTypingAssist = false)
        updateAutoCaps(connection)
    }

    override fun onEnter() {
        cancelSuggestion()
        applyAutocorrect()
        val connection = currentInputConnection ?: return
        val action = currentInputEditorInfo.imeOptions and EditorInfo.IME_MASK_ACTION
        if (action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED) {
            connection.performEditorAction(action)
        } else sendKey(KeyEvent.KEYCODE_ENTER)
        updateAutoCaps(currentInputConnection)
    }

    override fun onSpace() {
        acceptSuggestion()
        applyAutocorrect()
        val connection = currentInputConnection ?: return
        connection.commitText(" ", 1)
        scheduleAssists(connection, allowTypingAssist = false)
        updateAutoCaps(connection)
    }

    private fun suggestionsEnabled(): Boolean =
        settings.suggestions && settings.languageCode.substringBefore("-") == "en"

    private fun cancelSuggestion() {
        invalidateAssists()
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

    private fun invalidateAssists() {
        assistGeneration++
        hintsJob?.cancel()
        hintsJob = null
        typingAssistJob?.cancel()
        typingAssistJob = null
    }

    /**
     * Typing assists without blocking the input path:
     *  - next-letter hints run on a dedicated single worker (one fast forward pass, in order);
     *  - autocorrect precompute and word completion run after a short debounce on Dispatchers.Default,
     *    so fast typing never pays for the 36 KB rollout and stale work is dropped by generation.
     * Every result is applied on the main thread only when the generation and text context still match.
     */
    private fun scheduleAssists(connection: InputConnection, allowTypingAssist: Boolean) {
        val gen = ++assistGeneration
        hintsJob?.cancel()
        hintsJob = null
        typingAssistJob?.cancel()
        typingAssistJob = null
        val context = connection.getTextBeforeCursor(200, 0)?.toString()
        if (context == null) {
            keyboard.setLetterHints(emptySet())
            return
        }
        val english = settings.languageCode.substringBefore("-") == "en"
        val wantsHints = settings.suggestions && english
        if (wantsHints) {
            hintsJob = scope.launch(assistDispatcher) {
                if (gen != assistGeneration) return@launch
                val hints = autoCorrect?.topNextLetters(context.takeLast(120))?.toSet() ?: emptySet()
                if (gen != assistGeneration) return@launch
                withContext(Dispatchers.Main.immediate) {
                    if (gen == assistGeneration && ::keyboard.isInitialized) keyboard.setLetterHints(hints)
                }
            }
        } else {
            keyboard.setLetterHints(emptySet())
        }
        val wantsFix = allowTypingAssist && autocorrectEnabled()
        val wantsSuggestion = allowTypingAssist && suggestionsEnabled()
        if (!wantsFix && !wantsSuggestion) return
        val fixContext = context.takeLast(160)
        typingAssistJob = scope.launch(Dispatchers.Default) {
            delay(TYPING_ASSIST_DEBOUNCE_MS)
            if (gen != assistGeneration) return@launch
            val engine = autoCorrect ?: return@launch
            if (wantsFix) {
                val fix = engine.fix(fixContext)
                fixCache = FixCache(fixContext, fix)
            }
            if (!wantsSuggestion || gen != assistGeneration) return@launch
            val suffix = engine.completeWord(context) ?: return@launch
            if (suffix.isEmpty() || gen != assistGeneration) return@launch
            withContext(Dispatchers.Main.immediate) {
                if (gen != assistGeneration || pendingSuffix.isNotEmpty()) return@withContext
                val current = currentInputConnection ?: return@withContext
                if (current !== connection) return@withContext
                if (current.getTextBeforeCursor(200, 0)?.toString() != context) return@withContext
                current.setComposingText(suffix, 1)
                pendingSuffix = suffix
            }
        }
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
        // The same correction is usually already precomputed in the background while typing; the
        // synchronous fallback keeps behaviour intact when the user outruns the assist worker.
        val cached = fixCache
        val corrected = if (cached != null && cached.context == before) {
            cached.result
        } else {
            val computed = autoCorrect?.fix(before)
            fixCache = FixCache(before, computed)
            computed
        } ?: return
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
        updateAutoCaps(currentInputConnection)
    }

    override fun onPaste() {
        cancelSuggestion()
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.primaryClip?.getItemAt(0)?.text?.let { pasted ->
            val connection = currentInputConnection
            connection?.commitText(pasted, 1)
            updateAutoCaps(connection)
        }
    }

    override fun onCursor(left: Boolean) {
        cancelSuggestion()
        sendKey(if (left) KeyEvent.KEYCODE_DPAD_LEFT else KeyEvent.KEYCODE_DPAD_RIGHT)
        updateAutoCaps(currentInputConnection)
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
        updateAutoCaps(connection)
    }

    /** Inserts dictated text from the floating bubble directly into the focused editor when active. */
    internal fun commitExternalDictation(text: String): Boolean {
        val clean = text.trim()
        if (clean.isEmpty()) return false
        val connection = currentInputConnection ?: return false
        val separator = if (connection.getTextBeforeCursor(1, 0)?.lastOrNull()?.isWhitespace() == false) " " else ""
        val committed = connection.commitText(separator + clean + " ", 1)
        if (committed) updateAutoCaps(connection)
        return committed
    }

    /** Keeps the keyboard's auto-shift indicator in sync with the text before the cursor. */
    private fun updateAutoCaps(connection: InputConnection?) {
        if (!::keyboard.isInitialized) return
        val expected = settings.autoCapitalize && connection != null &&
            AutoCaps.isSentenceStart(connection.getTextBeforeCursor(4, 0)?.toString().orEmpty())
        keyboard.setAutoCaps(expected)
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
        // The dedicated `en` pack and the older `en-ru-uk` pack both cover English; expose only the
        // new model's en-US entry so the language key cycles between distinct languages.
        .let { codes -> if ("en-US" in codes) codes.filter { it != "en" } else codes }

    private fun refreshKeyboardLanguage() {
        if (::keyboard.isInitialized) keyboard.refreshLayout(settings.languageCode)
    }

    private fun haptic() {
        if (!settings.haptics) return
        val now = SystemClock.uptimeMillis()
        if (now - lastHaptic > 250) {
            if (::keyboard.isInitialized) keyboard.hapticTick()
            lastHaptic = now
        }
    }

    private fun sendKey(keyCode: Int) {
        currentInputConnection?.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
        currentInputConnection?.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
    }

    private companion object {
        const val TYPING_ASSIST_DEBOUNCE_MS = 55L
    }
}

/**
 * In-process bridge letting the floating bubble commit finished dictation straight into Murmur's
 * active [InputConnection] without needing Accessibility permission when Murmur Keyboard is open.
 */
object ImeInputBridge {
    @Volatile
    private var ime: MurmurInputMethodService? = null

    fun attach(service: MurmurInputMethodService) {
        ime = service
    }

    fun detach(service: MurmurInputMethodService) {
        if (ime === service) ime = null
    }

    fun commitText(text: String): Boolean = ime?.commitExternalDictation(text) == true
}
