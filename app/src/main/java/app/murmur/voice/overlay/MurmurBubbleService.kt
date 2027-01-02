package app.murmur.voice.overlay

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast
import androidx.core.content.ContextCompat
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
import app.murmur.voice.data.KeyboardSettings
import app.murmur.voice.keyboard.DictationController
import app.murmur.voice.keyboard.DictationState
import app.murmur.voice.keyboard.DictationUi
import app.murmur.voice.keyboard.KeyHaptics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

private const val TAG = "MurmurBubble"
private const val CHANNEL_ID = "murmur_bubble"

/**
 * Floating Murmur bubble: a draggable always-on-top dot that lets you talk into whichever app
 * currently has focus without switching keyboards.
 *
 * - **Tap** starts hands-free dictation; tap again to stop and insert the text.
 * - **Hold** records while the finger is down and inserts the text on release.
 * - **Drag** repositions the bubble (it snaps to the nearest screen edge on release).
 *
 * Runs in its own `:bubble` process so the microphone, recognizer model and bubble view never add
 * weight to the keyboard IME process. It reuses the same [DictationController] as the keyboard's
 * voice panel, so the session-threading guarantees are identical.
 *
 * Text is inserted through [MurmurOverlayAccessibilityService] when Murmur's overlay accessibility
 * service is enabled (ACTION_SET_TEXT on the focused editable node). Otherwise it falls back to the
 * clipboard with a toast so a transcript is never silently lost.
 */
