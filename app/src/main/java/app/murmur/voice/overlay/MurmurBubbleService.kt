package app.murmur.voice.overlay

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.animation.ValueAnimator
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
import android.content.pm.ServiceInfo
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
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
import android.view.animation.DecelerateInterpolator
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
import app.murmur.voice.keyboard.ImeInputBridge
import app.murmur.voice.keyboard.KeyHaptics
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.sin

private const val TAG = "MurmurBubble"
private const val CHANNEL_ID = "murmur_bubble"

/**
 * Floating Murmur bubble: a compact, edge-docking orb that lets you dictate into whichever app
 * currently has focus without switching keyboards.
 *
 * - **Tap** starts hands-free dictation; tap the pill again to stop.
 * - **Hold** records while pressed and finishes on release.
 * - **Drag** repositions the orb with a smooth edge-snap; drag onto the bottom **×** target to hide.
 *
 * Runs in the main app process so it shares the loaded model cache, settings, and direct
 * [OverlayBridge] connection without adding weight to the keyboard layout. It reuses the same
 * [DictationController] as the keyboard's voice panel, so the session-threading guarantees are
 * identical.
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
    private var dismissView: DismissTargetView? = null
    private var dismissParams: WindowManager.LayoutParams? = null
    private var snapAnimator: ValueAnimator? = null
    private var lastHaptic = 0L
    private var handsFree = false
    private var overDismiss = false
    private var dockedRight = true
    private val gesture = BubbleGesture()
    private var holdConsumed = false
    private var pressDownAt = 0L
    private var lastRawX = 0f
    private var lastRawY = 0f

    private val resetDoneRunnable = Runnable {
        val view = bubbleView ?: return@Runnable
        if (view.bubbleMode == BubbleMode.DONE) {
            view.bubbleMode = BubbleMode.IDLE
            view.statusText = ""
            view.preview = ""
            view.syncWindowSize()
            view.invalidate()
        }
    }

    private val holdRunnable = Runnable {
        val view = bubbleView ?: return@Runnable
        if (gesture.onHoldElapsed() && dictation.state == DictationState.IDLE) {
            holdConsumed = true
            view.orbPressed = false
            view.bubbleMode = BubbleMode.HOLD
            view.syncWindowSize()
            view.invalidate()
            beginDictation(handsFree = false)
        }
    }

    private val targetResultReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.getStringExtra(BubbleTargetActivity.EXTRA_RESULT)) {
                BubbleTargetActivity.RESULT_INSERTED -> showDoneFlash(getString(R.string.bubble_status_inserted))
                BubbleTargetActivity.RESULT_COPIED -> showDoneFlash(getString(R.string.bubble_status_copied))
            }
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
            if (!active && !processing && view.bubbleMode == BubbleMode.DONE) return
            view.preview = preview
            view.processing = processing
            view.active = active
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
                view.setTargetAmplitude(level)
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
        ContextCompat.registerReceiver(
            this,
            targetResultReceiver,
            IntentFilter(BubbleTargetActivity.ACTION_RESULT),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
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
        val notification = buildNotification()
        val foregroundResult = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE,
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        }
        foregroundResult.onFailure { error ->
            Diagnostics.log(TAG, "could not start bubble foreground service", error)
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
        snapAnimator?.cancel()
        snapAnimator = null
        mainHandler.removeCallbacksAndMessages(null)
        hideDismissTarget()
        if (dictationInitialized) dictation.cancel()
        runCatching { unregisterReceiver(targetResultReceiver) }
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
            .setSmallIcon(R.drawable.ic_bubble_wave)
            .setContentTitle(getString(R.string.bubble_notification_title))
            .setContentText(getString(R.string.bubble_notification_text))
            .setContentIntent(open)
            .setOngoing(true)
            .addAction(0, getString(R.string.bubble_notification_hide), stop)
            .build()
    }

    private fun overlayType(): Int =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

    private fun showBubble() {
        if (bubbleView != null) return
        val density = resources.displayMetrics.density
        val windowSize = (WINDOW_SIZE_DP * density).toInt()
        val margin = (EDGE_MARGIN_DP * density).toInt()
        dockedRight = true
        val params = WindowManager.LayoutParams(
            windowSize,
            windowSize,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = resources.displayMetrics.widthPixels - windowSize - margin
            y = (resources.displayMetrics.heightPixels * 0.34f).toInt()
        }
        layoutParams = params
        val view = BubbleView(this)
        view.dockedRight = dockedRight
        view.touchHandler = { event -> handleBubbleTouch(event) }
        view.onSizeChangedCallback = { updateWindowSize() }
        val added = runCatching { windowManager.addView(view, params) }.isSuccess
        if (!added) {
            Diagnostics.log(TAG, "could not add bubble overlay; permission missing?", null)
            stopSelf()
            return
        }
        bubbleView = view
    }

    private fun showDismissTarget() {
        if (dismissView != null) return
        val metrics = resources.displayMetrics
        val density = metrics.density
        val size = (DISMISS_TARGET_WINDOW_DP * density).toInt()
        val params = WindowManager.LayoutParams(
            size,
            size,
            overlayType(),
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (metrics.widthPixels - size) / 2
            y = metrics.heightPixels - size - (52 * density).toInt()
        }
        val view = DismissTargetView(this)
        if (runCatching { windowManager.addView(view, params) }.isSuccess) {
            dismissView = view
            dismissParams = params
            view.alpha = 0f
            view.scaleX = 0.7f
            view.scaleY = 0.7f
            view.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(150L).start()
        }
    }

    private fun hideDismissTarget() {
        overDismiss = false
        val view = dismissView ?: return
        dismissView = null
        dismissParams = null
        runCatching { windowManager.removeView(view) }
    }

    private fun isOverDismissTarget(params: WindowManager.LayoutParams, view: View): Boolean {
        val target = dismissParams ?: return false
        val w = if (params.width > 0) params.width else view.width
        val h = if (params.height > 0) params.height else view.height
        val bx = params.x + w / 2f
        val by = params.y + h / 2f
        val tx = target.x + target.width / 2f
        val ty = target.y + target.height / 2f
        val threshold = 68f * resources.displayMetrics.density
        return hypot(bx - tx, by - ty) <= threshold
    }

    /**
     * Expands the window into the sleek listening/confirmation pill anchored on whichever edge
     * the orb is docked on, and shrinks cleanly back to the compact orb when idle.
     */
    private fun updateWindowSize() {
        val view = bubbleView ?: return
        val params = layoutParams ?: return
        val metrics = resources.displayMetrics
        val density = metrics.density
        val orbWindow = (WINDOW_SIZE_DP * density).toInt()
        val margin = (EDGE_MARGIN_DP * density).toInt()
        val maxPill = minOf((PILL_MAX_WIDTH_DP * density).toInt(), metrics.widthPixels - margin * 2)
        val wanted = if (view.expanded) view.desiredWidth(maxOf(orbWindow, maxPill)) else orbWindow
        view.dockedRight = dockedRight
        if (wanted != params.width || orbWindow != params.height) {
            params.width = wanted
            params.height = orbWindow
            params.x = if (dockedRight) {
                (metrics.widthPixels - wanted - margin).coerceAtLeast(0)
            } else {
                margin.coerceAtMost(maxOf(0, metrics.widthPixels - wanted))
            }
            runCatching { windowManager.updateViewLayout(view, params) }
        }
    }

    private fun handleBubbleTouch(event: MotionEvent): Boolean {
        val view = bubbleView ?: return false
        val params = layoutParams ?: return false
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                snapAnimator?.cancel()
                holdConsumed = false
                overDismiss = false
                pressDownAt = SystemClock.uptimeMillis()
                lastRawX = event.rawX
                lastRawY = event.rawY
                gesture.onDown(event.rawX, event.rawY, pressDownAt)
                view.orbPressed = true
                view.invalidate()
                if (view.bubbleMode == BubbleMode.IDLE) {
                    mainHandler.postDelayed(holdRunnable, BubbleGesture.HOLD_THRESHOLD_MS)
                }
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (gesture.onMove(event.rawX, event.rawY)) {
                    mainHandler.removeCallbacks(holdRunnable)
                    view.orbPressed = false
                    if (!holdConsumed) {
                        if (view.bubbleMode == BubbleMode.IDLE && dismissView == null) {
                            showDismissTarget()
                        }
                        params.x += (event.rawX - lastRawX).toInt()
                        params.y += (event.rawY - lastRawY).toInt()
                        clampToScreen(view, params)
                        lastRawX = event.rawX
                        lastRawY = event.rawY
                        runCatching { windowManager.updateViewLayout(view, params) }
                        if (dismissView != null) {
                            val nowOver = isOverDismissTarget(params, view)
                            if (nowOver != overDismiss) {
                                overDismiss = nowOver
                                dismissView?.isDropActive = nowOver
                                dismissView?.invalidate()
                                if (nowOver) haptic()
                            }
                        }
                    }
                }
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                mainHandler.removeCallbacks(holdRunnable)
                view.orbPressed = false
                view.invalidate()
                val elapsed = SystemClock.uptimeMillis() - pressDownAt
                val action = gesture.onUpAt(elapsed, event.rawX, event.rawY)
                val wasHold = holdConsumed
                val droppedOnDismiss = event.actionMasked == MotionEvent.ACTION_UP && overDismiss && dismissView != null
                holdConsumed = false
                hideDismissTarget()
                if (droppedOnDismiss) {
                    haptic()
                    settings.updateBubbleEnabled(false)
                    stopSelf()
                    return true
                }
                when (action) {
                    BubbleAction.MOVE -> snapToEdge(params)
                    BubbleAction.TAP_TO_TOGGLE, BubbleAction.HOLD_TO_TALK -> {
                        if (event.actionMasked == MotionEvent.ACTION_UP) {
                            if (view.bubbleMode == BubbleMode.DONE) {
                                mainHandler.removeCallbacks(resetDoneRunnable)
                                view.bubbleMode = BubbleMode.IDLE
                                view.statusText = ""
                                view.preview = ""
                                view.syncWindowSize()
                            }
                            if (dictation.state == DictationState.IDLE) {
                                handsFree = true
                                beginDictation(handsFree = true)
                            } else if (handsFree) {
                                handsFree = false
                                dictation.onMicUp()
                            }
                        } else if (wasHold) {
                            handsFree = false
                            dictation.onMicUp()
                        }
                    }
                    BubbleAction.NONE -> {
                        if (wasHold) {
                            handsFree = false
                            dictation.onMicUp()
                        }
                    }
                }
                return true
            }
        }
        return true
    }

    private fun beginDictation(handsFree: Boolean) {
        if (dictation.state != DictationState.IDLE) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            this.handsFree = false
            startActivity(Intent(this, PermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        mainHandler.removeCallbacks(resetDoneRunnable)
        val view = bubbleView ?: return
        view.error = ""
        view.statusText = ""
        view.bubbleMode = if (handsFree) BubbleMode.HANDS_FREE else BubbleMode.HOLD
        view.syncWindowSize()
        view.invalidate()
        haptic()
        dictation.onMicDown()
    }

    private fun clampToScreen(view: View, params: WindowManager.LayoutParams) {
        val metrics = resources.displayMetrics
        val w = if (params.width > 0) params.width else view.measuredWidth.takeIf { it > 0 } ?: (WINDOW_SIZE_DP * metrics.density).toInt()
        val h = if (params.height > 0) params.height else view.measuredHeight.takeIf { it > 0 } ?: (WINDOW_SIZE_DP * metrics.density).toInt()
        params.x = params.x.coerceIn(0, maxOf(0, metrics.widthPixels - w))
        params.y = params.y.coerceIn((24 * metrics.density).toInt(), maxOf(0, metrics.heightPixels - h))
    }

    private fun snapToEdge(params: WindowManager.LayoutParams) {
        val view = bubbleView ?: return
        val metrics = resources.displayMetrics
        val density = metrics.density
        val orbWindow = (WINDOW_SIZE_DP * density).toInt()
        val currentWidth = if (params.width > 0) params.width else orbWindow
        val margin = (EDGE_MARGIN_DP * density).toInt()
        dockedRight = params.x + currentWidth / 2 >= metrics.widthPixels / 2
        view.dockedRight = dockedRight
        val startX = params.x
        val targetX = if (dockedRight) {
            (metrics.widthPixels - currentWidth - margin).coerceAtLeast(0)
        } else {
            margin
        }
        snapAnimator?.cancel()
        snapAnimator = ValueAnimator.ofInt(startX, targetX).apply {
            duration = 200L
            interpolator = DecelerateInterpolator(1.8f)
            addUpdateListener { anim ->
                val activeView = bubbleView ?: return@addUpdateListener
                params.x = anim.animatedValue as Int
                runCatching { windowManager.updateViewLayout(activeView, params) }
            }
            start()
        }
    }

    private fun commitText(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        settings.reload()
        when (settings.bubbleTargetMode) {
            "clipboard" -> copyToClipboard(clean)
            "insert" -> insertIntoField(clean)
            else -> showTargetChooser(clean)
        }
    }

    private fun showDoneFlash(label: String) {
        val view = bubbleView ?: return
        mainHandler.removeCallbacks(resetDoneRunnable)
        view.statusText = label
        view.preview = ""
        view.error = ""
        view.bubbleMode = BubbleMode.DONE
        view.syncWindowSize()
        view.invalidate()
        mainHandler.postDelayed(resetDoneRunnable, RESULT_DISPLAY_MS)
    }

    private fun insertIntoField(clean: String) {
        // 1. Direct IME InputConnection works with zero Accessibility setup whenever Murmur Keyboard is active.
        // 2. Otherwise fall back to the optional Accessibility service (works in any app, keyboard open or hidden).
        val viaIme = ImeInputBridge.commitText(clean)
        val inserted = viaIme || OverlayBridge.insertText(this, clean)
        if (inserted) {
            Diagnostics.event("bubble inserted chars=${clean.length} via=${if (viaIme) "ime" else "a11y"}")
            haptic()
            showDoneFlash(getString(R.string.bubble_status_inserted))
        } else {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), clean))
            Diagnostics.event("bubble copied chars=${clean.length} to clipboard (no target)")
            Toast.makeText(this, getString(R.string.bubble_copied), Toast.LENGTH_LONG).show()
            showDoneFlash(getString(R.string.bubble_status_copied))
        }
        handsFree = false
    }

    private fun copyToClipboard(clean: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), clean))
        Diagnostics.event("bubble copied chars=${clean.length} to clipboard")
        Toast.makeText(this, getString(R.string.bubble_copied), Toast.LENGTH_LONG).show()
        showDoneFlash(getString(R.string.bubble_status_copied))
        handsFree = false
    }

    private fun showTargetChooser(clean: String) {
        bubbleView?.let { view ->
            view.bubbleMode = BubbleMode.IDLE
            view.syncWindowSize()
            view.invalidate()
        }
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

    private enum class BubbleMode { IDLE, PREPARING, HOLD, HANDS_FREE, PROCESSING, DONE }

    /** Floating bottom-center dismiss target shown only while dragging the bubble. */
    private class DismissTargetView(context: Context) : View(context) {
        var isDropActive: Boolean = false
        private val density = resources.displayMetrics.density
        private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.4f * density
        }
        private val cross = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeWidth = 2.0f * density
        }

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            val r = (if (isDropActive) 28f else 24f) * density
            fill.color = if (isDropActive) Color.parseColor("#E63B2520") else Color.parseColor("#DC151F1B")
            canvas.drawCircle(cx, cy, r, fill)
            ring.color = if (isDropActive) Color.parseColor("#F0A35E") else Color.parseColor("#54685C")
            canvas.drawCircle(cx, cy, r - 0.7f * density, ring)
            val s = 6.5f * density
            cross.color = if (isDropActive) Color.parseColor("#FFD2A8") else Color.parseColor("#F3F5EE")
            canvas.drawLine(cx - s, cy - s, cx + s, cy + s, cross)
            canvas.drawLine(cx + s, cy - s, cx - s, cy + s, cross)
        }
    }

    /**
     * Compact, tactile Murmur orb (48 dp inside a 64 dp padded window so shadow and breathing ring
     * never clip) that expands smoothly into a 52 dp pill anchored on either screen edge.
     */
    private class BubbleView(context: Context) : View(context) {
        var bubbleMode: BubbleMode = BubbleMode.IDLE
        var dockedRight: Boolean = true
        var orbPressed: Boolean = false
        var preview: String = ""
        var statusText: String = ""
        var processing: Boolean = false
        var active: Boolean = false
        var error: String = ""
        var touchHandler: ((MotionEvent) -> Boolean)? = null
        var onSizeChangedCallback: (() -> Unit)? = null

        private var targetAmplitude = 0f
        private var smoothedAmplitude = 0f
        private var detached = false

        fun setTargetAmplitude(level: Float) {
            targetAmplitude = level.coerceIn(0f, 1f)
            if (expanded) invalidate()
        }

        fun desiredWidth(maxPill: Int): Int {
            val orbWindow = (WINDOW_SIZE_DP * density).toInt()
            if (!expanded) return orbWindow
            val wanted = if (bubbleMode == BubbleMode.DONE) {
                (DONE_PILL_WIDTH_DP * density).toInt()
            } else {
                (PILL_MAX_WIDTH_DP * density).toInt()
            }
            return wanted.coerceIn(orbWindow, maxPill)
        }

        override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
            super.onSizeChanged(w, h, oldw, oldh)
            updateGestureExclusion(w, h)
            if (w != oldw) onSizeChangedCallback?.invoke()
        }

        override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
            super.onLayout(changed, left, top, right, bottom)
            updateGestureExclusion(right - left, bottom - top)
        }

        private fun updateGestureExclusion(w: Int, h: Int) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && w > 0 && h > 0) {
                systemGestureExclusionRects = listOf(Rect(0, 0, w, h))
            }
        }

        fun syncWindowSize() {
            onSizeChangedCallback?.invoke()
        }

        private val density = resources.displayMetrics.density
        private val orbRadius = ORB_SIZE_DP / 2f * density
        private val pillHeight = PILL_HEIGHT_DP * density
        private val lime = Color.parseColor("#C8F57A")
        private val limeBright = Color.parseColor("#DCFA9F")
        private val ink = Color.parseColor("#0B100D")
        private val paper = Color.parseColor("#F3F5EE")
        private val mist = Color.parseColor("#9CA99F")
        private val pillTypeface = runCatching { resources.getFont(R.font.inter_medium) }.getOrNull() ?: Typeface.DEFAULT

        private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.0f * density
        }
        private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
        }
        private val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.LEFT
            typeface = pillTypeface
        }
        private val rect = RectF()
        private var lastPillKey = -1f
        private var pillRimShader: Shader? = null

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            detached = false
        }

        override fun onDetachedFromWindow() {
            detached = true
            handler?.removeCallbacksAndMessages(null)
            super.onDetachedFromWindow()
        }

        val expanded: Boolean get() = bubbleMode != BubbleMode.IDLE

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val h = (WINDOW_SIZE_DP * density).toInt()
            if (expanded) {
                val maxW = MeasureSpec.getSize(widthMeasureSpec).takeIf { it > 0 } ?: (PILL_MAX_WIDTH_DP * density).toInt()
                setMeasuredDimension(desiredWidth(maxW), h)
            } else {
                setMeasuredDimension(h, h)
            }
        }

        override fun onTouchEvent(event: MotionEvent): Boolean = touchHandler?.invoke(event) ?: super.onTouchEvent(event)

        private fun ensurePillShader(left: Float, top: Float, right: Float, bottom: Float) {
            val key = left + right * 2f + top * 3f
            if (lastPillKey == key) return
            lastPillKey = key
            pillRimShader = LinearGradient(
                left, top, right, bottom,
                limeBright,
                Color.parseColor("#3E5739"),
                Shader.TileMode.CLAMP,
            )
        }

        private fun drawExpandedPill(canvas: Canvas, cy: Float) {
            val pad = PILL_SHADOW_PAD_DP * density
            val pillRadius = pillHeight / 2f
            val left = pad
            val right = (width - pad).coerceAtLeast(left + pillHeight)
            val top = cy - pillRadius
            val bottom = cy + pillRadius

            // Smooth attack/decay on voice level so the bars glide instead of jittering.
            val lerp = if (targetAmplitude > smoothedAmplitude) 0.42f else 0.22f
            smoothedAmplitude += (targetAmplitude - smoothedAmplitude) * lerp

            // Soft layered drop shadow
            shadowPaint.shader = null
            shadowPaint.color = Color.argb(56, 0, 0, 0)
            rect.set(left - 1 * density, top + 2f * density, right + 1 * density, bottom + 4.5f * density)
            canvas.drawRoundRect(rect, pillRadius + 1 * density, pillRadius + 1 * density, shadowPaint)

            // Crisp opaque ink pill body + hairline lime gradient rim (only visible while active)
            fillPaint.shader = null
            fillPaint.color = Color.parseColor("#FA121B17")
            rect.set(left, top, right, bottom)
            canvas.drawRoundRect(rect, pillRadius, pillRadius, fillPaint)

            ensurePillShader(left, top, right, bottom)
            ringPaint.shader = pillRimShader
            ringPaint.strokeWidth = 1.15f * density
            rect.set(left + 0.6f * density, top + 0.6f * density, right - 0.6f * density, bottom - 0.6f * density)
            canvas.drawRoundRect(rect, pillRadius, pillRadius, ringPaint)
            ringPaint.shader = null

            val now = SystemClock.uptimeMillis()

            // Brief confirmation flash pill ("Inserted ✓" / "Copied ✓")
            if (bubbleMode == BubbleMode.DONE) {
                textPaint.textSize = 13f * density
                textPaint.typeface = pillTypeface
                textPaint.textAlign = Paint.Align.CENTER
                textPaint.color = lime
                val baseline = cy - (textPaint.ascent() + textPaint.descent()) / 2f
                canvas.drawText(statusText, (left + right) / 2f, baseline, textPaint)
                textPaint.textAlign = Paint.Align.LEFT
                return
            }

            // Mirror the pill layout depending on docked edge so the stop button stays under the thumb.
            val dotCx = if (dockedRight) right - pillRadius else left + pillRadius
            val waveCx = if (dockedRight) left + 26 * density else right - 26 * density

            // 7-bar filled waveform reacting to voice amplitude
            val bars = 7
            val bw = 2.4f * density
            val gap = 2.4f * density
            val totalWave = bars * bw + (bars - 1) * gap
            val startX = waveCx - totalWave / 2f
            val drift = (now % 1100L) / 1100f
            val isListening = bubbleMode == BubbleMode.HOLD || bubbleMode == BubbleMode.HANDS_FREE
            barPaint.shader = null
            barPaint.color = if (isListening) lime else Color.parseColor("#88A878")
            for (i in 0 until bars) {
                val t = i.toFloat() / (bars - 1)
                val env = 0.35f + 0.65f * sin(t * PI).toFloat()
                val idlePulse = 0.5f + 0.5f * sin((t * 2.5f + drift * 2f) * PI * 2f).toFloat()
                val level = if (isListening) smoothedAmplitude * 10f + idlePulse * 2.8f else idlePulse * 3.2f
                val halfH = (2.2f + level * env).coerceAtMost(11.5f) * density
                val bx = startX + i * (bw + gap)
                rect.set(bx, cy - halfH, bx + bw, cy + halfH)
                canvas.drawRoundRect(rect, bw / 2f, bw / 2f, barPaint)
            }

            // Action button / spinner on the anchored side
            if (bubbleMode == BubbleMode.PROCESSING || bubbleMode == BubbleMode.PREPARING) {
                accentPaint.color = Color.argb(38, 200, 245, 122)
                canvas.drawCircle(dotCx, cy, 12.5f * density, accentPaint)
                val spinAngle = ((now % 900L) / 900f) * 360f
                ringPaint.color = lime
                ringPaint.strokeWidth = 2.0f * density
                rect.set(dotCx - 7.5f * density, cy - 7.5f * density, dotCx + 7.5f * density, cy + 7.5f * density)
                canvas.drawArc(rect, spinAngle, 120f, false, ringPaint)
                ringPaint.strokeWidth = 1.0f * density
            } else {
                accentPaint.color = lime
                canvas.drawCircle(dotCx, cy, 11.5f * density, accentPaint)
                accentPaint.color = ink
                rect.set(dotCx - 4.0f * density, cy - 4.0f * density, dotCx + 4.0f * density, cy + 4.0f * density)
                canvas.drawRoundRect(rect, 1.4f * density, 1.4f * density, accentPaint)
            }

            // Live transcript (tail-aligned so the newest spoken words stay visible!)
            val textLeft = if (dockedRight) waveCx + totalWave / 2f + 9 * density else dotCx + 18 * density
            val textRight = if (dockedRight) dotCx - 18 * density else waveCx - totalWave / 2f - 9 * density
            val maxText = (textRight - textLeft).coerceAtLeast(10f)
            textPaint.textSize = 13f * density
            textPaint.typeface = pillTypeface
            textPaint.textAlign = Paint.Align.LEFT
            val raw = when {
                bubbleMode == BubbleMode.PROCESSING -> context.getString(R.string.kb_transcribing)
                bubbleMode == BubbleMode.PREPARING -> context.getString(R.string.kb_preparing)
                preview.isNotBlank() -> preview.trim()
                else -> context.getString(R.string.kb_listening)
            }
            val isLivePreview = preview.isNotBlank() && isListening
            textPaint.color = if (isLivePreview || bubbleMode == BubbleMode.PROCESSING || bubbleMode == BubbleMode.PREPARING) paper else mist
            val shown = if (isLivePreview) ellipsizeStart(raw, textPaint, maxText) else ellipsizeEnd(raw, textPaint, maxText)
            val baseline = cy - (textPaint.ascent() + textPaint.descent()) / 2f
            canvas.drawText(shown, textLeft, baseline, textPaint)

            if (!detached) postInvalidateOnAnimation()
        }

        private fun ellipsizeEnd(text: String, paint: Paint, maxWidth: Float): String {
            if (paint.measureText(text) <= maxWidth) return text
            val ellipsis = "…"
            val ew = paint.measureText(ellipsis)
            val count = paint.breakText(text, true, (maxWidth - ew).coerceAtLeast(0f), null)
            return text.take(count.coerceAtLeast(1)).trimEnd() + ellipsis
        }

        private fun ellipsizeStart(text: String, paint: Paint, maxWidth: Float): String {
            if (paint.measureText(text) <= maxWidth) return text
            val ellipsis = "…"
            val ew = paint.measureText(ellipsis)
            val count = paint.breakText(text, false, (maxWidth - ew).coerceAtLeast(0f), null)
            return ellipsis + text.takeLast(count.coerceAtLeast(1)).trimStart()
        }

        override fun onDraw(canvas: Canvas) {
            val cy = height / 2f
            if (bubbleMode != BubbleMode.IDLE) {
                drawExpandedPill(canvas, cy)
                return
            }

            // Quiet, tiny, non-glowing idle dot (34 dp visual inside a 48 dp touch target).
            // No continuous animation loop while idle — zero wasted GPU/battery wakeups.
            val cx = width / 2f
            val pressScale = if (orbPressed) 0.90f else 1f
            val r = orbRadius * pressScale

            // Subtle contact shadow so it stays legible over light apps without glowing
            shadowPaint.shader = null
            shadowPaint.color = Color.argb(64, 0, 0, 0)
            canvas.drawCircle(cx, cy + 1.5f * density, r + 1.2f * density, shadowPaint)

            // Matte deep ink body (opaque enough to stay crisp over text)
            fillPaint.shader = null
            fillPaint.color = if (orbPressed) Color.parseColor("#FF1D2A23") else Color.parseColor("#F7131C17")
            canvas.drawCircle(cx, cy, r, fillPaint)

            // Muted hairline border (switches to subtle lime only while actively pressed)
            ringPaint.shader = null
            ringPaint.strokeWidth = 1.0f * density
            ringPaint.color = if (orbPressed) Color.parseColor("#B9E370") else Color.parseColor("#3E5045")
            canvas.drawCircle(cx, cy, r - 0.5f * density, ringPaint)

            // Crisp small filled 3-bar Murmur waveform glyph in calm soft lime
            val barW = 2.4f * density * pressScale
            val barGap = 2.4f * density * pressScale
            val totalW = 3 * barW + 2 * barGap
            val startX = cx - totalW / 2f
            val halfHeights = floatArrayOf(0.22f, 0.40f, 0.22f)
            barPaint.shader = null
            barPaint.color = if (orbPressed) lime else Color.parseColor("#B8DA7A")
            for (i in 0 until 3) {
                val h = orbRadius * halfHeights[i] * pressScale
                val bx = startX + i * (barW + barGap)
                rect.set(bx, cy - h, bx + barW, cy + h)
                canvas.drawRoundRect(rect, barW / 2f, barW / 2f, barPaint)
            }

            // Tiny corner error dot only when something failed
            if (error.isNotEmpty()) {
                accentPaint.color = ink
                canvas.drawCircle(cx + r * 0.68f, cy - r * 0.68f, 4.4f * density, accentPaint)
                accentPaint.color = Color.parseColor("#F0A35E")
                canvas.drawCircle(cx + r * 0.68f, cy - r * 0.68f, 3.0f * density, accentPaint)
            }
        }
    }

    companion object {
        const val ACTION_STOP = "app.murmur.voice.overlay.STOP"
        private const val NOTIFICATION_ID = 4102
        internal const val ORB_SIZE_DP = 34
        internal const val WINDOW_SIZE_DP = 48
        internal const val EDGE_MARGIN_DP = 4
        internal const val PILL_HEIGHT_DP = 44
        internal const val PILL_SHADOW_PAD_DP = 4
        internal const val PILL_MAX_WIDTH_DP = 264
        internal const val DONE_PILL_WIDTH_DP = 128
        private const val DISMISS_TARGET_WINDOW_DP = 64
        private const val ERROR_DISPLAY_MS = 2600L
        private const val RESULT_DISPLAY_MS = 1100L
    }
}

