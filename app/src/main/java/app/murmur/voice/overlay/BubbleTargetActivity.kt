package app.murmur.voice.overlay

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import app.murmur.voice.Diagnostics
import app.murmur.voice.R

/**
 * Sleek floating prompt card shown by the Murmur bubble in "ask" mode once a dictation finishes:
 * the transcript preview with **Insert text**, **Copy to clipboard**, or **Discard**.
 *
 * Uses a translucent activity so it can appear over any app, dismisses cleanly without animation
 * when **Insert text** is tapped so the underlying editable field regains focus before insertion,
 * and auto-closes after a short timeout if ignored.
 */
class BubbleTargetActivity : Activity() {
    private var text: String = ""
    private var previewView: TextView? = null
    private var timeout: Runnable? = null
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        text = intent.getStringExtra(EXTRA_TEXT).orEmpty().trim()
        if (text.isEmpty()) {
            finish()
            return
        }
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        val lime = Color.parseColor("#C8F57A")
        val ink = Color.parseColor("#0B100D")
        val surface = Color.parseColor("#FA121B17")
        val tonal = Color.parseColor("#223129")
        val border = Color.parseColor("#33473C")
        val paper = Color.parseColor("#F3F5EE")
        val mist = Color.parseColor("#9CA99F")
        val font = runCatching { resources.getFont(R.font.inter_medium) }.getOrNull() ?: Typeface.DEFAULT

        val root = FrameLayout(this).apply {
            setOnClickListener { finishNoAnim() }
        }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            background = GradientDrawable().apply {
                setColor(surface)
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), border)
            }
            setPadding(dp(18), dp(16), dp(18), dp(16))
            elevation = dp(16).toFloat()
        }

        val headerRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val accentDot = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(lime)
            }
        }
        headerRow.addView(accentDot, LinearLayout.LayoutParams(dp(7), dp(7)).apply {
            marginEnd = dp(8)
        })
        val title = TextView(this).apply {
            this.text = getString(R.string.bubble_ask_title)
            setTextColor(paper)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
            typeface = font
        }
        headerRow.addView(title, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        card.addView(headerRow)

        val preview = TextView(this).apply {
            setTextColor(lime)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14.5f)
            typeface = font
            setLineSpacing(0f, 1.18f)
            setPadding(0, dp(10), 0, dp(4))
        }
        previewView = preview
        updatePreviewText()
        card.addView(preview)

        val body = TextView(this).apply {
            this.text = getString(R.string.bubble_ask_body)
            setTextColor(mist)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            typeface = font
            setPadding(0, 0, 0, dp(14))
        }
        card.addView(body)

        val primary = pillButton(getString(R.string.bubble_ask_send), lime, ink, bold = true) {
            insertAndFinish()
        }
        card.addView(primary, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(46)))

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(
            pillButton(getString(R.string.bubble_ask_clipboard), tonal, paper, bold = false) { copyAndFinish() },
            LinearLayout.LayoutParams(0, dp(42), 1.3f).apply { setMargins(0, dp(8), dp(8), 0) },
        )
        row.addView(
            pillButton(getString(R.string.bubble_ask_cancel), Color.TRANSPARENT, mist, bold = false, strokeColor = border) {
                finishNoAnim()
            },
            LinearLayout.LayoutParams(0, dp(42), 0.9f).apply { setMargins(0, dp(8), 0, 0) },
        )
        card.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        val cardParams = FrameLayout.LayoutParams(
            FrameLayout.LayoutParams.MATCH_PARENT,
            FrameLayout.LayoutParams.WRAP_CONTENT,
            Gravity.BOTTOM,
        ).apply {
            setMargins(dp(12), dp(12), dp(12), dp(16))
        }
        root.addView(card, cardParams)
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val navBottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            cardParams.bottomMargin = dp(16) + navBottom
            card.layoutParams = cardParams
            insets
        }
        setContentView(root)

        window?.setBackgroundDrawableResource(android.R.color.transparent)
        window?.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT)
        window?.setGravity(Gravity.BOTTOM)
        window?.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window?.attributes = (window?.attributes ?: WindowManager.LayoutParams()).apply { dimAmount = 0.28f }

        resetTimeout()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val fresh = intent.getStringExtra(EXTRA_TEXT).orEmpty().trim()
        if (fresh.isEmpty()) {
            finishNoAnim()
            return
        }
        text = fresh
        updatePreviewText()
        resetTimeout()
    }

    private fun updatePreviewText() {
        val shown = if (text.length > 220) text.take(220).trimEnd() + "…" else text
        previewView?.text = "“$shown”"
    }

    private fun resetTimeout() {
        timeout?.let { handler.removeCallbacks(it) }
        val task = Runnable { finishNoAnim() }
        timeout = task
        handler.postDelayed(task, TIMEOUT_MS)
    }

    private fun pillButton(
        label: String,
        bg: Int,
        fg: Int,
        bold: Boolean,
        strokeColor: Int? = null,
        onClick: () -> Unit,
    ): TextView = TextView(this).apply {
        this.text = label
        setTextColor(fg)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
        typeface = runCatching { resources.getFont(R.font.inter_medium) }.getOrNull() ?: Typeface.DEFAULT
        gravity = Gravity.CENTER
        isClickable = true
        isFocusable = true
        background = GradientDrawable().apply {
            setColor(bg)
            cornerRadius = 24 * resources.displayMetrics.density
            if (strokeColor != null) setStroke((1 * resources.displayMetrics.density).toInt(), strokeColor)
        }
        setOnClickListener { onClick() }
    }

    private fun insertAndFinish() {
        val appContext = applicationContext
        val transcript = text
        val avoidWindowId = OverlayBridge.activeWindowId()
        OverlayBridge.scheduleInsert(appContext, transcript, avoidWindowId) { inserted ->
            if (inserted) {
                Diagnostics.event("bubble inserted chars=${transcript.length} (ask)")
                sendResult(appContext, RESULT_INSERTED)
            } else {
                copyToClipboard(appContext, transcript)
                Toast.makeText(appContext, appContext.getString(R.string.bubble_copied), Toast.LENGTH_LONG).show()
                Diagnostics.event("bubble copied chars=${transcript.length} (ask fallback)")
                sendResult(appContext, RESULT_COPIED)
            }
        }
        finishNoAnim()
    }

    private fun copyAndFinish() {
        val appContext = applicationContext
        copyToClipboard(appContext, text)
        Toast.makeText(appContext, appContext.getString(R.string.bubble_copied), Toast.LENGTH_LONG).show()
        sendResult(appContext, RESULT_COPIED)
        finishNoAnim()
    }

    private fun finishNoAnim() {
        finish()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        } else {
            @Suppress("DEPRECATION")
            overridePendingTransition(0, 0)
        }
    }

    private fun copyToClipboard(context: Context, value: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.app_name), value))
    }

    private fun sendResult(context: Context, result: String) {
        context.sendBroadcast(Intent(ACTION_RESULT).setPackage(context.packageName).putExtra(EXTRA_RESULT, result))
    }

    override fun onDestroy() {
        timeout?.let { handler.removeCallbacks(it) }
        timeout = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_TEXT = "text"
        const val EXTRA_RESULT = "result"
        const val ACTION_RESULT = "app.murmur.voice.overlay.TARGET_RESULT"
        const val RESULT_INSERTED = "inserted"
        const val RESULT_COPIED = "copied"
        private const val TIMEOUT_MS = 12_000L
    }
}
