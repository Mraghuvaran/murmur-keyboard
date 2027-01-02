package app.murmur.voice.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat
import android.view.MotionEvent
import android.view.View
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.customview.widget.ExploreByTouchHelper
import app.murmur.voice.R
import app.murmur.voice.data.KeyboardSettings
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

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
        fun onHideKeyboard()
        fun onSettings()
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
    private val sidePadding = 6 * density
    private val gap = 7 * density
    private val toolbarHeight = 46 * density
    private val keyRadius = 12f * density
    private val defaultBottomInset = 8 * density
    private var navBottomInset = 0f
    private val gestureHideBtnInset: Float
        get() {
            val navMode = Settings.Secure.getInt(context.contentResolver, "navigation_mode", 0)
            val showBtn = Settings.Global.getInt(context.contentResolver, "navigation_bar_button_to_hide_keyboard", 0)
            return if (navMode == 2 && showBtn == 1) 46 * density else 0f
        }
    private val bottomPadding get() = maxOf(navBottomInset, gestureHideBtnInset, defaultBottomInset)
    private val heightScale get() = when (settings.keyboardHeight) {
        0 -> 0.85f
        2 -> 1.12f
        else -> 1f
    }
    private val rowHeight get() = (if (settings.largeText) 50f else 44f) * density * heightScale

    private val bgColor = 0xFF0B100D.toInt()
    private val keyColor = 0xFF1D2A24.toInt()
    private val specialColor = 0xFF24332B.toInt()
    private val hairlineColor = 0xFF33463D.toInt()
    private val shadowColor = 0xFF050806.toInt()
    private val limeColor = 0xFFC8F57A.toInt()
    private val limeDarkColor = 0xFF27351E.toInt()
    private val idleWaveColor = 0xFF5E7A58.toInt()
    private val mistColor = 0xFF9CA99F.toInt()
    private val paperColor = 0xFFF3F5EE.toInt()

    private val keyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = keyColor }
    private val specialPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = specialColor }
    private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = limeColor }
    private val accentDarkPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = limeDarkColor }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = shadowColor }
    private val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1 * density
        color = hairlineColor
    }
    private val iconPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 1.75f * density
        color = paperColor
    }
    private val iconFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = paperColor
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = paperColor
        textAlign = Paint.Align.CENTER
        typeface = resources.getFont(R.font.inter_medium)
    }
    private val rect = RectF()
    private val shadowRect = RectF()
    private val glowRect = RectF()
    private val iconPath = Path()
    private val ripplePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rainbowFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    // Shared voice canvas geometry (used by both draw and touch hit-testing)
    private val panelRect = RectF()
    private val typeButtonRect = RectF()
    private val languageButtonRect = RectF()
    private val pasteButtonRect = RectF()
    private val voicePillRects = arrayOf(typeButtonRect, languageButtonRect, pasteButtonRect)
    private var letterHints: Set<String> = emptySet()
    private val touchHelper: ExploreByTouchHelper
    private val toolbarMicRect = RectF()
    private val toolbarPasteRect = RectF()
    private val toolbarEmojiRect = RectF()
    private val toolbarSettingsRect = RectF()
    private val toolbarHideRect = RectF()
    private val previewRect = RectF()
    private val altPopupRect = RectF()
    private var altItems: List<Pair<String, RectF>> = emptyList()
    private var altSelected = 0
    private var altKey: Hit? = null
    private var capsLock = false
    private var autoCapsExpected = false
    private var autoCapsSuppressed = false
    private val longPressRunnable = Runnable { beginAlternates() }
    private val longPressDelay = 340L
    private var voiceKeyHeld = false
    private val voiceHoldRunnable = Runnable {
        if (pressed?.key?.action == Key.Action.VOICE) {
            voiceKeyHeld = true
            hapticTick(longPress = true)
            listener?.onToggleKeyboard()
        }
    }
    private val voiceHoldDelay = 320L

    private data class Hit(val key: Key, val bounds: RectF)
    private data class TapRipple(val bounds: RectF, val hue: Float, val start: Long)
    private var hits = emptyList<Hit>()
    private var pressed: Hit? = null
    private val ripples = mutableListOf<TapRipple>()
    private var tapCount = 0
    private var pressHue = 0f
    private var pressStart = 0L
    private var soundPlayer: KeySoundPlayer? = null
    private var haptics: KeyHaptics? = null
    private var micPressed = false
    private var spaceStartX = 0f
    private var spaceMoved = false
    private var backspacing = false
    private val handler = Handler(Looper.getMainLooper())
    private val repeat = object : Runnable {
        override fun run() {
            if (!backspacing) return
            listener?.onBackspace()
            playClick(1.06f, 0.6f)
            handler.postDelayed(this, 45)
        }
    }

    /** Subtle highlight for the three letters the 36 KB model considers likely next. */
    fun setLetterHints(hints: Set<String>) {
        if (hints == letterHints) return
        letterHints = hints
        invalidate()
    }

    init {
        isFocusable = true
        isClickable = true
        contentDescription = context.getString(R.string.kb_cd)
        soundPlayer = runCatching { KeySoundPlayer(context) }.getOrNull()
        haptics = runCatching { KeyHaptics(context) }.getOrNull()
        touchHelper = KeyboardTouchHelper()
        ViewCompat.setAccessibilityDelegate(this, touchHelper)
        ViewCompat.setOnApplyWindowInsetsListener(this) { _, insets ->
            val navInset = maxOf(
                insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom,
                insets.getInsets(WindowInsetsCompat.Type.mandatorySystemGestures()).bottom,
            ).toFloat()
            if (navInset != navBottomInset) {
                navBottomInset = navInset
                updateVoiceBounds()
                requestLayout()
                invalidate()
            }
            insets
        }
        rebuildHits()
    }

    fun refreshLayout(language: String) {
        this.language = language
        mode = KeyboardMode.LETTERS
        capsLock = false
        autoCapsExpected = false
        autoCapsSuppressed = false
        rebuildHits()
        requestLayout()
        invalidate()
    }

    /**
     * Called by the IME service whenever the cursor context changes: [expected] is true at the
     * start of a field/sentence. Auto-shift highlights the Shift key and uppercases the next letter;
     * tapping Shift while auto-shift is active suppresses it so the next letter stays lowercase.
     */
    fun setAutoCaps(expected: Boolean) {
        val previous = autoCapsExpected
        autoCapsExpected = expected
        if (!expected) autoCapsSuppressed = false
        if (previous != expected) {
            invalidate()
            notifyAccessibilityChanged()
        }
    }

    private fun autoCapsActive(): Boolean =
        settings.autoCapitalize && autoCapsExpected && !autoCapsSuppressed && mode == KeyboardMode.LETTERS && !capsLock

    /** Uppercase is in effect for the next letter: caps lock, explicit Shift, or automatic sentence Shift. */
    private fun uppercaseVisual(): Boolean =
        mode == KeyboardMode.SHIFT || capsLock || autoCapsActive()

    fun showVoice() {
        voiceFirst = true
        updateVoiceBounds()
        requestLayout()
        invalidate()
        notifyAccessibilityChanged()
    }

    fun showKeyboard() {
        voiceFirst = false
        rebuildHits()
        requestLayout()
        invalidate()
        notifyAccessibilityChanged()
    }

    fun setDictation(preview: String, active: Boolean, processing: Boolean, level: Float = 0f) {
        val stateChanged = active != dictating || processing != dictationProcessing
        dictationPreview = preview
        dictating = active
        dictationProcessing = processing
        amplitude = level
        invalidate()
        if (stateChanged) notifyAccessibilityChanged()
    }

    private fun notifyAccessibilityChanged() {
        if (isAttachedToWindow) touchHelper.invalidateRoot()
    }

    private fun updateVoiceBounds() {
        val w = width.toFloat().coerceAtLeast(1f)
        val panelTop = 6 * density
        val panelBottom = 136 * density
        panelRect.set(sidePadding, panelTop, w - sidePadding, panelBottom)

        val btnTop = 140 * density
        val btnBottom = 188 * density
        val pillGap = 8 * density
        val typeW = (92 * density).coerceAtMost(w * 0.28f)
        val langW = (58 * density).coerceAtMost(w * 0.19f)
        val pasteW = (90 * density).coerceAtMost(w * 0.28f)

        typeButtonRect.set(sidePadding, btnTop, sidePadding + typeW, btnBottom)
        languageButtonRect.set(typeButtonRect.right + pillGap, btnTop, typeButtonRect.right + pillGap + langW, btnBottom)
        pasteButtonRect.set(w - sidePadding - pasteW, btnTop, w - sidePadding, btnBottom)
    }

    private fun updateToolbarBounds() {
        val top = 4 * density
        val bottom = toolbarHeight - 4 * density
        val btn = 38 * density
        val btnGap = 4 * density
        val hideRight = width - sidePadding
        val hideLeft = hideRight - btn
        toolbarHideRect.set(hideLeft, top, hideRight, bottom)
        val settingsRight = hideLeft - btnGap
        val settingsLeft = settingsRight - btn
        toolbarSettingsRect.set(settingsLeft, top, settingsRight, bottom)
        val emojiRight = settingsLeft - btnGap
        val emojiLeft = emojiRight - btn
        toolbarEmojiRect.set(emojiLeft, top, emojiRight, bottom)
        val pasteRight = emojiLeft - btnGap
        val pasteLeft = pasteRight - btn
        toolbarPasteRect.set(pasteLeft, top, pasteRight, bottom)
        toolbarMicRect.set(sidePadding, top, (pasteLeft - btnGap).coerceAtLeast(sidePadding + 1f), bottom)
    }

    private fun isNumberRowIndex(rowIndex: Int): Boolean =
        rowIndex == 0 && settings.numberRow &&
            (mode == KeyboardMode.LETTERS || mode == KeyboardMode.SHIFT)

    // Standard phone-keyboard proportions: the number row is shorter than letter rows
    // (0.82x), home-row keys fill the width so they sit wider than the top row, and
    // special keys (shift / backspace / enter) get ~1.5–1.7x weight.
    private fun rowHeightAt(rowIndex: Int): Float =
        if (isNumberRowIndex(rowIndex)) rowHeight * 0.82f else rowHeight

    private fun rebuildHits() {
        val rows = KeyboardLayouts.rows(mode, language, settings.numberRow)
        val innerWidth = (width - sidePadding * 2).coerceAtLeast(1f)
        updateToolbarBounds()
        cancelAlternates()

        var y = toolbarHeight + 2 * density

        hits = rows.flatMapIndexed { rowIndex, row ->
            val totalWeight = row.sumOf { it.weight.toDouble() }.toFloat()
            val height = rowHeightAt(rowIndex)
            var x = sidePadding
            val keyAvailable = (innerWidth - gap * (row.size - 1)).coerceAtLeast(1f)

            row.map { key ->
                val keyWidth = keyAvailable * key.weight / totalWeight
                Hit(key, RectF(x, y, x + keyWidth, y + height)).also { x += keyWidth + gap }
            }.also { y += height + gap }
        }
        notifyAccessibilityChanged()
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val width = MeasureSpec.getSize(widthMeasureSpec)
        if (voiceFirst) {
            setMeasuredDimension(width, (196 * density + bottomPadding).roundToInt())
            return
        }
        val rows = KeyboardLayouts.rows(mode, language, settings.numberRow)
        var rowsHeight = 0f
        rows.forEachIndexed { index, _ -> rowsHeight += rowHeightAt(index) }
        val height = (toolbarHeight + 2 * density + rowsHeight + (rows.size - 1) * gap + 6 * density + bottomPadding).roundToInt()
        setMeasuredDimension(width, height)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateVoiceBounds()
        rebuildHits()
        notifyAccessibilityChanged()
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacksAndMessages(null)
        backspacing = false
        voiceKeyHeld = false
        pressed = null
        cancelAlternates()
        soundPlayer?.release()
        soundPlayer = null
        haptics?.release()
        haptics = null
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawColor(bgColor)
        if (voiceFirst) {
            drawVoiceCanvas(canvas)
            return
        }
        drawToolbar(canvas)
        val radius = keyRadius
        val now = SystemClock.uptimeMillis()
        val rainbowActive = settings.rainbowTaps
        if (!rainbowActive && ripples.isNotEmpty()) ripples.clear()
        val pressedHue = if (rainbowActive && pressed != null) currentPressHue(now) else null
        val pressT = ((now - pressStart).coerceAtLeast(0L) / PRESS_ANIM_MS).coerceIn(0f, 1f)
        val pressEase = 1f - (1f - pressT) * (1f - pressT)
        for (hit in hits) {
            val action = hit.key.action
            val special = action !in listOf(Key.Action.TEXT, Key.Action.SPACE)
            val isShiftOneShot = action == Key.Action.SHIFT && !capsLock && (mode == KeyboardMode.SHIFT || autoCapsActive())
            val isCapsLock = action == Key.Action.SHIFT && capsLock
            val isEnter = action == Key.Action.ENTER
            val isPressed = hit === pressed
            val rainbowPressed = isPressed && rainbowActive && !isCapsLock && pressedHue != null
            val isLimeFill = isCapsLock || (isPressed && !rainbowActive)
            val accentFill = isLimeFill || rainbowPressed
            val pressedGrow = if (isPressed) (0.35f + 0.95f * pressEase) * density else 0f

            // Subtle bottom shadow lip for tactile depth
            if (!isPressed) {
                shadowRect.set(hit.bounds.left, hit.bounds.top + 1.5f * density, hit.bounds.right, hit.bounds.bottom + 1.5f * density)
                canvas.drawRoundRect(shadowRect, radius, radius, shadowPaint)
            }

            rect.set(
                hit.bounds.left - pressedGrow, hit.bounds.top - pressedGrow,
                hit.bounds.right + pressedGrow, hit.bounds.bottom + pressedGrow,
            )
            when {
                rainbowPressed -> {
                    // Per-tap rainbow: the pressed key fills with a bright hue that drifts while held,
                    // wrapped in a soft halo in the same colour.
                    val hue = pressedHue!!
                    ripplePaint.shader = null
                    ripplePaint.style = Paint.Style.FILL
                    ripplePaint.color = withAlpha(hsvColor(hue, 0.86f, 1f), 58)
                    glowRect.set(
                        rect.left - 3.5f * density, rect.top - 3.5f * density,
                        rect.right + 3.5f * density, rect.bottom + 3.5f * density,
                    )
                    val haloRadius = radius + 3.5f * density
                    canvas.drawRoundRect(glowRect, haloRadius, haloRadius, ripplePaint)
                    rainbowFillPaint.shader = LinearGradient(
                        rect.left, rect.top, rect.right, rect.bottom,
                        hsvColor(hue, 0.68f, 1f),
                        hsvColor(hue + 44f, 0.74f, 1f),
                        Shader.TileMode.CLAMP,
                    )
                    canvas.drawRoundRect(rect, radius, radius, rainbowFillPaint)
                }
                isLimeFill -> canvas.drawRoundRect(rect, radius, radius, accentPaint)
                isEnter || isShiftOneShot -> canvas.drawRoundRect(rect, radius, radius, accentDarkPaint)
                special -> canvas.drawRoundRect(rect, radius, radius, specialPaint)
                else -> canvas.drawRoundRect(rect, radius, radius, keyPaint)
            }

            if (!accentFill) {
                strokePaint.color = if (isEnter || isShiftOneShot) 0xFF39502B.toInt() else hairlineColor
                canvas.drawRoundRect(rect, radius, radius, strokePaint)
            }

            val fg = when {
                accentFill -> bgColor
                isEnter || isShiftOneShot || action == Key.Action.VOICE -> limeColor
                else -> paperColor
            }
            if (action == Key.Action.TEXT && hit.key.label.length == 1 && hit.key.label in letterHints) {
                canvas.drawCircle(
                    hit.bounds.left + 9 * density,
                    hit.bounds.top + 9 * density,
                    2.2f * density,
                    when {
                        isLimeFill -> accentDarkPaint
                        rainbowPressed -> shadowPaint
                        else -> accentPaint
                    },
                )
            }
            drawKeyContent(canvas, hit, fg, accentFill)
        }
        drawRipples(canvas)
        if (altKey != null) {
            drawAlternates(canvas)
        } else {
            pressed?.let { drawKeyPreview(canvas, it, pressedHue) }
        }
        val animActive = (now - pressStart) < maxOf(PRESS_ANIM_MS, PREVIEW_ANIM_MS)
        if ((pressed != null && (animActive || rainbowActive)) || ripples.isNotEmpty()) postInvalidateOnAnimation()
    }

    private fun drawKeyPreview(canvas: Canvas, hit: Hit, hue: Float?) {
        if (hit.key.action != Key.Action.TEXT) return
        val label = if (hit.key.action == Key.Action.TEXT && uppercaseVisual()) hit.key.label.uppercase() else hit.key.label
        if (label.length > 2) return
        textPaint.textSize = (if (settings.largeText) 23f else 20f) * density
        val padX = 14 * density
        val w = (textPaint.measureText(label) + padX * 2).coerceAtLeast(46 * density)
        val h = 46 * density
        val left = (hit.bounds.centerX() - w / 2).coerceIn(6 * density, (width - 6 * density - w).coerceAtLeast(6 * density))
        // The preview pops out of the key: it slides up over ~100 ms instead of appearing frozen.
        val previewT = ((SystemClock.uptimeMillis() - pressStart) / PREVIEW_ANIM_MS).coerceIn(0f, 1f)
        val previewEase = 1f - (1f - previewT) * (1f - previewT)
        val top = (hit.bounds.top - h - 9 * density + (1f - previewEase) * 7f * density).coerceAtLeast(2f)
        previewRect.set(left, top, left + w, top + h)
        val fill = if (hue != null) {
            rainbowFillPaint.shader = LinearGradient(
                previewRect.left, previewRect.top, previewRect.right, previewRect.bottom,
                hsvColor(hue, 0.68f, 1f),
                hsvColor(hue + 44f, 0.74f, 1f),
                Shader.TileMode.CLAMP,
            )
            rainbowFillPaint
        } else accentPaint
        canvas.drawRoundRect(previewRect, 13 * density, 13 * density, fill)
        val px = hit.bounds.centerX().coerceIn(left + 12 * density, left + w - 12 * density)
        iconPath.reset()
        iconPath.moveTo(px - 7 * density, previewRect.bottom - 0.5f)
        iconPath.lineTo(px + 7 * density, previewRect.bottom - 0.5f)
        iconPath.lineTo(px, previewRect.bottom + 8 * density)
        iconPath.close()
        canvas.drawPath(iconPath, fill)
        textPaint.color = bgColor
        textPaint.textAlign = Paint.Align.CENTER
        val baseline = previewRect.centerY() - (textPaint.ascent() + textPaint.descent()) / 2
        canvas.drawText(label, previewRect.centerX(), baseline, textPaint)
        textPaint.textAlign = Paint.Align.LEFT
    }

    /** Fading coloured halo left behind by a released key so each tap feels like a tiny rainbow spark. */
    private fun drawRipples(canvas: Canvas) {
        if (ripples.isEmpty()) return
        val now = SystemClock.uptimeMillis()
        val iterator = ripples.iterator()
        while (iterator.hasNext()) {
            val ripple = iterator.next()
            val age = now - ripple.start
            if (age >= RIPPLE_DURATION_MS) {
                iterator.remove()
                continue
            }
            val progress = (age.toFloat() / RIPPLE_DURATION_MS).coerceIn(0f, 1f)
            val fade = (1f - progress) * (1f - progress)
            val grow = (2f + 5.5f * progress) * density
            // Briefly tint the key itself in the same colour...
            ripplePaint.shader = null
            ripplePaint.style = Paint.Style.FILL
            ripplePaint.color = withAlpha(hsvColor(ripple.hue + 18f, 0.82f, 1f), (fade * 70f).toInt())
            rect.set(
                ripple.bounds.left - grow * 0.4f, ripple.bounds.top - grow * 0.4f,
                ripple.bounds.right + grow * 0.4f, ripple.bounds.bottom + grow * 0.4f,
            )
            canvas.drawRoundRect(rect, keyRadius + grow * 0.4f, keyRadius + grow * 0.4f, ripplePaint)
            // ...and expand a bright ring around it.
            ripplePaint.style = Paint.Style.STROKE
            ripplePaint.strokeWidth = (0.8f + 1.8f * (1f - progress)) * density
            ripplePaint.color = withAlpha(hsvColor(ripple.hue + 32f, 0.88f, 1f), (fade * 220f).toInt())
            rect.set(
                ripple.bounds.left - grow, ripple.bounds.top - grow,
                ripple.bounds.right + grow, ripple.bounds.bottom + grow,
            )
            val ringRadius = keyRadius + grow
            canvas.drawRoundRect(rect, ringRadius, ringRadius, ripplePaint)
        }
        ripplePaint.style = Paint.Style.FILL
    }

    private fun drawAlternates(canvas: Canvas) {
        if (altItems.isEmpty()) return
        canvas.drawRoundRect(altPopupRect, 16 * density, 16 * density, specialPaint)
        strokePaint.color = 0xFF39463E.toInt()
        canvas.drawRoundRect(altPopupRect, 16 * density, 16 * density, strokePaint)
        textPaint.textSize = (if (settings.largeText) 21f else 19f) * density
        textPaint.textAlign = Paint.Align.CENTER
        altItems.forEachIndexed { index, (label, item) ->
            val selected = index == altSelected
            if (selected) canvas.drawRoundRect(item, 11 * density, 11 * density, accentPaint)
            textPaint.color = if (selected) bgColor else paperColor
            val baseline = item.centerY() - (textPaint.ascent() + textPaint.descent()) / 2
            canvas.drawText(label, item.centerX(), baseline, textPaint)
        }
        textPaint.textAlign = Paint.Align.LEFT
    }

    private fun drawKeyContent(canvas: Canvas, hit: Hit, color: Int, limeFill: Boolean) {
        val cx = hit.bounds.centerX()
        val cy = hit.bounds.centerY()
        when (hit.key.action) {
            Key.Action.SHIFT -> drawShiftIcon(canvas, cx, cy, color, filled = capsLock)
            Key.Action.BACKSPACE -> drawBackspaceIcon(canvas, cx, cy, color)
            Key.Action.ENTER -> drawEnterIcon(canvas, cx, cy, color)
            Key.Action.EMOJI -> drawEmojiIcon(canvas, cx, cy, color)
            Key.Action.VOICE -> drawVoiceGlyph(canvas, cx, cy, 9.5f * density, color)
            Key.Action.SPACE -> {
                textPaint.color = if (hit === pressed) bgColor else mistColor
                textPaint.textSize = 13 * density
                textPaint.textAlign = Paint.Align.CENTER
                val baseline = cy - (textPaint.ascent() + textPaint.descent()) / 2
                canvas.drawText(language.substringBefore("-").uppercase(), cx, baseline, textPaint)
            }
            Key.Action.LANGUAGE -> drawGlobeIcon(canvas, cx, cy, color)
            Key.Action.SYMBOLS -> {
                textPaint.color = color
                textPaint.textSize = 13.5f * density
                textPaint.textAlign = Paint.Align.CENTER
                val baseline = cy - (textPaint.ascent() + textPaint.descent()) / 2
                canvas.drawText(hit.key.label, cx, baseline, textPaint)
            }
            else -> {
                val upper = uppercaseVisual()
                val label = if (upper && hit.key.action == Key.Action.TEXT) {
                    hit.key.label.uppercase()
                } else hit.key.label
                // Advertise the long-press alternate in the key corner.
                if (hit.key.action == Key.Action.TEXT && mode != KeyboardMode.EMOJI) {
                    val alternate = KeyboardLayouts.alternates(hit.key.label).firstOrNull()
                    if (alternate != null) {
                        textPaint.color = if (limeFill) bgColor else mistColor
                        textPaint.textSize = 9 * density
                        textPaint.textAlign = Paint.Align.RIGHT
                        canvas.drawText(
                            if (upper) alternate.uppercase() else alternate,
                            hit.bounds.right - 6 * density, hit.bounds.top + 12 * density, textPaint,
                        )
                    }
                }
                textPaint.color = color
                textPaint.textSize = (if (settings.largeText) 23f else 20.5f) * density
                textPaint.textAlign = Paint.Align.CENTER
                val baseline = cy - (textPaint.ascent() + textPaint.descent()) / 2
                canvas.drawText(label, cx, baseline, textPaint)
            }
        }
    }

    private fun drawToolbar(canvas: Canvas) {
        val pill = toolbarMicRect
        val radius = pill.height() / 2f
        canvas.drawRoundRect(pill, radius, radius, if (dictating) accentPaint else keyPaint)
        if (!dictating) {
            strokePaint.color = hairlineColor
            canvas.drawRoundRect(pill, radius, radius, strokePaint)
        }
        val fg = if (dictating) bgColor else limeColor
        val label = when {
            dictationProcessing -> context.getString(R.string.kb_transcribing)
            dictating -> dictationPreview.ifBlank { context.getString(R.string.kb_listening) }
            else -> context.getString(R.string.kb_hold_for_dictation)
        }
        textPaint.textSize = 12.5f * density
        textPaint.textAlign = Paint.Align.CENTER
        val maxTextWidth = (pill.width() - 52 * density).coerceAtLeast(40f)
        val shown = ellipsize(label, textPaint, maxTextWidth)
        val textWidth = textPaint.measureText(shown)
        val micOffset = 10 * density
        val contentCenterX = pill.centerX() + micOffset * 0.5f
        drawMicIcon(canvas, contentCenterX - textWidth / 2f - micOffset, pill.centerY(), 6.5f * density, fg)
        textPaint.color = fg
        canvas.drawText(shown, contentCenterX, pill.centerY() - (textPaint.ascent() + textPaint.descent()) / 2, textPaint)

        for (button in listOf(toolbarPasteRect, toolbarEmojiRect, toolbarSettingsRect, toolbarHideRect)) {
            val buttonRadius = button.height() / 2f
            canvas.drawRoundRect(button, buttonRadius, buttonRadius, specialPaint)
            strokePaint.color = hairlineColor
            canvas.drawRoundRect(button, buttonRadius, buttonRadius, strokePaint)
        }
        drawPasteIcon(canvas, toolbarPasteRect.centerX(), toolbarPasteRect.centerY(), paperColor)
        drawEmojiIcon(canvas, toolbarEmojiRect.centerX(), toolbarEmojiRect.centerY(), paperColor)
        drawSlidersIcon(canvas, toolbarSettingsRect.centerX(), toolbarSettingsRect.centerY(), paperColor)
        drawChevronDownIcon(canvas, toolbarHideRect.centerX(), toolbarHideRect.centerY(), paperColor)
    }

    private fun drawSlidersIcon(canvas: Canvas, cx: Float, cy: Float, color: Int) {
        iconPaint.color = color
        iconPaint.strokeWidth = 1.6f * density
        val w = 7 * density
        val h = 5 * density
        val knobR = 2.1f * density
        val rows = listOf(-h to -w * 0.3f, 0f to w * 0.35f, h to -w * 0.05f)
        for ((dy, knobX) in rows) {
            canvas.drawLine(cx - w, cy + dy, cx + w, cy + dy, iconPaint)
            iconFillPaint.color = specialColor
            canvas.drawCircle(cx + knobX, cy + dy, knobR, iconFillPaint)
            canvas.drawCircle(cx + knobX, cy + dy, knobR, iconPaint)
        }
        iconPaint.strokeWidth = 1.75f * density
    }

    private fun drawChevronDownIcon(canvas: Canvas, cx: Float, cy: Float, color: Int) {
        val w = 5.4f * density
        val h = 3.4f * density
        iconPath.reset()
        iconPath.moveTo(cx - w, cy - h)
        iconPath.lineTo(cx, cy + h)
        iconPath.lineTo(cx + w, cy - h)
        iconPaint.color = color
        canvas.drawPath(iconPath, iconPaint)
    }

    private fun drawVoiceCanvas(canvas: Canvas) {
        val radius = 24 * density
        canvas.drawRoundRect(panelRect, radius, radius, keyPaint)
        strokePaint.color = if (dictating) limeColor else hairlineColor
        strokePaint.strokeWidth = (if (dictating) 1.5f else 1f) * density
        canvas.drawRoundRect(panelRect, radius, radius, strokePaint)
        strokePaint.strokeWidth = 1 * density

        // Top status row: live dot + status label on left, subtle "ON-DEVICE" on right
        val dotX = panelRect.left + 20 * density
        val statusY = panelRect.top + 22 * density
        iconFillPaint.color = if (dictating || dictationProcessing) limeColor else 0xFF5D7A48.toInt()
        canvas.drawCircle(dotX, statusY - 3.5f * density, 3.2f * density, iconFillPaint)

        textPaint.textSize = 10.5f * density
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.color = limeColor
        canvas.drawText(
            when {
                dictationProcessing -> context.getString(R.string.kb_finishing)
                dictating -> context.getString(R.string.kb_listening_upper)
                else -> context.getString(R.string.kb_speak_naturally)
            },
            dotX + 9 * density, statusY, textPaint,
        )
        textPaint.textAlign = Paint.Align.RIGHT
        textPaint.color = mistColor
        canvas.drawText(context.getString(R.string.kb_on_device), panelRect.right - 18 * density, statusY, textPaint)

        // Symmetric-envelope waveform matching the hero visual language
        val centerY = panelRect.top + 64 * density
        val left = panelRect.left + 20 * density
        val right = panelRect.right - 20 * density
        val bars = 40
        val barWidth = 2.8f * density
        wavePaint.color = if (dictating) limeColor else idleWaveColor
        for (i in 0 until bars) {
            val t = i.toFloat() / (bars - 1)
            val x = left + (right - left) * t
            val envelope = 0.25f + 0.75f * sin(t * PI).toFloat()
            val wave = (sin(i * 0.72f) + 1f) / 2f
            val h = if (dictating) {
                (6f + (amplitude * 36f + wave * 10f) * envelope) * density
            } else {
                (5f + wave * 17f * envelope) * density
            }
            rect.set(x - barWidth / 2f, centerY - h / 2f, x + barWidth / 2f, centerY + h / 2f)
            canvas.drawRoundRect(rect, barWidth / 2f, barWidth / 2f, wavePaint)
        }

        // Preview / prompt text truncated accurately using Paint.breakText
        textPaint.textAlign = Paint.Align.LEFT
        textPaint.textSize = (if (settings.largeText) 16.5f else 14.5f) * density
        textPaint.color = if (dictationPreview.isNotBlank() || dictating) paperColor else mistColor
        val preview = dictationPreview.ifBlank {
            if (dictationProcessing) context.getString(R.string.kb_turning_voice) else context.getString(R.string.kb_hold_anywhere)
        }
        val shown = ellipsize(preview, textPaint, panelRect.width() - 36 * density)
        canvas.drawText(shown, panelRect.left + 18 * density, panelRect.bottom - 18 * density, textPaint)

        // Bottom control pills
        for (r in voicePillRects) {
            val pr = r.height() / 2f
            canvas.drawRoundRect(r, pr, pr, specialPaint)
            strokePaint.color = hairlineColor
            canvas.drawRoundRect(r, pr, pr, strokePaint)
        }

        textPaint.textAlign = Paint.Align.CENTER
        textPaint.textSize = 12.5f * density
        textPaint.color = paperColor

        drawIconLabelPill(canvas, typeButtonRect, context.getString(R.string.kb_pill_type), 16 * density, 7 * density) { ix, iy ->
            drawKeyboardIcon(canvas, ix, iy, paperColor)
        }

        val langCy = languageButtonRect.centerY()
        val langTextBase = langCy - (textPaint.ascent() + textPaint.descent()) / 2
        canvas.drawText(language.substringBefore("-").uppercase(), languageButtonRect.centerX(), langTextBase, textPaint)

        drawIconLabelPill(canvas, pasteButtonRect, context.getString(R.string.kb_pill_paste), 12 * density, 7 * density) { ix, iy ->
            drawPasteIcon(canvas, ix, iy, paperColor)
        }
    }

    private inline fun drawIconLabelPill(
        canvas: Canvas,
        bounds: RectF,
        label: String,
        iconWidth: Float,
        spacing: Float,
        drawIcon: (Float, Float) -> Unit,
    ) {
        val labelWidth = textPaint.measureText(label)
        val totalWidth = iconWidth + spacing + labelWidth
        val startX = bounds.centerX() - totalWidth / 2f
        val cy = bounds.centerY()
        drawIcon(startX + iconWidth / 2f, cy)
        textPaint.textAlign = Paint.Align.LEFT
        canvas.drawText(label, startX + iconWidth + spacing, cy - (textPaint.ascent() + textPaint.descent()) / 2, textPaint)
        textPaint.textAlign = Paint.Align.CENTER
    }

    private fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        val ellipsis = "…"
        val ellipsisWidth = paint.measureText(ellipsis)
        val count = paint.breakText(text, true, (maxWidth - ellipsisWidth).coerceAtLeast(0f), null)
        return text.take(count.coerceAtLeast(0)).trimEnd() + ellipsis
    }

    private fun drawShiftIcon(canvas: Canvas, cx: Float, cy: Float, color: Int, filled: Boolean) {
        val s = 7.5f * density
        iconPath.reset()
        iconPath.moveTo(cx, cy - s)
        iconPath.lineTo(cx + s, cy + 0.5f * density)
        iconPath.lineTo(cx + s * 0.42f, cy + 0.5f * density)
        iconPath.lineTo(cx + s * 0.42f, cy + s * 0.85f)
        iconPath.lineTo(cx - s * 0.42f, cy + s * 0.85f)
        iconPath.lineTo(cx - s * 0.42f, cy + 0.5f * density)
        iconPath.lineTo(cx - s, cy + 0.5f * density)
        iconPath.close()
        if (filled) {
            iconFillPaint.color = color
            canvas.drawPath(iconPath, iconFillPaint)
        } else {
            iconPaint.color = color
            canvas.drawPath(iconPath, iconPaint)
        }
    }

    private fun drawBackspaceIcon(canvas: Canvas, cx: Float, cy: Float, color: Int) {
        val w = 10f * density
        val h = 6.5f * density
        iconPath.reset()
        iconPath.moveTo(cx - w, cy)
        iconPath.lineTo(cx - w * 0.42f, cy - h)
        iconPath.lineTo(cx + w * 0.9f, cy - h)
        iconPath.lineTo(cx + w * 0.9f, cy + h)
        iconPath.lineTo(cx - w * 0.42f, cy + h)
        iconPath.close()
        iconPaint.color = color
        canvas.drawPath(iconPath, iconPaint)
        val xSize = 2.6f * density
        val xCx = cx + 2 * density
        canvas.drawLine(xCx - xSize, cy - xSize, xCx + xSize, cy + xSize, iconPaint)
        canvas.drawLine(xCx + xSize, cy - xSize, xCx - xSize, cy + xSize, iconPaint)
    }

    private fun drawEnterIcon(canvas: Canvas, cx: Float, cy: Float, color: Int) {
        val w = 7.5f * density
        val h = 4.5f * density
        iconPath.reset()
        iconPath.moveTo(cx + w, cy - h)
        iconPath.lineTo(cx + w, cy + h * 0.35f)
        iconPath.lineTo(cx - w, cy + h * 0.35f)
        iconPaint.color = color
        canvas.drawPath(iconPath, iconPaint)
        canvas.drawLine(cx - w, cy + h * 0.35f, cx - w + 3.8f * density, cy + h * 0.35f - 3.6f * density, iconPaint)
        canvas.drawLine(cx - w, cy + h * 0.35f, cx - w + 3.8f * density, cy + h * 0.35f + 3.6f * density, iconPaint)
    }

    private fun drawEmojiIcon(canvas: Canvas, cx: Float, cy: Float, color: Int) {
        val r = 7.5f * density
        iconPaint.color = color
        canvas.drawCircle(cx, cy, r, iconPaint)
        iconFillPaint.color = color
        canvas.drawCircle(cx - 2.6f * density, cy - 1.6f * density, 1.05f * density, iconFillPaint)
        canvas.drawCircle(cx + 2.6f * density, cy - 1.6f * density, 1.05f * density, iconFillPaint)
        rect.set(cx - 3.8f * density, cy - 2f * density, cx + 3.8f * density, cy + 4f * density)
        canvas.drawArc(rect, 20f, 140f, false, iconPaint)
    }

    /** Globe glyph for the language-switch key, in the spirit of Samsung's bottom-row globe key. */
    private fun drawGlobeIcon(canvas: Canvas, cx: Float, cy: Float, color: Int) {
        val r = 7.4f * density
        iconPaint.color = color
        iconPaint.strokeWidth = 1.45f * density
        canvas.drawCircle(cx, cy, r, iconPaint)
        rect.set(cx - r * 0.46f, cy - r, cx + r * 0.46f, cy + r)
        canvas.drawOval(rect, iconPaint)
        canvas.drawLine(cx - r, cy, cx + r, cy, iconPaint)
        canvas.drawLine(cx - r * 0.78f, cy - r * 0.5f, cx + r * 0.78f, cy - r * 0.5f, iconPaint)
        canvas.drawLine(cx - r * 0.78f, cy + r * 0.5f, cx + r * 0.78f, cy + r * 0.5f, iconPaint)
        iconPaint.strokeWidth = 1.75f * density
    }

    // Waveform glyph for "open the voice canvas" so the mic glyph stays reserved for hold-to-dictate.
    private fun drawVoiceGlyph(canvas: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        wavePaint.color = color
        val bars = 5
        val barWidth = size * 0.16f
        val barGap = size * 0.15f
        val totalWidth = bars * barWidth + (bars - 1) * barGap
        val startX = cx - totalWidth / 2f + barWidth / 2f
        for (i in 0 until bars) {
            val t = i.toFloat() / (bars - 1)
            val envelope = 0.35f + 0.65f * sin(t * PI).toFloat()
            val half = size * 0.55f * envelope
            val x = startX + i * (barWidth + barGap)
            rect.set(x - barWidth / 2f, cy - half, x + barWidth / 2f, cy + half)
            canvas.drawRoundRect(rect, barWidth / 2f, barWidth / 2f, wavePaint)
        }
    }

    private fun drawMicIcon(canvas: Canvas, cx: Float, cy: Float, size: Float, color: Int) {
        val capsuleW = size * 0.62f
        val capsuleH = size * 1.15f
        iconPaint.color = color
        iconFillPaint.color = color
        rect.set(cx - capsuleW / 2f, cy - capsuleH * 0.65f, cx + capsuleW / 2f, cy + capsuleH * 0.35f)
        canvas.drawRoundRect(rect, capsuleW / 2f, capsuleW / 2f, iconFillPaint)
        val arcR = size * 0.62f
        rect.set(cx - arcR, cy - arcR * 0.35f, cx + arcR, cy + arcR * 0.9f)
        canvas.drawArc(rect, 0f, 180f, false, iconPaint)
        canvas.drawLine(cx, cy + arcR * 0.9f, cx, cy + size * 0.92f, iconPaint)
    }

    private fun drawKeyboardIcon(canvas: Canvas, cx: Float, cy: Float, color: Int) {
        val w = 8f * density
        val h = 5.4f * density
        iconPaint.color = color
        iconPaint.strokeWidth = 1.4f * density
        rect.set(cx - w, cy - h, cx + w, cy + h)
        canvas.drawRoundRect(rect, 2 * density, 2 * density, iconPaint)
        iconFillPaint.color = color
        for (row in -1..0) {
            for (col in -2..2) {
                canvas.drawCircle(cx + col * 2.7f * density, cy + (row * 2.6f + 0.6f) * density, 0.75f * density, iconFillPaint)
            }
        }
        canvas.drawLine(cx - 3.6f * density, cy + 3 * density, cx + 3.6f * density, cy + 3 * density, iconPaint)
        iconPaint.strokeWidth = 1.75f * density
    }

    private fun drawPasteIcon(canvas: Canvas, cx: Float, cy: Float, color: Int) {
        val w = 5.4f * density
        val h = 6.2f * density
        iconPaint.color = color
        iconPaint.strokeWidth = 1.4f * density
        rect.set(cx - w, cy - h + 1.5f * density, cx + w, cy + h)
        canvas.drawRoundRect(rect, 1.8f * density, 1.8f * density, iconPaint)
        rect.set(cx - 2.6f * density, cy - h, cx + 2.6f * density, cy - h + 2.6f * density)
        canvas.drawRoundRect(rect, 1 * density, 1 * density, iconPaint)
        iconPaint.strokeWidth = 1.75f * density
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                voiceKeyHeld = false
                if (voiceFirst) {
                    when {
                        typeButtonRect.contains(event.x, event.y) -> {
                            playKeySound(null)
                            listener?.onToggleKeyboard()
                            hapticTick()
                        }
                        languageButtonRect.contains(event.x, event.y) -> {
                            playKeySound(null)
                            listener?.onLanguage()
                            hapticTick()
                        }
                        pasteButtonRect.contains(event.x, event.y) -> {
                            playKeySound(null)
                            listener?.onPaste()
                            hapticTick()
                        }
                        panelRect.contains(event.x, event.y) || event.y < typeButtonRect.top -> {
                            if (!dictating && !dictationProcessing) {
                                micPressed = true
                                listener?.onMicDown()
                            }
                        }
                    }
                    return true
                }
                if (event.y < toolbarHeight) {
                    when {
                        inToolbarButton(toolbarHideRect, event.x, event.y) -> {
                            playKeySound(null)
                            hapticTick()
                            listener?.onHideKeyboard()
                        }
                        inToolbarButton(toolbarSettingsRect, event.x, event.y) -> {
                            playKeySound(null)
                            hapticTick()
                            listener?.onSettings()
                        }
                        inToolbarButton(toolbarEmojiRect, event.x, event.y) -> {
                            playKeySound(null)
                            hapticTick()
                            toggleEmojiMode()
                        }
                        inToolbarButton(toolbarPasteRect, event.x, event.y) -> {
                            playKeySound(null)
                            hapticTick()
                            listener?.onPaste()
                        }
                        else -> {
                            if (!dictating && !dictationProcessing) {
                                playKeySound(null)
                                micPressed = true
                                listener?.onMicDown()
                            }
                        }
                    }
                    invalidate()
                    return true
                }
                pressed = hitAt(event.x, event.y)
                pressed?.let { beginKeyPress(it) }
                if (pressed?.key?.action == Key.Action.BACKSPACE) {
                    backspacing = true
                    listener?.onBackspace()
                    handler.postDelayed(repeat, 420)
                }
                if (pressed?.key?.action == Key.Action.SPACE) {
                    spaceStartX = event.x
                    spaceMoved = false
                }
                val pressedKey = pressed
                if (pressedKey != null && pressedKey.key.action == Key.Action.TEXT &&
                    KeyboardLayouts.alternates(pressedKey.key.label).isNotEmpty()
                ) {
                    handler.postDelayed(longPressRunnable, longPressDelay)
                }
                if (pressedKey != null && pressedKey.key.requiresLongPress) {
                    handler.postDelayed(voiceHoldRunnable, voiceHoldDelay)
                }
                if (pressed != null) hapticTick()
                invalidate()
            }
            MotionEvent.ACTION_MOVE -> {
                if (pressed?.key?.requiresLongPress == true && !voiceKeyHeld &&
                    !inHitWithSlop(pressed!!, event.x, event.y)
                ) {
                    handler.removeCallbacks(voiceHoldRunnable)
                }
                if (altKey != null) {
                    val index = altItems.indexOfFirst { (_, r) -> event.x >= r.left && event.x <= r.right }
                    if (index >= 0 && index != altSelected) {
                        altSelected = index
                        invalidate()
                    }
                    return true
                }
                if (pressed?.key?.action == Key.Action.SPACE) {
                    val delta = event.x - spaceStartX
                    if (abs(delta) > 28 * density) {
                        spaceMoved = true
                        listener?.onCursor(delta < 0)
                        spaceStartX = event.x
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                if (micPressed) {
                    micPressed = false
                    listener?.onMicUp()
                    invalidate()
                    return true
                }
                if (voiceFirst) {
                    voiceKeyHeld = false
                    invalidate()
                    return true
                }
                handler.removeCallbacks(longPressRunnable)
                handler.removeCallbacks(voiceHoldRunnable)
                if (altKey != null) {
                    val chosen = altItems.getOrNull(altSelected)?.first
                    cancelAlternates()
                    pressed = null
                    if (chosen != null) {
                        listener?.onText(chosen)
                        if (mode == KeyboardMode.SHIFT && !capsLock) {
                            mode = KeyboardMode.LETTERS
                            rebuildHits()
                        }
                    }
                    invalidate()
                    return true
                }
                val hit = pressed
                val heldVoice = voiceKeyHeld
                val releaseHue = currentPressHue()
                pressed = null
                voiceKeyHeld = false
                val releasedOnHit = hit != null && inHitWithSlop(hit, event.x, event.y)
                if (settings.rainbowTaps && releasedOnHit) {
                    startRipple(hit.bounds, releaseHue)
                }
                if (backspacing) {
                    backspacing = false
                    handler.removeCallbacks(repeat)
                } else if (releasedOnHit) {
                    if (hit.key.action == Key.Action.SPACE) {
                        if (!spaceMoved) listener?.onSpace()
                    } else if (hit.key.requiresLongPress) {
                        // Only a held press switches back to the voice canvas; a short tap is ignored.
                        if (heldVoice) Unit
                    } else activate(hit.key)
                }
                invalidate()
            }
            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longPressRunnable)
                handler.removeCallbacks(voiceHoldRunnable)
                voiceKeyHeld = false
                cancelAlternates()
                pressed = null
                backspacing = false
                handler.removeCallbacks(repeat)
                if (micPressed || dictating) {
                    micPressed = false
                    listener?.onMicUp()
                }
                invalidate()
            }
        }
        return true
    }

    override fun performClick(): Boolean {
        if (!dictating && !dictationProcessing) listener?.onMicDown() else listener?.onMicUp()
        return super.performClick()
    }

    private fun inToolbarButton(button: RectF, x: Float, y: Float): Boolean =
        y <= toolbarHeight && x >= button.left - 2 * density && x <= button.right + 2 * density

    /** Matches [hitAt]'s gap slop so a tap that starts in a gap is not dropped on release. */
    private fun inHitWithSlop(hit: Hit, x: Float, y: Float): Boolean {
        val slop = HIT_SLOP_DP * density
        return x >= hit.bounds.left - slop && x <= hit.bounds.right + slop &&
            y >= hit.bounds.top - slop && y <= hit.bounds.bottom + slop
    }

    /** Finds the key under a touch, forgiving small misses in the gaps between keys. */
    private fun hitAt(x: Float, y: Float): Hit? {
        hits.firstOrNull { it.bounds.contains(x, y) }?.let { return it }
        if (y < toolbarHeight) return null
        val slop = HIT_SLOP_DP * density
        var best: Hit? = null
        var bestDistance = Float.MAX_VALUE
        for (hit in hits) {
            val dx = when {
                x < hit.bounds.left -> hit.bounds.left - x
                x > hit.bounds.right -> x - hit.bounds.right
                else -> 0f
            }
            val dy = when {
                y < hit.bounds.top -> hit.bounds.top - y
                y > hit.bounds.bottom -> y - hit.bounds.bottom
                else -> 0f
            }
            if (dx <= slop && dy <= slop) {
                val distance = dx * dx + dy * dy
                if (distance < bestDistance) {
                    bestDistance = distance
                    best = hit
                }
            }
        }
        return best
    }

    private fun cancelAlternates() {
        altKey = null
        altItems = emptyList()
        altSelected = 0
    }

    private fun beginAlternates() {
        val hit = pressed ?: return
        if (hit.key.action != Key.Action.TEXT) return
        val alts = KeyboardLayouts.alternates(hit.key.label)
        if (alts.isEmpty()) return
        val upper = uppercaseVisual()
        val labels = alts.map { if (upper) it.uppercase() else it }
        val itemW = 46 * density
        val itemGap = 4 * density
        val pad = 6 * density
        val rowH = 48 * density
        val totalW = labels.size * itemW + (labels.size - 1) * itemGap + pad * 2
        val left = (hit.bounds.centerX() - totalW / 2).coerceIn(6 * density, (width - 6 * density - totalW).coerceAtLeast(6 * density))
        val top = (hit.bounds.top - rowH - pad * 2 - 10 * density).coerceAtLeast(4 * density)
        altPopupRect.set(left, top, left + totalW, top + rowH + pad * 2)
        altItems = labels.mapIndexed { index, label ->
            val itemLeft = altPopupRect.left + pad + index * (itemW + itemGap)
            label to RectF(itemLeft, altPopupRect.top + pad, itemLeft + itemW, altPopupRect.bottom - pad)
        }
        altKey = hit
        altSelected = 0
        hapticTick(longPress = true)
        invalidate()
    }

    /** A new key went down: pick this tap's rainbow hue and play its click. */
    private fun beginKeyPress(hit: Hit) {
        tapCount += 1
        pressHue = ((tapCount * 47 + 8) % 360).toFloat()
        pressStart = SystemClock.uptimeMillis()
        playKeySound(hit)
    }

    /** Hue of the current press; drifts slowly while a key is held so the colour cycles. */
    private fun currentPressHue(now: Long = SystemClock.uptimeMillis()): Float {
        val elapsed = (now - pressStart).coerceAtLeast(0L)
        return (pressHue + elapsed * 0.06f) % 360f
    }

    private fun startRipple(bounds: RectF, hue: Float) {
        if (ripples.size >= 16) ripples.removeAt(0)
        ripples.add(TapRipple(RectF(bounds), hue, SystemClock.uptimeMillis()))
        invalidate()
    }

    /** Plays a click tuned to the key that was pressed; no-op when the setting is off. */
    private fun playKeySound(hit: Hit?) {
        if (!settings.keySounds) return
        val key = hit?.key
        val horizontal = hit?.let {
            (it.bounds.centerX() / width.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f)
        } ?: 0.5f
        val rate = when (key?.action) {
            Key.Action.SPACE -> 0.78f
            Key.Action.ENTER -> 0.86f
            Key.Action.BACKSPACE -> 1.06f
            Key.Action.SHIFT -> 0.94f
            Key.Action.SYMBOLS -> 0.97f
            Key.Action.LANGUAGE -> 0.94f
            Key.Action.VOICE -> 0.90f
            Key.Action.EMOJI -> 0.93f
            null -> 1.0f
            else -> 0.92f + 0.16f * horizontal
        }
        playClick(rate)
    }

    /**
     * Plays a key click. [scale] is a per-key multiplier (e.g. quieter backspace repeats); Murmur's
     * Sound volume slider scales it and the media stream applies the phone's system volume on top.
     */
    private fun playClick(rate: Float, scale: Float = 1f) {
        if (!settings.keySounds) return
        val gain = KeyFeedbackLevels.soundGain(settings.soundVolume) * scale
        if (gain <= 0f) return
        runCatching {
            val player = soundPlayer ?: KeySoundPlayer(context).also { soundPlayer = it }
            player.play(rate, gain.coerceIn(0f, 1f))
        }
    }

    /**
     * Plays Murmur's tactile tick. Respects the Haptics switch, the Murmur Vibration strength slider
     * and the phone's Touch vibration (system haptic feedback) setting.
     */
    fun hapticTick(longPress: Boolean = false) {
        if (!settings.haptics) return
        runCatching {
            val player = haptics ?: KeyHaptics(context).also { haptics = it }
            player.tick(settings.vibrationStrength, longPress)
        }
    }

    /** Emoji page toggle shared by the toolbar button and the legacy emoji key action. */
    private fun toggleEmojiMode() {
        capsLock = false
        mode = if (mode == KeyboardMode.EMOJI) KeyboardMode.LETTERS else KeyboardMode.EMOJI
        rebuildHits()
        requestLayout()
        invalidate()
        notifyAccessibilityChanged()
    }

    private fun activate(key: Key) {
        when (key.action) {
            Key.Action.TEXT -> {
                val upper = uppercaseVisual()
                val output = if (upper) key.output.uppercase() else key.output
                listener?.onText(output)
                if (upper && !capsLock) {
                    mode = KeyboardMode.LETTERS
                    rebuildHits()
                    invalidate()
                }
            }
            Key.Action.SHIFT -> {
                when {
                    capsLock -> {
                        capsLock = false
                        mode = KeyboardMode.LETTERS
                        // Turning caps lock off means the user wants small letters - even at a sentence start.
                        if (autoCapsExpected) autoCapsSuppressed = true
                    }
                    mode == KeyboardMode.SHIFT -> {
                        capsLock = true
                        mode = KeyboardMode.SHIFT
                    }
                    autoCapsActive() -> {
                        // Shift is on automatically for a new sentence; tapping it turns it off.
                        autoCapsSuppressed = true
                    }
                    else -> {
                        autoCapsSuppressed = false
                        mode = KeyboardMode.SHIFT
                    }
                }
                rebuildHits()
                invalidate()
            }
            Key.Action.BACKSPACE -> listener?.onBackspace()
            Key.Action.ENTER -> listener?.onEnter()
            Key.Action.SPACE -> listener?.onSpace()
            Key.Action.SYMBOLS -> {
                capsLock = false
                mode = when (key.label) {
                    "ABC" -> KeyboardMode.LETTERS
                    "#+=" -> KeyboardMode.SYMBOLS_2
                    "123" -> KeyboardMode.SYMBOLS
                    else -> if (mode == KeyboardMode.LETTERS) KeyboardMode.SYMBOLS else KeyboardMode.LETTERS
                }
                rebuildHits()
                requestLayout()
                invalidate()
            }
            Key.Action.EMOJI -> toggleEmojiMode()
            Key.Action.LANGUAGE -> listener?.onLanguage()
            Key.Action.PASTE -> listener?.onPaste()
            Key.Action.LEFT -> listener?.onCursor(true)
            Key.Action.RIGHT -> listener?.onCursor(false)
            Key.Action.MIC -> if (dictating) listener?.onMicUp() else listener?.onMicDown()
            Key.Action.VOICE -> listener?.onToggleKeyboard()
            Key.Action.SETTINGS -> Unit
        }
    }

    override fun dispatchHoverEvent(event: MotionEvent): Boolean =
        touchHelper.dispatchHoverEvent(event) || super.dispatchHoverEvent(event)

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        invalidate()
    }

    /** Virtual accessibility nodes so TalkBack / switch access can operate every drawn key. */
    private inner class KeyboardTouchHelper : ExploreByTouchHelper(this@MurmurKeyboardView) {
        override fun getVirtualViewAt(x: Float, y: Float): Int {
            if (voiceFirst) {
                return when {
                    typeButtonRect.contains(x, y) -> VOICE_TYPE
                    languageButtonRect.contains(x, y) -> VOICE_LANG
                    pasteButtonRect.contains(x, y) -> VOICE_PASTE
                    y <= 140 * density -> VOICE_PANEL
                    else -> INVALID_ID
                }
            }
            if (y < toolbarHeight) {
                return when {
                    inToolbarButton(toolbarHideRect, x, y) -> TOOLBAR_HIDE
                    inToolbarButton(toolbarSettingsRect, x, y) -> TOOLBAR_SETTINGS
                    inToolbarButton(toolbarEmojiRect, x, y) -> TOOLBAR_EMOJI
                    inToolbarButton(toolbarPasteRect, x, y) -> TOOLBAR_PASTE
                    x >= sidePadding -> TOOLBAR_MIC
                    else -> INVALID_ID
                }
            }
            val index = hits.indexOfFirst { it.bounds.contains(x, y) }
            return if (index >= 0) index else INVALID_ID
        }

        override fun getVisibleVirtualViews(virtualViewIds: MutableList<Int>) {
            if (voiceFirst) {
                virtualViewIds.add(VOICE_PANEL)
                virtualViewIds.add(VOICE_TYPE)
                virtualViewIds.add(VOICE_LANG)
                virtualViewIds.add(VOICE_PASTE)
            } else {
                for (i in hits.indices) virtualViewIds.add(i)
                virtualViewIds.add(TOOLBAR_MIC)
                virtualViewIds.add(TOOLBAR_PASTE)
                virtualViewIds.add(TOOLBAR_EMOJI)
                virtualViewIds.add(TOOLBAR_SETTINGS)
                virtualViewIds.add(TOOLBAR_HIDE)
            }
        }

        override fun onPopulateNodeForVirtualView(virtualViewId: Int, node: AccessibilityNodeInfoCompat) {
            val (description, rect) = describeNode(virtualViewId)
            node.className = "android.widget.Button"
            node.contentDescription = description
            node.isFocusable = true
            node.isClickable = true
            node.addAction(AccessibilityNodeInfoCompat.ACTION_CLICK)
            val bounds = Rect(
                rect.left.roundToInt(), rect.top.roundToInt(),
                rect.right.roundToInt(), rect.bottom.roundToInt(),
            )
            if (bounds.right <= bounds.left) bounds.right = bounds.left + 1
            if (bounds.bottom <= bounds.top) bounds.bottom = bounds.top + 1
            node.setBoundsInParent(bounds)
        }

        override fun onPerformActionForVirtualView(virtualViewId: Int, action: Int, arguments: Bundle?): Boolean {
            if (action != AccessibilityNodeInfoCompat.ACTION_CLICK) return false
            return clickNode(virtualViewId)
        }
    }

    private fun keyDescription(key: Key): String = when (key.action) {
        Key.Action.TEXT -> when {
            key.label == "," -> context.getString(R.string.kb_key_comma)
            key.label == "." -> context.getString(R.string.kb_key_period)
            uppercaseVisual() -> key.label.uppercase()
            else -> key.label
        }
        Key.Action.SPACE -> context.getString(R.string.kb_key_space)
        Key.Action.BACKSPACE -> context.getString(R.string.kb_key_backspace)
        Key.Action.ENTER -> context.getString(R.string.kb_key_enter)
        Key.Action.SHIFT -> context.getString(
            when {
                capsLock -> R.string.kb_key_caps_lock
                mode == KeyboardMode.SHIFT || autoCapsActive() -> R.string.kb_key_shift_on
                else -> R.string.kb_key_shift
            },
        )
        Key.Action.SYMBOLS -> key.label
        Key.Action.EMOJI -> context.getString(R.string.kb_key_emoji)
        Key.Action.LANGUAGE -> context.getString(R.string.kb_key_language)
        Key.Action.VOICE -> context.getString(R.string.kb_key_voice_canvas)
        Key.Action.PASTE -> context.getString(R.string.kb_key_paste)
        else -> key.label
    }

    private fun dictationNodeLabel(): String = when {
        dictationProcessing -> context.getString(R.string.kb_transcribing)
        dictating -> context.getString(R.string.kb_listening)
        else -> context.getString(R.string.kb_key_dictate)
    }

    private fun describeNode(id: Int): Pair<String, RectF> = when (id) {
        VOICE_PANEL -> dictationNodeLabel() to RectF(0f, 0f, width.toFloat(), 140 * density)
        VOICE_TYPE -> context.getString(R.string.kb_key_type) to typeButtonRect
        VOICE_LANG -> context.getString(R.string.kb_key_language) to languageButtonRect
        VOICE_PASTE -> context.getString(R.string.kb_key_paste) to pasteButtonRect
        TOOLBAR_MIC -> dictationNodeLabel() to RectF(toolbarMicRect.left, 0f, toolbarMicRect.right, toolbarHeight)
        TOOLBAR_PASTE -> context.getString(R.string.kb_key_paste) to RectF(toolbarPasteRect.left, 0f, toolbarPasteRect.right, toolbarHeight)
        TOOLBAR_EMOJI -> context.getString(R.string.kb_key_emoji) to RectF(toolbarEmojiRect.left, 0f, toolbarEmojiRect.right, toolbarHeight)
        TOOLBAR_SETTINGS -> context.getString(R.string.kb_key_settings) to RectF(toolbarSettingsRect.left, 0f, toolbarSettingsRect.right, toolbarHeight)
        TOOLBAR_HIDE -> context.getString(R.string.kb_key_hide) to RectF(toolbarHideRect.left, 0f, toolbarHideRect.right, toolbarHeight)
        else -> {
            val hit = hits.getOrNull(id)
            if (hit != null) keyDescription(hit.key) to hit.bounds
            else context.getString(R.string.kb_cd) to RectF(0f, 0f, 1f, 1f)
        }
    }

    private fun clickNode(id: Int): Boolean {
        when (id) {
            VOICE_PANEL, TOOLBAR_MIC -> { performClick(); return true }
            VOICE_TYPE -> { playKeySound(null); listener?.onToggleKeyboard(); return true }
            VOICE_LANG -> { playKeySound(null); listener?.onLanguage(); return true }
            VOICE_PASTE, TOOLBAR_PASTE -> { playKeySound(null); listener?.onPaste(); return true }
            TOOLBAR_EMOJI -> { playKeySound(null); toggleEmojiMode(); return true }
            TOOLBAR_SETTINGS -> { playKeySound(null); listener?.onSettings(); return true }
            TOOLBAR_HIDE -> { playKeySound(null); listener?.onHideKeyboard(); return true }
        }
        val hit = hits.getOrNull(id) ?: return false
        val key = hit.key
        playKeySound(hit)
        when (key.action) {
            Key.Action.SPACE -> listener?.onSpace()
            Key.Action.BACKSPACE -> listener?.onBackspace()
            Key.Action.ENTER -> listener?.onEnter()
            else -> activate(key)
        }
        hapticTick()
        notifyAccessibilityChanged()
        return true
    }

    companion object {
        private const val VOICE_PANEL = 20000
        private const val VOICE_TYPE = 20001
        private const val VOICE_LANG = 20002
        private const val VOICE_PASTE = 20003
        private const val TOOLBAR_MIC = 10000
        private const val TOOLBAR_PASTE = 10001
        private const val TOOLBAR_EMOJI = 10002
        private const val TOOLBAR_SETTINGS = 10003
        private const val TOOLBAR_HIDE = 10004
        private const val RIPPLE_DURATION_MS = 300L
        private const val PRESS_ANIM_MS = 90f
        private const val PREVIEW_ANIM_MS = 100f
        private const val HIT_SLOP_DP = 6f
    }
}

private fun hsvColor(hue: Float, saturation: Float, value: Float): Int =
    Color.HSVToColor(
        floatArrayOf(
            ((hue % 360f) + 360f) % 360f,
            saturation.coerceIn(0f, 1f),
            value.coerceIn(0f, 1f),
        ),
    )

private fun withAlpha(color: Int, alpha: Int): Int =
    (color and 0x00FFFFFF) or (alpha.coerceIn(0, 255) shl 24)