/**
 * Pure cursor-aware insertion calculation for [MurmurOverlayAccessibilityService.insertText],
 * kept free of Android types so it can be unit tested.
 */
internal fun computeInsertedText(
    existing: String,
    isHint: Boolean,
    selStart: Int,
    selEnd: Int,
    insertion: String,
): Pair<String, Int> {
    val clean = insertion.trim()
    val current = if (isHint) "" else existing
    if (current.isEmpty()) return clean to clean.length
    val startsWithPunct = clean.firstOrNull()?.let { it in ".,!?;:)]}" } == true
    if (selStart >= 0 && selEnd >= selStart && selEnd <= current.length) {
        val before = current.substring(0, selStart)
        val after = current.substring(selEnd)
        val prefix = if (before.isNotEmpty() && !before.last().isWhitespace() && !startsWithPunct) " " else ""
        val suffix = if (after.isNotEmpty() && !after.first().isWhitespace() && after.first() !in ".,!?;:)]}") " " else ""
        val inserted = prefix + clean + suffix
        val cursor = before.length + inserted.length - suffix.length
        return (before + inserted + after) to cursor
    }
    val prefix = if (!current.last().isWhitespace() && !startsWithPunct) " " else ""
    val combined = current + prefix + clean
    return combined to combined.length
}