class MurmurBubbleService : Service() {
    private lateinit var settings: KeyboardSettings
    private lateinit var models: ModelRepository
    private lateinit var windowManager: WindowManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate + CoroutineExceptionHandler { _, error ->
        Diagnostics.log(TAG, "uncaught bubble coroutine failure", error)
    })
    private val recorder = Recorder()
    private val haptics by lazy { KeyHaptics(this) }
    private val mainHandler = Handler(Looper.getMainLooper())
    private var bubbleView: BubbleView? = null
    private var layoutParams: WindowManager.LayoutParams? = null
    private var lastHaptic = 0L
    private var handsFree = false
    private var overlayAccessibilityEnabled = false
    private val gesture = BubbleGesture()
    private var holdConsumed = false
    private var pressDownAt = 0L
    private var lastRawX = 0f
    private var lastRawY = 0f

    private val holdRunnable = Runnable {
        val view = bubbleView ?: return@Runnable
        if (gesture.onHoldElapsed() && dictation.state == DictationState.IDLE) {
            holdConsumed = true
            view.bubbleMode = BubbleMode.HOLD
            view.syncWindowSize()
            view.invalidate()
            beginDictation(handsFree = false)
        }
    }

    private val accessibilityReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            overlayAccessibilityEnabled = OverlayBridge.isEnabled(this@MurmurBubbleService)
            bubbleView?.invalidate()
        }
    }

    private val modelGate = object : ModelGate {
        override suspend fun acquire(language: String): ModelLease {
            models.initialize()
            val resolved = models.resolve(language)
                ?: error("Install this language pack in Murmur settings first.")
            return ModelLease(models.acquire(resolved.packId), resolved.language)
        }

        override fun release(handle: Long) = models.releaseHandle(handle)
    }

    private val bubbleUi = object : DictationUi {
        override fun setDictation(preview: String, active: Boolean, processing: Boolean) {
            val view = bubbleView ?: return
            view.preview = preview
            view.processing = processing
            view.active = active
            // (active=false, processing=true) is the controller's "preparing the model" signal from
            // onMicDown; (active=true, processing=true) is finishing; active alone is recording.
            view.bubbleMode = when {
                active && processing -> BubbleMode.PROCESSING
                active -> if (handsFree) BubbleMode.HANDS_FREE else BubbleMode.HOLD
                processing -> BubbleMode.PREPARING
                else -> BubbleMode.IDLE
            }
            view.syncWindowSize()
            view.invalidate()
        }

        override fun amplitude(level: Float) {
            bubbleView?.let { view ->
                view.amplitude = level
                view.invalidate()
            }
        }

        override fun showError(message: String) {
            val view = bubbleView
            view?.error = message
            if (view?.bubbleMode != BubbleMode.IDLE) {
                view?.bubbleMode = BubbleMode.IDLE
                view?.syncWindowSize()
            }
            view?.invalidate()
            Toast.makeText(this@MurmurBubbleService, message, Toast.LENGTH_LONG).show()
            mainHandler.postDelayed({
                val current = bubbleView
                if (current != null && current.error == message) {
                    current.error = ""
                    current.invalidate()
                }
            }, ERROR_DISPLAY_MS)
        }
    }

    private val dictationDelegate = lazy {
        DictationController(
            engine = TinyAsrEngine,
            recorder = recorder,
            models = modelGate,
            ui = bubbleUi,
            scope = scope,
            ioDispatcher = Dispatchers.IO,
            language = { settings.languageCode },
            onCommit = ::commitText,
            onHaptic = ::haptic,
        )
    }
    private val dictation: DictationController get() = dictationDelegate.value
    private val dictationInitialized: Boolean get() = dictationDelegate.isInitialized()

    override fun onCreate() {
        super.onCreate()
        val container = (application as MurmurApp).container
        settings = container.settingsKeyboard
        models = container.models
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        overlayAccessibilityEnabled = OverlayBridge.isEnabled(this)
        val stateFilter = IntentFilter(OverlayBridge.ACTION_STATE_CHANGED)
        ContextCompat.registerReceiver(this, accessibilityReceiver, stateFilter, ContextCompat.RECEIVER_NOT_EXPORTED)
        scope.launch {
            try {
                models.initialize()
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                Diagnostics.log(TAG, "bubble model init failed", t)
            }
        }
        createNotificationChannel()
        val foregrounded = runCatching { startForeground(NOTIFICATION_ID, buildNotification()) }.isSuccess
        if (!foregrounded) {
            Diagnostics.log(TAG, "could not start bubble foreground service", null)
            stopSelf()
            return
        }
        showBubble()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            settings.updateBubbleEnabled(false)
            stopSelf()
            return START_NOT_STICKY
        }
        if (bubbleView == null) showBubble()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        handsFree = false
        if (dictationInitialized) dictation.cancel()
        runCatching { unregisterReceiver(accessibilityReceiver) }
        bubbleView?.let { view -> runCatching { windowManager.removeView(view) } }
        bubbleView = null
        scope.cancel()
        runCatching { haptics.release() }
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, getString(R.string.bubble_channel_name), NotificationManager.IMPORTANCE_LOW)
            channel.description = getString(R.string.bubble_channel_desc)
            channel.setShowBadge(false)
            (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stop = PendingIntent.getService(
            this, 1, Intent(this, MurmurBubbleService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) Notification.Builder(this, CHANNEL_ID) else @Suppress("DEPRECATION") Notification.Builder(this)
        return builder
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle(getString(R.string.bubble_notification_title))
            .setContentText(getString(R.string.bubble_notification_text))
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(0, getString(R.string.bubble_notification_hide), stop)
            .build()
    }

    private fun showBubble() {
        if (bubbleView != null) return
        val density = resources.displayMetrics.density
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = resources.displayMetrics.widthPixels - ((BUBBLE_SIZE_DP + 10) * density).toInt()
            y = (resources.displayMetrics.heightPixels * 0.34f).toInt()
        }
        layoutParams = params
        val view = BubbleView(this)
        view.touchHandler = { event -> handleBubbleTouch(event) }
        view.onSizeChangedCallback = { updateWindowSize() }
        val added = runCatching { windowManager.addView(view, params) }.isSuccess
        if (!added) {
            // Overlay permission may have been revoked while the service was running.
            Diagnostics.log(TAG, "could not add bubble overlay; permission missing?", null)
            stopSelf()
            return
        }
        bubbleView = view
    }

    /**
     * The bubble window grows into the listening pill while recording and shrinks back afterwards.
     * The window is re-anchored on the right edge so the pill expands toward the screen centre.
     */
    private fun updateWindowSize() {
        val view = bubbleView ?: return
        val params = layoutParams ?: return
        val metrics = resources.displayMetrics
        val bubbleWidth = ((BUBBLE_SIZE_DP + 4) * metrics.density).toInt()
        val pillWidth = minOf((PILL_MAX_WIDTH_DP * metrics.density).toInt(), metrics.widthPixels - bubbleWidth)
        val wanted = if (view.expanded) view.desiredWidth(pillWidth) else bubbleWidth
        // Decide the anchor side from the window's current bounds (pill or orb) so collapsing the pill
        // returns the orb to the same screen edge it expanded from.
        val rightAligned = params.x + params.width / 2 >= metrics.widthPixels / 2
        if (wanted != params.width) {
            params.width = wanted
            if (rightAligned) {
                params.x = (metrics.widthPixels - wanted - (4 * metrics.density).toInt()).coerceAtLeast(0)
            } else {
                params.x = params.x.coerceAtMost(maxOf(0, metrics.widthPixels - wanted))
            }
            runCatching { windowManager.updateViewLayout(view, params) }
        }
    }

    private fun handleBubbleTouch(event: MotionEvent): Boolean {
        val view = bubbleView ?: return false
        val params = layoutParams ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                holdConsumed = false
                pressDownAt = SystemClock.uptimeMillis()
                lastRawX = event.rawX
                lastRawY = event.rawY
                gesture.onDown(event.rawX, event.rawY, pressDownAt)
                mainHandler.postDelayed(holdRunnable, BubbleGesture.HOLD_THRESHOLD_MS)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (gesture.onMove(event.rawX, event.rawY)) {
                    mainHandler.removeCallbacks(holdRunnable)
                    if (holdConsumed) {
                        // Dragging away does not cancel a hold that already started recording.
                    } else {
                        params.x += (event.rawX - lastRawX).toInt()
                        params.y += (event.rawY - lastRawY).toInt()
                        clampToScreen(view, params)
                        lastRawX = event.rawX
                        lastRawY = event.rawY
                        runCatching { windowManager.updateViewLayout(view, params) }
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                mainHandler.removeCallbacks(holdRunnable)
                val elapsed = SystemClock.uptimeMillis() - pressDownAt
                val action = gesture.onUpAt(elapsed, event.rawX, event.rawY)
                when (action) {
                    BubbleAction.MOVE -> snapToEdge(params)
                    BubbleAction.HOLD_TO_TALK -> beginDictation(handsFree = false)
                    BubbleAction.TAP_TO_TOGGLE -> {
                        if (event.actionMasked == MotionEvent.ACTION_UP) {
                            if (dictation.state == DictationState.IDLE) {
                                handsFree = true
                                beginDictation(handsFree = true)
                            } else if (handsFree) {
                                handsFree = false
                                dictation.onMicUp()
                            }
                        }
                    }
                    BubbleAction.NONE -> {
                        if (event.actionMasked == MotionEvent.ACTION_UP && holdConsumed) {
                            handsFree = false
                            dictation.onMicUp()
                        }
                    }
                }
                holdConsumed = false
                return true
            }
        }
        return true
    }

    private fun beginDictation(handsFree: Boolean) {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            this.handsFree = false
            startActivity(Intent(this, PermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        val view = bubbleView ?: return
        view.error = ""
        view.bubbleMode = if (handsFree) BubbleMode.HANDS_FREE else BubbleMode.HOLD
        view.syncWindowSize()
        view.invalidate()
        haptic()
        dictation.onMicDown()
    }

    private fun clampToScreen(view: View, params: WindowManager.LayoutParams) {
        val metrics = resources.displayMetrics
        val w = view.measuredWidth.takeIf { it > 0 } ?: (BUBBLE_SIZE_DP * metrics.density).toInt()
        val h = view.measuredHeight.takeIf { it > 0 } ?: (BUBBLE_SIZE_DP * metrics.density).toInt()
        params.x = params.x.coerceIn(0, maxOf(0, metrics.widthPixels - w))
        params.y = params.y.coerceIn(0, maxOf(0, metrics.heightPixels - h))
    }

    private fun snapToEdge(params: WindowManager.LayoutParams) {
        val metrics = resources.displayMetrics
        val density = metrics.density
        val bubbleWidth = ((BUBBLE_SIZE_DP + 4) * density).toInt()
        val margin = (4 * density).toInt()
        params.x = if (params.x + bubbleWidth / 2 < metrics.widthPixels / 2) margin else metrics.widthPixels - bubbleWidth - margin
        bubbleView?.let { view -> runCatching { windowManager.updateViewLayout(view, params) } }
    }

    private fun commitText(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        settings.reload() // keep the bubble target mode in sync with changes made in Settings
        when (settings.bubbleTargetMode) {
            "clipboard" -> {
                copyToClipboard(clean)
                return
            }
            "insert" -> {
                insertIntoField(clean)
                return
            }
            else -> {
                showTargetChooser(clean)
                return
            }
        }
    }

    private fun insertIntoField(clean: String) {
        val inserted = overlayAccessibilityEnabled && OverlayBridge.insertText(this, clean)
        if (inserted) {
            Diagnostics.event("bubble inserted chars=${clean.length}")
            haptic()
            bubbleView?.let { view ->
                view.preview = clean
                view.bubbleMode = BubbleMode.IDLE
                view.syncWindowSize()
                view.invalidate()
            }
            mainHandler.postDelayed({
                bubbleView?.let { view ->
                    view.preview = ""
                    view.invalidate()
                }
            }, RESULT_DISPLAY_MS)
        } else {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), clean))
            Diagnostics.event("bubble copied chars=${clean.length} to clipboard")
            Toast.makeText(this, getString(R.string.bubble_copied), Toast.LENGTH_LONG).show()
            bubbleView?.let { view ->
                view.bubbleMode = BubbleMode.IDLE
                view.syncWindowSize()
                view.invalidate()
            }
        }
        handsFree = false
    }

    private fun copyToClipboard(clean: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), clean))
        Diagnostics.event("bubble copied chars=${clean.length} to clipboard")
        Toast.makeText(this, getString(R.string.bubble_copied), Toast.LENGTH_LONG).show()
        bubbleView?.let { view ->
            view.bubbleMode = BubbleMode.IDLE
            view.syncWindowSize()
            view.invalidate()
        }
        handsFree = false
    }

    /** Default "ask" mode: after the bubble stops, offer Insert or Copy so nothing is sent or typed by surprise. */
    private fun showTargetChooser(clean: String) {
        val view = bubbleView
        if (view != null) {
            view.bubbleMode = BubbleMode.IDLE
            view.syncWindowSize()
            view.invalidate()
        }
        // Heads-up prompt via a small themed activity (overlay services cannot reliably show app dialogs).
        val chooser = Intent(this, BubbleTargetActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(BubbleTargetActivity.EXTRA_TEXT, clean)
        startActivity(chooser)
        handsFree = false
    }

    private fun haptic() {
        if (!settings.haptics) return
        val now = SystemClock.uptimeMillis()
        if (now - lastHaptic > 200) {
            lastHaptic = now
            runCatching { haptics.tick(settings.vibrationStrength) }
        }
    }

    private enum class BubbleMode { IDLE, PREPARING, HOLD, HANDS_FREE, PROCESSING }

    /** The drawn floating dot, in the keyboard's ink/lime palette. */
    private class BubbleView(context: Context) : View(context) {
        var bubbleMode: BubbleMode = BubbleMode.IDLE
        var amplitude: Float = 0f
        var preview: String = ""
        var processing: Boolean = false
        var active: Boolean = false
        var error: String = ""
        var touchHandler: ((MotionEvent) -> Boolean)? = null
        var onSizeChangedCallback: (() -> Unit)? = null

        /** Width this view wants for the current mode (orb vs expanded pill), clamped to [maxPill]. */
        fun desiredWidth(maxPill: Int): Int =
            if (expanded) maxOf(((BUBBLE_SIZE_DP + 4) * density).toInt(), maxPill) else ((BUBBLE_SIZE_DP + 4) * density).toInt()

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            if (w != oldw) onSizeChangedCallback?.invoke()
        }

        /** Requests a layout pass in the window that matches the current mode. */
        fun syncWindowSize() {
            onSizeChangedCallback?.invoke()
        }

        private val density = resources.displayMetrics.density
        private val radius = BUBBLE_SIZE_DP / 2f * density
        private val lime = Color.parseColor("#C8F57A")
        private val ink = Color.parseColor("#0B100D")
        private val paper = Color.parseColor("#F3F5EE")
        private val mist = Color.parseColor("#9CA99F")
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#1D2A24") }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.6f * density
            color = lime
        }
        private val accent = Paint(Paint.ANTI_ALIAS_FLAG)
        private val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = 2.2f * density
            color = ink
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.LEFT
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        }
        private val rect = RectF()
        private var phase = 0f
        private var breathPhase = 0f

        /** True while the bubble is expanded into the listening pill. */
        val expanded: Boolean get() = bubbleMode != BubbleMode.IDLE

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val wanted = ((BUBBLE_SIZE_DP + 4) * density).toInt()
            if (expanded) {
                val pillWidth = (PILL_MAX_WIDTH_DP * density).toInt().coerceAtMost(MeasureSpec.getSize(widthMeasureSpec).takeIf { it > 0 } ?: (PILL_MAX_WIDTH_DP * density).toInt())
                setMeasuredDimension(maxOf(wanted, pillWidth), wanted)
            } else {
                setMeasuredDimension(wanted, wanted)
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean = touchHandler?.invoke(event) ?: super.onTouchEvent(event)

        /**
         * The expanded state is a dark rounded pill that grows out of the orb: live transcript on the
         * left, a pulsing waveform, and "tap to stop" / "finishing" hint on the right. The bubble is
         * drawn anchored to its right edge so it expands toward the screen centre instead of off-screen.
         */
        private fun drawExpandedPill(canvas: Canvas, cy: Float, recording: Boolean) {
            val pillHeight = radius * 2f
            val pillRadius = pillHeight / 2f
            val right = width.toFloat() - 2f * density
            val left = right - (PILL_MAX_WIDTH_DP * density)
            val top = cy - pillRadius
            val bottom = cy + pillRadius
            // Soft glow behind the pill
            accent.color = Color.argb(40, 200, 245, 122)
            rect.set(left - 3 * density, top - 3 * density, right + 3 * density, bottom + 3 * density)
            canvas.drawRoundRect(rect, pillRadius + 3 * density, pillRadius + 3 * density, accent)
            fill.color = Color.parseColor("#16211C")
            rect.set(left, top, right, bottom)
            canvas.drawRoundRect(rect, pillRadius, pillRadius, fill)
            // Lime rim
            ring.color = Color.parseColor("#4E6B45")
            ring.strokeWidth = 1.4f * density
            rect.set(left + 0.7f * density, top + 0.7f * density, right - 0.7f * density, bottom - 0.7f * density)
            canvas.drawRoundRect(rect, pillRadius, pillRadius, ring)
            ring.strokeWidth = 1.6f * density
            // Live waveform on the left inside the pill
            val waveLeft = left + pillRadius
            val waveCx = waveLeft + 6 * density
            val bars = 7
            val bw = 2.4f * density
            val gap = 2.6f * density
            val totalWave = bars * bw + (bars - 1) * gap
            val startX = waveCx - totalWave / 2f + bw / 2f
            glyph.color = lime
            val drift = (SystemClock.uptimeMillis() % 1200L) / 1200f
            for (i in 0 until bars) {
                val t = i.toFloat() / (bars - 1)
                val env = 0.35f + 0.65f * sin(t * PI).toFloat()
                val animated = 0.5f + 0.5f * sin((t * 3f + drift * 2f) * PI * 2f).toFloat()
                val h = (3.0f + (amplitude * 9f + animated * 3.5f) * env) * density
                val x = startX + i * (bw + gap)
                rect.set(x - bw / 2f, cy - h, x + bw / 2f, cy + h)
                canvas.drawRoundRect(rect, bw / 2f, bw / 2f, glyph)
            }
            // Transcript / status text
            textPaint.textSize = 13.5f * density
            textPaint.textAlign = Paint.Align.LEFT
            val textLeft = waveCx + totalWave / 2f + 9 * density
            val hint = when {
                bubbleMode == BubbleMode.PROCESSING -> "Finishing…"
                bubbleMode == BubbleMode.PREPARING -> "Preparing…"
                preview.isNotBlank() -> preview
                else -> "Listening…"
            }
            textPaint.color = if (preview.isNotBlank() || bubbleMode == BubbleMode.PROCESSING || bubbleMode == BubbleMode.PREPARING) paper else mist
            val maxText = (right - pillRadius - textLeft - 4 * density).coerceAtLeast(10f)
            val shown = ellipsize(hint, textPaint, maxText)
            val baseline = cy - (textPaint.ascent() + textPaint.descent()) / 2f
            canvas.drawText(shown, textLeft, baseline, textPaint)
            // Right side: stop dot while recording, spinner while processing
            val dotCx = right - pillRadius
            if (bubbleMode == BubbleMode.PROCESSING || bubbleMode == BubbleMode.PREPARING) {
                ring.color = lime
                ring.strokeWidth = 2.2f * density
                rect.set(dotCx - 9 * density, cy - 9 * density, dotCx + 9 * density, cy + 9 * density)
                canvas.drawArc(rect, phase, 110f, false, ring)
                phase = (phase + 9f) % 360f
                ring.strokeWidth = 1.6f * density
            } else {
                accent.color = lime
                canvas.drawCircle(dotCx, cy, 5.5f * density, accent)
                accent.color = ink
                canvas.drawRoundRect(dotCx - 2f * density, cy - 2f * density, dotCx + 2f * density, cy + 2f * density, density, density, accent)
            }
            textPaint.textAlign = Paint.Align.CENTER
            postInvalidateOnAnimation()
        }

        private fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
            if (paint.measureText(text) <= maxWidth) return text
            val ellipsis = "…"
            val ew = paint.measureText(ellipsis)
            val count = paint.breakText(text, true, (maxWidth - ew).coerceAtLeast(0f), null)
            return text.take(count.coerceAtLeast(1)).trimEnd() + ellipsis
        }

        override fun onDraw(canvas: Canvas) {
            val cy = height / 2f
            val recording = bubbleMode == BubbleMode.HOLD || bubbleMode == BubbleMode.HANDS_FREE
            val expanded = bubbleMode != BubbleMode.IDLE
            if (expanded) {
                drawExpandedPill(canvas, cy, recording)
                return
            }
            val cx = width / 2f
            fill.color = Color.parseColor("#1D2A24")
            canvas.drawCircle(cx, cy, radius, fill)
            when (bubbleMode) {
                BubbleMode.PROCESSING, BubbleMode.PREPARING -> {
                    ring.color = ink
                    ring.strokeWidth = 2.2f * density
                    rect.set(cx - radius + 6 * density, cy - radius + 6 * density, cx + radius - 6 * density, cy + radius - 6 * density)
                    canvas.drawArc(rect, phase, 110f, false, ring)
                    ring.strokeWidth = 1.6f * density
                    phase = (phase + 9f) % 360f
                    postInvalidateOnAnimation()
                }
                BubbleMode.HOLD, BubbleMode.HANDS_FREE -> {
                    val bars = 5
                    val bw = 2.2f * density
                    val gap = 2.4f * density
                    val startX = cx - (bars * bw + (bars - 1) * gap) / 2f + bw / 2f
                    glyph.color = ink
                    for (i in 0 until bars) {
                        val t = i.toFloat() / (bars - 1)
                        val env = 0.4f + 0.6f * sin(t * PI).toFloat()
                        val h = (3.2f + amplitude * 7f * env) * density
                        val x = startX + i * (bw + gap)
                        rect.set(x - bw / 2f, cy - h, x + bw / 2f, cy + h)
                        canvas.drawRoundRect(rect, bw / 2f, bw / 2f, glyph)
                    }
                    postInvalidateOnAnimation()
                }
                BubbleMode.IDLE -> {
                    // Pearl-like orb: soft lime rim, gentle breathing halo, three-bar murmur glyph.
                    val breathe = (sin(breathPhase * 2f * PI).toFloat() + 1f) / 2f
                    accent.color = Color.argb((18 + 22 * breathe).toInt(), 200, 245, 122)
                    canvas.drawCircle(cx, cy, radius + (2.5f + breathe * 2.5f) * density, accent)
                    ring.color = lime
                    canvas.drawCircle(cx, cy, radius - 1.2f * density, ring)
                    glyph.color = lime
                    val bars = 3
                    val bw = 3.0f * density
                    val gap = 3.2f * density
                    val startX = cx - (bars * bw + (bars - 1) * gap) / 2f + bw / 2f
                    val wobble = 1f + 0.16f * sin(breathPhase * 2f * PI).toFloat()
                    val heights = floatArrayOf(0.46f, 0.80f * wobble, 0.46f)
                    for (i in 0 until bars) {
                        val h = radius * 0.5f * heights[i].coerceAtMost(1f)
                        val x = startX + i * (bw + gap)
                        rect.set(x - bw / 2f, cy - h, x + bw / 2f, cy + h)
                        canvas.drawRoundRect(rect, bw / 2f, bw / 2f, glyph)
                    }
                    breathPhase = (breathPhase + 0.014f) % 1f
                    postInvalidateOnAnimation()
                }
            }
            if (preview.isNotEmpty() || error.isNotEmpty()) {
                accent.color = if (error.isNotEmpty()) Color.parseColor("#F0A35E") else paper
                canvas.drawCircle(cx + radius * 0.7f, cy - radius * 0.7f, 3.4f * density, accent)
            }
        }
    }

    companion object {
        const val ACTION_STOP = "app.murmur.voice.overlay.STOP"
        private const val NOTIFICATION_ID = 4102
        internal const val BUBBLE_SIZE_DP = 64
        internal const val PILL_MAX_WIDTH_DP = 236
        private const val ERROR_DISPLAY_MS = 2600L
        private const val RESULT_DISPLAY_MS = 1400L
    }
}

