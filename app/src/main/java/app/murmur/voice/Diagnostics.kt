package app.murmur.voice

import android.os.Build
import android.util.Log
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Privacy-preserving diagnostics for Murmur.
 *
 * A small, dependency-free stand-in for crash-reporting and analytics SDKs: nothing here
 * touches the network, the disk, or a third party. Entries live only in a bounded in-memory
 * ring buffer for the lifetime of the process and leave the device only when the user taps
 * "Copy diagnostics" in the About tab and chooses to share the result.
 *
 * Privacy contract: [log] and [event] must never receive dictated or transcribed text,
 * audio, or other user content. Log only technical facts and state transitions, such as
 * `"mic permission denied"` or `"model file missing: en"`. [snapshot] contains nothing
 * beyond build/device metadata and whatever callers passed in.
 */
object Diagnostics {

    /** Maximum number of entries kept in memory. Oldest entries are dropped first. */
    const val MAX_ENTRIES: Int = 250

    private const val DEFAULT_TAG = "Murmur"
    private const val EVENT_TAG = "MurmurDiag"
    private const val MAX_TAG_CHARS = 48
    private const val MAX_MESSAGE_CHARS = 600
    private const val MAX_ERROR_MESSAGE_CHARS = 300
    private const val MAX_ERROR_FRAMES = 4

    private val lock = Any()
    private val entries = ArrayDeque<String>()

    private val stampFormat: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private val headerFormat: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss z", Locale.US)

    /**
     * Records one diagnostic entry.
     *
     * Mirrors to logcat with [Log.e] when [error] is non-null and [Log.d] otherwise, then
     * appends a timestamped line to the ring buffer. When [error] is present the entry also
     * carries its class, message, and up to four stack frames. Safe to call from any thread
     * and never throws: diagnostics must not be able to break the feature they diagnose.
     */
    fun log(tag: String, message: String, error: Throwable? = null) {
        val safeTag = try {
            clean(tag, MAX_TAG_CHARS).ifBlank { DEFAULT_TAG }
        } catch (_: Throwable) {
            DEFAULT_TAG
        }
        val safeMessage = try {
            clean(message, MAX_MESSAGE_CHARS)
        } catch (_: Throwable) {
            ""
        }
        try {
            if (error != null) Log.e(safeTag, safeMessage, error) else Log.d(safeTag, safeMessage)
        } catch (_: Throwable) {
            // android.util.Log is a stub on the plain JVM; the in-memory buffer still records.
        }
        val entry = try {
            buildEntry(safeTag, safeMessage, error)
        } catch (_: Throwable) {
            "${timestamp(System.currentTimeMillis())} ${level(error)}/$safeTag: $safeMessage"
        }
        try {
            synchronized(lock) {
                while (entries.size >= MAX_ENTRIES) entries.removeFirst()
                entries.addLast(entry)
            }
        } catch (_: Throwable) {
            // Never let diagnostics break the caller.
        }
    }

    /**
     * Records a state transition, such as `"app opened"` or `"ime shown"`.
     * Convenience wrapper around [log] using the shared "MurmurDiag" tag.
     */
    fun event(message: String) {
        log(EVENT_TAG, message)
    }

    /**
     * Returns a plain-text dump for the user to copy and share when something goes wrong:
     * app version, device and Android metadata, then the buffered entries oldest to newest.
     * Contains no transcript, audio, or voice data.
     */
    fun snapshot(): String {
        return try {
            val now = System.currentTimeMillis()
            val buffered = try {
                synchronized(lock) { entries.toList() }
            } catch (_: Throwable) {
                emptyList()
            }
            buildString {
                appendLine("Murmur Keyboard diagnostics")
                appendLine("Generated: ${format(headerFormat, now)}")
                appendLine("App: ${appVersion()}")
                appendLine("Package: ${packageName()}")
                appendLine("Build type: ${buildType()}")
                appendLine("Device: ${deviceName()}")
                appendLine("Android: ${androidVersion()}")
                appendLine("ABIs: ${supportedAbis()}")
                appendLine("Entries: ${buffered.size} of $MAX_ENTRIES (oldest first)")
                appendLine("----")
                if (buffered.isEmpty()) {
                    appendLine("(no entries yet)")
                } else {
                    buffered.forEach { appendLine(it) }
                }
            }.trimEnd()
        } catch (_: Throwable) {
            "Murmur Keyboard diagnostics\n(unavailable)"
        }
    }