/**
 * Thin bridge to the overlay [MurmurOverlayAccessibilityService]: only the enabled state and a
 * single "insert [text] into the focused field" call. The service exposes no general-purpose API.
 */
object OverlayBridge {
    const val ACTION_STATE_CHANGED = "app.murmur.voice.overlay.STATE_CHANGED"
    private const val INSERT_POLL_MS = 40L
    private const val INSERT_WAIT_TIMEOUT_MS = 1200L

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

    fun activeWindowId(): Int = service?.activeWindowId() ?: -1

    fun insertText(context: Context, text: String): Boolean = service?.insertText(text) == true

    /**
     * Waits for focus to leave [avoidWindowId] (used after dismissing [BubbleTargetActivity]) and
     * then inserts [text] into the newly active editable field. Calls [onDone] on the main thread.
     */
    fun scheduleInsert(
        context: Context,
        text: String,
        avoidWindowId: Int,
        onDone: (Boolean) -> Unit,
    ) {
        val handler = Handler(Looper.getMainLooper())
        val deadline = SystemClock.uptimeMillis() + INSERT_WAIT_TIMEOUT_MS
        val attempt = object : Runnable {
            override fun run() {
                val active = service
                val currentWindow = active?.activeWindowId() ?: -1
                val windowReady = avoidWindowId < 0 ||
                    (active == null && SystemClock.uptimeMillis() >= deadline) ||
                    (currentWindow >= 0 && currentWindow != avoidWindowId)
                if (windowReady || SystemClock.uptimeMillis() >= deadline) {
                    val viaIme = ImeInputBridge.commitText(text)
                    val inserted = viaIme || (active?.insertText(text) == true)
                    onDone(inserted)
                } else {
                    handler.postDelayed(this, INSERT_POLL_MS)
                }
            }
        }
        handler.postDelayed(attempt, INSERT_POLL_MS)
    }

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

