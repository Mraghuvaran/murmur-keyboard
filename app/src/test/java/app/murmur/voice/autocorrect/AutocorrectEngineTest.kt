package app.murmur.voice.autocorrect

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Reference behaviour of makes-sense/keyboard-36kb's `fix_lm` rules with the shipped
 * 36 KB 8-bit weights; these expectations were cross-checked against a NumPy port of
 * the model and `student/predict.py`.
 */
class AutocorrectEngineTest {
    private val engine: AutocorrectEngine by lazy {
        val assets = listOf(File("src/main/assets/autocorrect"), File("app/src/main/assets/autocorrect"))
            .first { it.isDirectory }
        AutocorrectEngine(
            File(assets, "student.bin").readBytes(),
            File(assets, "words.txt").readText(),
        )
    }

    @Test
    fun fixesLikelyTyposAtWordEnd() {
        assertEquals("the", engine.fix("i think teh"))
        assertEquals("receive", engine.fix("i recieve"))
        assertEquals("work", engine.fix("wrok"))
        assertEquals("The", engine.fix("i think Teh"))
    }

    @Test
    fun leavesListedWordsAndUncertainCasesAlone() {
        assertNull(engine.fix("hello"))
        assertNull(engine.fix("i think this is fine"))
        assertNull(engine.fix("zzzzzz"))
        // The model is deliberately conservative when it has no context to learn from.
        assertNull(engine.fix("TEH"))
    }
}
