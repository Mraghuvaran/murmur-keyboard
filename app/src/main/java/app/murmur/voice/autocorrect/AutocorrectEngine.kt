package app.murmur.voice.autocorrect

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln

/**
 * Port of the keyboard's word-fix rules from makes-sense/keyboard-36kb (Apache-2.0),
 * `student/predict.py` (`fix_lm`, `choose_fix`, `edit_kind`) and `packed_words.py`.
 *
 * When a word boundary is reached, an unlisted typed word is weighed against every
 * listed word one edit away that shares its first letter, using the 36 KB model as
 * a noisy channel; the replacement lands only when it holds at least 90% of the posterior.
 */
class AutocorrectEngine(modelBytes: ByteArray, wordsText: String) {
    private val lm = MakesSenseLm.parse(modelBytes)
    private val words: Set<String> = wordsText.split(Regex("\\s+")).filter { it.isNotEmpty() }.toHashSet()

    fun fix(context: String): String? {
        val trimmed = context.trimEnd(' ')
        val typed = trimmed.substringAfterLast(' ')
        val low = typed.lowercase()
        if (low.isEmpty() || low in words || !low.all { it in 'a'..'z' }) return null
        val candidates = oneEdit(low)
            .filter { it in words && it.length >= MIN_FIX_LETTERS && it[0] == low[0] }
            .sorted()
        if (candidates.isEmpty()) return null

        // The text before the typed word, as in Student.fix_candidates.
        val before = trimmed.substring(0, trimmed.length - typed.length)
        val maxWord = maxOf(low.length, candidates.maxOf { it.length })
        val room = CONTEXT - 2 - maxWord
        val ids = lm.encode(typedWindow(before, room))

        val scores = FloatArray(candidates.size + 1)
        val keepLogp = lm.logProb(ids, lm.encode("$low "))
        scores[0] = keepLogp + ln(1f - SLIP_RATE)
        for ((index, word) in candidates.withIndex()) {
            val logp = lm.logProb(ids, lm.encode("$word "))
            val kind = editKind(word, low)
            val odds = if (kind in LIKELY_SLIPS) 1f else FAR_ODDS
            scores[index + 1] = logp + ln(SLIP_RATE * odds / TOTAL_ODDS)
        }

        val top = scores.max()
        val shares = FloatArray(scores.size) { exp(scores[it] - top) }
        val sum = shares.sum()
        var best = 0
        for (i in shares.indices) if (shares[i] > shares[best]) best = i
        if (best == 0 || shares[best] / sum < FIX_AT) return null
        return recase(candidates[best - 1], typed)
    }

    private fun recase(word: String, like: String): String {
        if (like.length > 1 && like.all { it.isUpperCase() }) return word.uppercase()
        return if (like.firstOrNull()?.isUpperCase() == true) word.replaceFirstChar { it.uppercase() } else word
    }

    private fun oneEdit(word: String): Set<String> {
        val out = HashSet<String>()
        for (i in 0..word.length) {
            val a = word.substring(0, i)
            val b = word.substring(i)
            if (b.isNotEmpty()) out.add(a + b.substring(1))
            if (b.length > 1) out.add(a + b[1] + b[0] + b.substring(2))
            if (b.isNotEmpty()) {
                for (c in LETTERS_AND_APOSTROPHE) out.add(a + c + b.substring(1))
            }
            for (c in LETTERS_AND_APOSTROPHE) out.add(a + c + b)
        }
        out.remove(word)
        return out
    }

    /** The kind of slip (near-key, far-key, swapped, missing, doubled, extra-near, extra-far) turning [meant] into [typed]. */
    private fun editKind(meant: String, typed: String): String {
        var at = 0
        val limit = minOf(meant.length, typed.length)
        while (at < limit && meant[at] == typed[at]) at++
        if (at == limit && meant.length != typed.length) at = minOf(meant.length, typed.length)

        if (typed.length == meant.length && at < meant.length) {
            if (typed.substring(at + 1) == meant.substring(at + 1)) {
                return if (typed[at] in neighbours(meant[at])) NEAR_KEY else FAR_KEY
            }
            if (at + 2 <= typed.length &&
                typed.substring(at, at + 2) == meant.substring(at, at + 2).reversed() &&
                typed.substring(at + 2) == meant.substring(at + 2)
            ) return SWAPPED
        }
        if (typed.length == meant.length - 1 && typed.substring(at) == meant.substring(at + 1)) return MISSING
        if (typed.length == meant.length + 1 && typed.substring(at + 1) == meant.substring(at)) {
            val extra = typed[at]
            val beside = typed.substring(maxOf(at - 1, 0), at) + typed.substring(at + 1, minOf(at + 2, typed.length))
            if (at > 0 && extra == typed[at - 1]) return DOUBLED
            return if (beside.any { extra in neighbours(it) }) EXTRA_NEAR else EXTRA_FAR
        }
        return FAR_KEY
    }