    fun activeWindowId(): Int = rootInActiveWindow?.windowId ?: -1

    /** Inserts [text] at the cursor in the currently focused editable field, if there is one. */
    fun insertText(text: String): Boolean {
        val clean = text.trim()
        if (clean.isEmpty()) return false
        val root = rootInActiveWindow ?: return false
        val focused = findFocusedEditable(root) ?: return false
        if (focused.isPassword) {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), clean))
            return focused.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        }
        val (newText, newCursor) = computeInsertedText(
            existing = focused.text?.toString().orEmpty(),
            isHint = focused.isShowingHintText,
            selStart = focused.textSelectionStart,
            selEnd = focused.textSelectionEnd,
            insertion = clean,
        )
        val arguments = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, newText)
        }
        if (focused.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, arguments)) {
            val cursorArgs = Bundle().apply {
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, newCursor)
                putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, newCursor)
            }
            focused.performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, cursorArgs)
            return true
        }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), clean))
        return focused.performAction(AccessibilityNodeInfo.ACTION_PASTE)
    }

    private fun findFocusedEditable(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.let { focused ->
            if (focused.isEditable) return focused
        }
        return findFocusedEditableDfs(root)
    }

    private fun findFocusedEditableDfs(node: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        if (node.isFocused && node.isEditable) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            findFocusedEditableDfs(child)?.let { return it }
        }
        return null
    }
}
