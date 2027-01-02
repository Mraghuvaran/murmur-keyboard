package app.murmur.voice.overlay

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import app.murmur.voice.Diagnostics
import app.murmur.voice.R

/**
 * Tiny heads-up prompt shown by the floating bubble in "ask" mode once a dictation finishes:
 * the transcript preview with **Insert text**, **Copy to clipboard**, or **Discard**.
 *
 * It is a translucent dialog-style activity so it can appear over any app (overlay windows cannot
 * show app dialogs) and it closes itself after a short timeout if ignored, leaving the text
 * untouched. Nothing is typed or copied until the user picks an action.
 */
class BubbleTargetActivity : Activity() {
    private var text: String = ""
    private var timeout: Runnable? = null
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window?.setBackgroundDrawableResource(android.R.color.transparent)
        window?.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT)
        window?.setGravity(Gravity.BOTTOM)
        window?.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window?.attributes = (window?.attributes ?: WindowManager.LayoutParams()).apply { dimAmount = 0.35f }

        text = intent.getStringExtra(EXTRA_TEXT).orEmpty().trim()
        if (text.isEmpty()) {
            finish()
            return
        }
        val density = resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        val lime = Color.parseColor("#C8F57A")
        val ink = Color.parseColor("#0B100D")
        val surface = Color.parseColor("#16211C")
        val paper = Color.parseColor("#F3F5EE")
        val mist = Color.parseColor("#9CA99F")

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(surface)
            setPadding(dp(20), dp(18), dp(20), dp(16))
            elevation = dp(12).toFloat()
        }
        val title = TextView(this).apply {
            this.text = getString(R.string.bubble_ask_title)
            setTextColor(paper)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        card.addView(title)

        val preview = TextView(this).apply {
            val raw: String = this@BubbleTargetActivity.text
            val shown = if (raw.length > 220) raw.take(220).trimEnd() + "…" else raw
            this.text = "“$shown”"
            setTextColor(lime)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setPadding(0, dp(8), 0, dp(4))
        }
        card.addView(preview)

        val body = TextView(this).apply {
            this.text = getString(R.string.bubble_ask_body)
            setTextColor(mist)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
            setPadding(0, 0, 0, dp(12))
        }
        card.addView(body)

        // Primary action: Insert text (the default "ask" choice)
        card.addView(button(getString(R.string.bubble_ask_send), lime, ink) { insertAndFinish() },
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        row.addView(button(getString(R.string.bubble_ask_clipboard), Color.parseColor("#233024"), lime) { copyAndFinish() }, rowLayoutParams(0, weight = 1f))
        row.addView(button(getString(R.string.bubble_ask_cancel), Color.TRANSPARENT, mist) { finish() }, rowLayoutParams(dp(10), weight = 1f))
        card.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        setContentView(card)

        timeout = Runnable { finish() }
        handler.postDelayed(timeout!!, TIMEOUT_MS)
    }

    private fun button(label: String, bg: Int, fg: Int, onClick: () -> Unit): Button =
        Button(this).apply {
            this.text = label
            setTextColor(fg)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            isAllCaps = false
            setBackgroundColor(bg)
            minHeight = (46 * resources.displayMetrics.density).toInt()
            setOnClickListener { onClick() }
        }

    private fun rowLayoutParams(leftMargin: Int, weight: Float): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, weight).apply {
            setMargins(leftMargin, (10 * resources.displayMetrics.density).toInt(), 0, 0)
        }

    private fun insertAndFinish() {
        val inserted = OverlayBridge.insertText(this, text)
        if (inserted) {
            Diagnostics.event("bubble inserted chars=${text.length} (ask)")
            sendResult(RESULT_INSERTED)
        } else {
            // No editable field is focused: fall back to the clipboard rather than losing the words.
            copyToClipboard()
            sendResult(RESULT_COPIED)
        }
        finish()
    }

    private fun copyAndFinish() {
        copyToClipboard()
        sendResult(RESULT_COPIED)
        finish()
    }

    private fun copyToClipboard() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), text))
    }

    private fun sendResult(result: String) {
        sendBroadcast(Intent(BubbleTargetActivity.ACTION_RESULT).setPackage(packageName).putExtra(EXTRA_RESULT, result))
    }

    override fun onDestroy() {
        timeout?.let { handler.removeCallbacks(it) }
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
