package app.murmur.voice.keyboard

/** Sentence-start detection shared by the IME service's auto-shift state. */
internal object AutoCaps {
    /**
     * [before] is a short tail of the text before the cursor. The next typed letter should start
     * capitalized in an empty field, or after `.`, `!`, `?` or a newline — including when the
     * punctuation is followed by spaces (for example `"Hello. "`).
     */
    fun isSentenceStart(before: String): Boolean {
        if (before.isEmpty()) return true
        val withoutTrailingSpaces = before.trimEnd(' ')
        if (withoutTrailingSpaces.isEmpty()) return before.any { it == '\n' }
        return withoutTrailingSpaces.last() in ".!?\n"
    }
}