    companion object {
        private const val CONTEXT = 64
        private const val MAX_WORD = 24
        private const val WINDOW_FULL = CONTEXT - 2 - MAX_WORD
        private const val WINDOW_KEPT = 23

        private const val SLIP_RATE = 0.01f
        private const val FAR_ODDS = 0.03f
        private const val FIX_AT = 0.9f
        private const val MIN_FIX_LETTERS = 2
        private const val BOS = "<s>"

        private const val NEAR_KEY = "near-key"
        private const val FAR_KEY = "far-key"
        private const val SWAPPED = "swapped"
        private const val MISSING = "missing"
        private const val DOUBLED = "doubled"
        private const val EXTRA_NEAR = "extra-near"
        private const val EXTRA_FAR = "extra-far"
        private val LIKELY_SLIPS = setOf(NEAR_KEY, SWAPPED, MISSING, DOUBLED, EXTRA_NEAR)
        private const val EDIT_KINDS_COUNT = 7
        private const val LIKELY_SLIPS_COUNT = 5
        private const val TOTAL_ODDS = LIKELY_SLIPS_COUNT + (EDIT_KINDS_COUNT - LIKELY_SLIPS_COUNT) * FAR_ODDS

        private const val LETTERS = "abcdefghijklmnopqrstuvwxyz"
        private val LETTERS_AND_APOSTROPHE: CharArray = (LETTERS + "'").toCharArray()

        // US QWERTY neighbours, matching makes_sense/layout.py.
        private val ROWS = listOf("qwertyuiop", "asdfghjkl", "zxcvbnm")
        private val ROW_SHIFT = floatArrayOf(0.0f, 0.25f, 0.75f)
        private val NEIGHBOURS: Map<Char, String> = run {
            val spots = HashMap<Char, Pair<Int, Float>>()
            ROWS.forEachIndexed { row, keys ->
                keys.forEachIndexed { column, key -> spots[key] = row to (column + ROW_SHIFT[row]) }
            }
            buildMap {
                for ((key, spot) in spots) {
                    val (row, x) = spot
                    val touching = buildString {
                        for ((other, otherSpot) in spots) {
                            if (other == key) continue
                            val (otherRow, otherX) = otherSpot
                            if (abs(otherRow - row) <= 1 && abs(otherX - x) <= 1.1f) append(other)
                        }
                    }
                    put(key, touching)
                }
            }
        }

        private fun neighbours(letter: Char): String = NEIGHBOURS[letter.lowercaseChar()] ?: ""

        private fun clean(text: String): String = text.replace("<", "").replace(">", "")

        private fun tail(text: String, room: Int): String {
            if (text.length <= room) return text
            val cut = text.takeLast(room)
            val nextSpace = cut.indexOf(' ')
            return cut.substring(nextSpace + 1)
        }

        private fun symbolCount(text: String): Int = text.replace(Regex(" +"), " ").length

        private fun window(text: String, room: Int): String {
            val cleaned = clean(text)
            return if (cleaned.length <= room - 1) BOS + cleaned else tail(cleaned, room)
        }

        /** `rows.typed_window`: what the keyboard reads of the line typed so far in [room] symbols. */
        private fun typedWindow(text: String, room: Int): String {
            val cleaned = clean(text)
            var start = 0
            var searchFrom = 0
            while (true) {
                val space = cleaned.indexOf(' ', searchFrom)
                if (space < 0) break
                val at = space + 1
                if ((if (start == 0) 1 else 0) + symbolCount(cleaned.substring(start, at)) > WINDOW_FULL) {
                    start = at - tail(cleaned.substring(0, at), WINDOW_KEPT).length
                }
                searchFrom = at
            }
            val held = if (start > 0) cleaned.substring(start) else BOS + cleaned
            val count = (if (start == 0) 1 else 0) + symbolCount(cleaned.substring(start))
            return if (count <= room) held else window(text, room)
        }

    }
}
