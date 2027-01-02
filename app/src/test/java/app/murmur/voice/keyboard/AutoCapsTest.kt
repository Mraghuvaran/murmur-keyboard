package app.murmur.voice.keyboard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoCapsTest {
    @Test
    fun emptyFieldStartsASentence() {
        assertTrue(AutoCaps.isSentenceStart(""))
    }

    @Test
    fun lettersNumbersAndCommasDoNotStartASentence() {
        assertFalse(AutoCaps.isSentenceStart("h"))
        assertFalse(AutoCaps.isSentenceStart("Hello"))
        assertFalse(AutoCaps.isSentenceStart("hello,"))
        assertFalse(AutoCaps.isSentenceStart("3.14"))
        assertFalse(AutoCaps.isSentenceStart("   "))
        assertFalse(AutoCaps.isSentenceStart("hi;"))
    }

    @Test
    fun sentencePunctuationAndNewlinesStartASentence() {
        assertTrue(AutoCaps.isSentenceStart("."))
        assertTrue(AutoCaps.isSentenceStart("hello."))
        assertTrue(AutoCaps.isSentenceStart("hello. "))
        assertTrue(AutoCaps.isSentenceStart(".   "))
        assertTrue(AutoCaps.isSentenceStart("?"))
        assertTrue(AutoCaps.isSentenceStart("!"))
        assertTrue(AutoCaps.isSentenceStart("hi! "))
        assertTrue(AutoCaps.isSentenceStart("hi? "))
        assertTrue(AutoCaps.isSentenceStart("\n"))
        assertTrue(AutoCaps.isSentenceStart("hello\n"))
        assertTrue(AutoCaps.isSentenceStart("hello\n "))
    }
}
