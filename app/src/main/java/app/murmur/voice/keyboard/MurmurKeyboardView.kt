package app.murmur.voice.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import app.murmur.voice.data.KeyboardSettings
import kotlin.math.abs
import kotlin.math.roundToInt

@SuppressLint("ViewConstructor")
class MurmurKeyboardView(context: Context, private val settings: KeyboardSettings) : View(context) {
    interface Listener {
        fun onText(text: String)
        fun onBackspace()
        fun onEnter()
        fun onSpace()
        fun onShift()
        fun onSymbols()
        fun onEmoji()
        fun onLanguage()
        fun onPaste()
        fun onCursor(left: Boolean)
        fun onMicDown()
        fun onMicUp()
        fun onToggleKeyboard()
    }

    var listener: Listener? = null
    var mode = KeyboardMode.LETTERS
        private set
    var language = settings.languageCode
        private set
    var dictating = false
        private set
    var dictationProcessing = false
        private set
    var dictationPreview = ""
        private set
    var voiceFirst = true
        private set
    var amplitude = 0f
        set(value) { field = value; invalidate() }

    private val density = resources.displayMetrics.density
    private val padding = 5 * density
    private val gap = 5 * density
    private val toolbarHeight = 44 * density
    private val rowHeight get() = (if (settings.largeText) 58f else 51f) * density
    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1B2520.toInt() }
    private val specialPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF27351E.toInt() }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFC8F57A.toInt() }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFF3F5EE.toInt(); textAlign = Paint.Align.CENTER
    }
    private val rect = RectF()
    private data class Hit(val key: Key, val bounds: RectF)
    private var hits = emptyList<Hit>()
    private var pressed: Hit? = null
    private var micPressed = false
    private var spaceStartX = 0f
    private var spaceMoved = false
    private var backspacing = false
    private val handler = Handler(Looper.getMainLooper())
    private val repeat = object : Runnable {
        override fun run() {
            if (!backspacing) return
            listener?.onBackspace()
            handler.postDelayed(this, 45)
        }
    }

    init {
        isFocusable = true
        isClickable = true
        contentDescription = "Murmur keyboard with dictation"
        rebuildHits()
    }

    fun refreshLayout(language: String) {
        this.language = language
        mode = KeyboardMode.LETTERS
        rebuildHits()
        invalidate()
    }

    fun showVoice() {
        voiceFirst = true
        requestLayout()
        invalidate()
    }

    fun showKeyboard() {
        voiceFirst = false
        requestLayout()
        invalidate()
    }

    fun setDictation(preview: String, active: Boolean, processing: Boolean, level: Float = 0f) {
        dictationPreview = preview
        dictating = active
        dictationProcessing = processing
        amplitude = level
        invalidate()
    }

    private fun rebuildHits() {
        val rows = KeyboardLayouts.rows(mode, language, settings.numberRow)
        val available = (width - padding * 2 - gap * (rows.maxOf { it.size } - 1)).coerceAtLeast(1f)
        var y = toolbarHeight
        hits = rows.flatMap { row ->
            val totalWeight = row.sumOf { it.weight.toDouble() }.toFloat()
            var x = padding
            row.map { key ->
                val keyWidth = available * key.weight / totalWeight
                Hit(key, RectF(x, y, x + keyWidth, y + rowHeight)).also { x += keyWidth + gap }
            }.also { y += rowHeight + gap }
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        if (voiceFirst) {
            setMeasuredDimension(width, (188 * density).roundToInt())
            return
        }
        val rows = KeyboardLayouts.rows(mode, language, settings.numberRow).size
        val height = (toolbarHeight + rows * rowHeight + (rows + 1) * gap + padding * 2).roundToInt()
        setMeasuredDimension(width, height)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        rebuildHits()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(0xFF0B100D.toInt())
        if (voiceFirst) {
            drawVoiceCanvas(canvas)
            return
        }
        drawToolbar(canvas)
        textPaint.textSize = (if (settings.largeText) 21f else 18f) * density
        for (hit in hits) {
            val special = hit.key.action !in listOf(Key.Action.TEXT, Key.Action.SPACE)
            rect.set(hit.bounds)
            canvas.drawRoundRect(rect, 9 * density, 9 * density,
                if (hit === pressed) accentPaint else if (special) specialPaint else keyPaint)
            val label = if (hit.key.action == Key.Action.LANGUAGE) language.substringBefore("-").uppercase() else hit.key.label
            val baseline = hit.bounds.centerY() - (textPaint.ascent() + textPaint.descent()) / 2
            canvas.drawText(label, hit.bounds.centerX(), baseline, textPaint)
        }
    }

    private fun drawToolbar(canvas: Canvas) {
        val pill = RectF(padding, 7 * density, width - padding, toolbarHeight - 5 * density)
        canvas.drawRoundRect(pill, 20 * density, 20 * density, if (dictating) accentPaint else keyPaint)
        textPaint.textSize = 13 * density
        val label = when {
            dictationProcessing -> "Transcribing…"
            dictating -> dictationPreview.ifBlank { "Listening…" }
            else -> "Hold for dictation"
        }
        textPaint.color = if (dictating) 0xFF0B100D.toInt() else 0xFFC8F57A.toInt()
        canvas.drawText(label, pill.centerX(), pill.centerY() - (textPaint.ascent() + textPaint.descent()) / 2, textPaint)
        textPaint.color = 0xFFF3F5EE.toInt()
    }

    private fun drawVoiceCanvas(canvas: Canvas) {
        val panel = RectF(padding, 5 * density, width - padding, 137 * density)
        canvas.drawRoundRect(panel, 24 * density, 24 * density, keyPaint)
        textPaint.textSize = 11 * density
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.color = 0xFFC8F57A.toInt()
        canvas.drawText(
            if (dictationProcessing) "FINISHING" else if (dictating) "LISTENING" else "SPEAK NATURALLY",
            20 * density, 26 * density, textPaint,
        )
        textPaint.textAlign = Paint.Align.RIGHT
        textPaint.color = 0xFF9CA99F.toInt()
        canvas.drawText(language.substringBefore("-").uppercase(), width - 20 * density, 26 * density, textPaint)

        val centerY = 67 * density
        val left = 22 * density
        val right = width - 22 * density
        val bars = 42
        for (i in 0 until bars) {
            val x = left + (right - left) * i / (bars - 1)
            val wave = (kotlin.math.sin(i * 0.72f) + 1f) / 2f
            val height = if (dictating) (5 + amplitude * 34 + wave * 8) * density else (3 + wave * 5) * density
            canvas.drawRoundRect(
                RectF(x, centerY - height / 2, x + 3 * density, centerY + height / 2),
                2 * density, 2 * density, if (dictating) accentPaint else specialPaint,
            )
        }

        textPaint.textAlign = Paint.Align.LEFT
        textPaint.textSize = (if (settings.largeText) 17f else 15f) * density
        textPaint.color = 0xFFF3F5EE.toInt()
        val preview = dictationPreview.ifBlank {
            if (dictationProcessing) "Turning your voice into text…" else "Hold anywhere here to talk"
        }
        val maxCharacters = ((width - 40 * density) / (textPaint.textSize * 0.55f)).toInt().coerceAtLeast(8)
        val shown = if (preview.length > maxCharacters) preview.take(maxCharacters - 1) + "…" else preview
        canvas.drawText(shown, 20 * density, 111 * density, textPaint)

        val typeButton = RectF(padding, 146 * density, 116 * density, 181 * density)
        val languageButton = RectF(124 * density, 146 * density, 211 * density, 181 * density)
        val pasteButton = RectF(width - 100 * density, 146 * density, width - padding, 181 * density)
        listOf(typeButton, languageButton, pasteButton).forEach {
            canvas.drawRoundRect(it, 17 * density, 17 * density, specialPaint)
        }
        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = 13 * density
        textPaint.color = 0xFFF3F5EE.toInt()
        canvas.drawText("⌨  Type", typeButton.centerX(), typeButton.centerY() - (textPaint.ascent() + textPaint.descent()) / 2, textPaint)
        canvas.drawText(language.substringBefore("-").uppercase(), languageButton.centerX(), languageButton.centerY() - (textPaint.ascent() + textPaint.descent()) / 2, textPaint)
        canvas.drawText("Paste", pasteButton.centerX(), pasteButton.centerY() - (textPaint.ascent() + textPaint.descent()) / 2, textPaint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                if (voiceFirst) {
                    if (event.y > 140 * density && event.y < 186 * density) {
                        when {
                            event.x < 120 * density -> listener?.onToggleKeyboard()
                            event.x < 216 * density -> listener?.onLanguage()
                            else -> listener?.onPaste()
                        }
                        if (settings.haptics) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    } else if (!dictating && !dictationProcessing) listener?.onMicDown()
                    return true
                }
                if (event.y < toolbarHeight) {
                    if (!dictating && !dictationProcessing) listener?.onMicDown()
                    invalidate()
                    return true
                }
                pressed = hits.firstOrNull { it.bounds.contains(event.x, event.y) }
                if (pressed?.key?.action == Key.Action.BACKSPACE) {
                    backspacing = true
                    listener?.onBackspace()
                    handler.postDelayed(repeat, 420)
                }
                if (pressed?.key?.action == Key.Action.SPACE) {
                    spaceStartX = event.x
                    spaceMoved = false
                }
                if (settings.haptics) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (pressed?.key?.action == Key.Action.SPACE && !spaceMoved) {
                    val delta = event.x - spaceStartX
                    if (abs(delta) > 28 * density) {
                        spaceMoved = true
                        listener?.onCursor(delta < 0)
                        spaceStartX = event.x
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                if (voiceFirst) {
                    listener?.onMicUp()
                    invalidate()
                    return true
                }
                if (micPressed) { micPressed = false; listener?.onMicUp(); return true }
                if (event.y < toolbarHeight) { listener?.onMicUp(); invalidate(); return true }
                val hit = pressed
                pressed = null
                if (backspacing) {
                    backspacing = false
                    handler.removeCallbacks(repeat)
                } else if (hit != null && hit.bounds.contains(event.x, event.y)) {
                    if (hit.key.action == Key.Action.SPACE) {
                        if (!spaceMoved) listener?.onSpace()
                    } else activate(hit.key)
                }
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                pressed = null
                backspacing = false
                handler.removeCallbacks(repeat)
                if (micPressed || dictating) listener?.onMicUp()
                invalidate()
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        if (voiceFirst) {
            if (!dictating && !dictationProcessing) listener?.onMicDown() else listener?.onMicUp()
        } else if (!dictating && !dictationProcessing) listener?.onMicDown() else listener?.onMicUp()
        return super.performClick()
    }

    private fun activate(key: Key) {
        when (key.action) {
            Key.Action.TEXT -> {
                val output = if (mode == KeyboardMode.SHIFT) key.output.uppercase() else key.output
                listener?.onText(output)
                if (mode == KeyboardMode.SHIFT) {
                    mode = KeyboardMode.LETTERS
                    rebuildHits()
                    invalidate()
                }
            }
            Key.Action.SHIFT -> { mode = if (mode == KeyboardMode.SHIFT) KeyboardMode.LETTERS else KeyboardMode.SHIFT; rebuildHits(); invalidate() }
            Key.Action.BACKSPACE -> listener?.onBackspace()
            Key.Action.ENTER -> listener?.onEnter()
            Key.Action.SPACE -> listener?.onSpace()
            Key.Action.SYMBOLS -> {
                mode = when (mode) {
                    KeyboardMode.LETTERS -> KeyboardMode.SYMBOLS
                    KeyboardMode.SYMBOLS -> KeyboardMode.SYMBOLS_2
                    else -> KeyboardMode.LETTERS
                }
                rebuildHits()
                invalidate()
            }
            Key.Action.EMOJI -> { mode = if (mode == KeyboardMode.EMOJI) KeyboardMode.LETTERS else KeyboardMode.EMOJI; rebuildHits(); invalidate() }
            Key.Action.LANGUAGE -> listener?.onLanguage()
            Key.Action.PASTE -> listener?.onPaste()
            Key.Action.LEFT -> listener?.onCursor(true)
            Key.Action.RIGHT -> listener?.onCursor(false)
            Key.Action.MIC -> if (dictating) listener?.onMicUp() else listener?.onMicDown()
            Key.Action.VOICE -> listener?.onToggleKeyboard()
            Key.Action.SETTINGS -> Unit
        }
    }
}