    /** Empties the ring buffer. Logcat output that was already written is unaffected. */
    fun clear() {
        try {
            synchronized(lock) { entries.clear() }
        } catch (_: Throwable) {
            // Never throw.
        }
    }

    private fun buildEntry(tag: String, message: String, error: Throwable?): String = buildString {
        append(timestamp(System.currentTimeMillis()))
        append(' ')
        append(level(error))
        append('/')
        append(tag)
        append(": ")
        append(message)
        if (error != null) {
            append('\n')
            append("        ")
            append(describeError(error))
        }
    }

    private fun level(error: Throwable?): Char = if (error != null) 'E' else 'D'

    private fun describeError(error: Throwable): String = try {
        buildString {
            append(error.javaClass.name)
            val detail = clean(error.message, MAX_ERROR_MESSAGE_CHARS)
            if (detail.isNotEmpty()) append(": ").append(detail)
            val frames = error.stackTrace ?: emptyArray()
            if (frames.isNotEmpty()) {
                frames.take(MAX_ERROR_FRAMES).forEach { frame ->
                    append("\n        at ").append(frame.className).append('.').append(frame.methodName)
                    val file = frame.fileName
                    if (!file.isNullOrBlank()) {
                        append('(').append(file)
                        if (frame.lineNumber > 0) append(':').append(frame.lineNumber)
                        append(')')
                    }
                }
                val hidden = frames.size - MAX_ERROR_FRAMES
                if (hidden > 0) append("\n        … ").append(hidden).append(" more frames")
            }
        }
    } catch (_: Throwable) {
        error.javaClass.name
    }

    private fun appVersion(): String = try {
        "${BuildConfig.VERSION_NAME} (versionCode ${BuildConfig.VERSION_CODE})"
    } catch (_: Throwable) {
        "unknown"
    }

    private fun packageName(): String = try {
        BuildConfig.APPLICATION_ID.ifBlank { "unknown" }
    } catch (_: Throwable) {
        "unknown"
    }

    private fun buildType(): String = try {
        BuildConfig.BUILD_TYPE.ifBlank { "unknown" }
    } catch (_: Throwable) {
        "unknown"
    }

    private fun deviceName(): String = try {
        val manufacturer = Build.MANUFACTURER?.trim().orEmpty()
        val model = Build.MODEL?.trim().orEmpty()
        val name = when {
            manufacturer.isBlank() && model.isBlank() -> ""
            manufacturer.isBlank() -> model
            model.isBlank() -> manufacturer
            model.startsWith(manufacturer, ignoreCase = true) -> model
            else -> "$manufacturer $model"
        }
        clean(name, 120).ifBlank { "unknown" }
    } catch (_: Throwable) {
        "unknown"
    }

    private fun androidVersion(): String = try {
        val release = Build.VERSION.RELEASE?.trim().orEmpty()
        val api = Build.VERSION.SDK_INT
        if (release.isBlank()) "API $api" else "$release (API $api)"
    } catch (_: Throwable) {
        "unknown"
    }

    private fun supportedAbis(): String = try {
        Build.SUPPORTED_ABIS
            ?.filterNotNull()
            ?.filter { it.isNotBlank() }
            ?.joinToString(", ")
            .orEmpty()
            .ifBlank { "unknown" }
    } catch (_: Throwable) {
        "unknown"
    }

    private fun timestamp(now: Long): String = try {
        format(stampFormat, now)
    } catch (_: Throwable) {
        now.toString()
    }

    private fun format(formatter: DateTimeFormatter, now: Long): String =
        Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).format(formatter)

    /**
     * Flattens whitespace/control characters into single spaces and bounds the length, so one
     * oversized argument (or a multi-line exception message) cannot bloat the buffer or the
     * copied snapshot. Deliberately does not interpret or redact content beyond that.
     */
    private fun clean(value: String?, maxChars: Int): String {
        if (value.isNullOrEmpty()) return ""
        val limit = maxChars + 32
        val flat = buildString(minOf(value.length, limit)) {
            var lastWasSpace = false
            for (ch in value) {
                if (length >= limit) break
                val c = if (ch <= ' ') ' ' else ch
                if (c == ' ') {
                    if (!lastWasSpace) append(c)
                    lastWasSpace = true
                } else {
                    append(c)
                    lastWasSpace = false
                }
            }
        }.trim()
        return if (flat.length > maxChars) flat.take(maxChars).trimEnd() + "…" else flat
    }
}