/**
 * Thin bridge to the overlay [MurmurOverlayAccessibilityService]: only the enabled state and a
 * single "insert [text] into the focused field" call. The service exposes no general-purpose API.
 */
object OverlayBridge {
    const val ACTION_STATE_CHANGED = "app.murmur.voice.overlay.STATE_CHANGED"

    @Volatile
    private var service: MurmurOverlayAccessibilityService? = null

    fun attach(service: MurmurOverlayAccessibilityService) {
        this.service = service
    }

    fun detach(service: MurmurOverlayAccessibilityService) {
        if (this.service === service) this.service = null
    }

    fun isEnabled(context: Context): Boolean {
        val component = ComponentName(context, MurmurOverlayAccessibilityService::class.java)
        val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
        return enabled.split(':').any {
            it.equals(component.flattenToString(), ignoreCase = true) || it.equals(component.flattenToShortString(), ignoreCase = true)
        }
    }

    fun insertText(context: Context, text: String): Boolean = service?.insertText(text) == true

    fun settingsIntent(context: Context): Intent =
        Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
}

/**
 * Minimal accessibility service used only as a text-injection channel for the floating bubble.
 * It does not read window content for any other purpose, does not log it, and exposes no actions
 * to other apps.
 */
class MurmurOverlayAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        OverlayBridge.attach(this)
        Diagnostics.event("overlay accessibility connected")
        sendBroadcast(Intent(OverlayBridge.ACTION_STATE_CHANGED).setPackage(packageName))
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        OverlayBridge.detach(this)
        Diagnostics.event("overlay accessibility disconnected")
        sendBroadcast(Intent(OverlayBridge.ACTION_STATE_CHANGED).setPackage(packageName))
        super.onDestroy()
    }

    /** Inserts [text] into the currently focused editable field, if there is one. */
    fun insertText(text: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val focused = findFocusedEditable(root) ?: return false
        val arguments = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        if (focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)) return true
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("murmur", text))
        return focused.performAction(AccessibilityNodeInfo.ACTION_PASTE)
    }

    private fun findFocusedEditable(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isFocused && node.isEditable) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            findFocusedEditable(child)?.let { return it }
        }
        return null
    }
}
