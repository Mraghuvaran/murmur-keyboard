package app.murmur.voice.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardLayoutsTest {
    @Test
    fun englishHasExpectedRowsAndVoiceKey() {
        val rows = KeyboardLayouts.rows(KeyboardMode.LETTERS, "en", true)
        assertEquals(5, rows.size)
        assertEquals("q", rows[1].first().output)
        assertTrue(rows.last().any { it.action == Key.Action.VOICE })
    }

    @Test
    fun russianUsesCyrillicLayout() {
        val rows = KeyboardLayouts.rows(KeyboardMode.LETTERS, "ru", false)
        assertEquals("й", rows.first().first().output)
    }

    @Test
    fun symbolsRemainTypedKeys() {
        val rows = KeyboardLayouts.rows(KeyboardMode.SYMBOLS, "en", false)
        assertEquals("1", rows.first().first().output)
        assertTrue(rows.last().any { it.action == Key.Action.BACKSPACE })
    }
}
