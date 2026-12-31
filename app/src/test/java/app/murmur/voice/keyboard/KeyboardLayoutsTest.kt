package app.murmur.voice.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyboardLayoutsTest {
    @Test
    fun englishHasExpectedRowsAndVoiceKey() {
        val rows = KeyboardLayouts.rows(KeyboardMode.LETTERS, "en", true)
        assertEquals(5, rows.size)
        assertEquals(10, rows[0].size)
        assertEquals("1", rows[0].first().output)
        assertEquals("0", rows[0].last().output)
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
        assertTrue(rows.last().any { it.action == Key.Action.SPACE })
        assertTrue(rows.any { row -> row.any { it.action == Key.Action.BACKSPACE } })
        assertTrue(rows.any { row -> row.any { it.label == "#+=" } })
        assertTrue(rows.last().any { it.label == "ABC" })
    }

    @Test
    fun secondarySymbolsToggleBackToPrimary() {
        val rows = KeyboardLayouts.rows(KeyboardMode.SYMBOLS_2, "en", false)
        assertTrue(rows.any { row -> row.any { it.label == "123" } })
        assertTrue(rows.last().any { it.action == Key.Action.SPACE })
    }

    @Test
    fun latinLettersOfferLongPressAlternates() {
        assertEquals(listOf("3", "é", "è", "ë"), KeyboardLayouts.alternates("e"))
        assertEquals(listOf("?"), KeyboardLayouts.alternates("m"))
        assertTrue(KeyboardLayouts.alternates("space").isEmpty())
        assertTrue(KeyboardLayouts.alternates("😀").isEmpty())
    }
}
