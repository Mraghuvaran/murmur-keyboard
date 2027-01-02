package app.murmur.voice.overlay

import org.junit.Assert.assertEquals
import org.junit.Test

class OverlayInsertTest {
    @Test
    fun insertsIntoEmptyFieldOrHintText() {
        assertEquals("Hello." to 6, computeInsertedText("", isHint = false, selStart = 0, selEnd = 0, insertion = "  Hello.  "))
        assertEquals("Hello." to 6, computeInsertedText("Type a message", isHint = true, selStart = 0, selEnd = 0, insertion = "Hello."))
    }

    @Test
    fun appendsWithSpaceWhenCursorIsAtEnd() {
        assertEquals("Hello world" to 11, computeInsertedText("Hello", isHint = false, selStart = 5, selEnd = 5, insertion = "world"))
        assertEquals("Hello world" to 11, computeInsertedText("Hello ", isHint = false, selStart = 6, selEnd = 6, insertion = "world"))
    }

    @Test
    fun insertsInMiddleWithSurroundingSpacesAndPlacesCursorAfterInsert() {
        assertEquals("Hello brave world" to 11, computeInsertedText("Hello world", isHint = false, selStart = 5, selEnd = 5, insertion = "brave"))
        assertEquals("Hello brave world" to 11, computeInsertedText("Hello  world", isHint = false, selStart = 6, selEnd = 6, insertion = "brave"))
    }

    @Test
    fun replacesSelectedRange() {
        assertEquals("Hello Kotlin!" to 12, computeInsertedText("Hello world!", isHint = false, selStart = 6, selEnd = 11, insertion = "Kotlin"))
        assertEquals("Hello, world." to 13, computeInsertedText("Hello, world", isHint = false, selStart = 12, selEnd = 12, insertion = "."))
    }

    @Test
    fun appendsWhenSelectionIsUnavailable() {
        assertEquals("Hello world" to 11, computeInsertedText("Hello", isHint = false, selStart = -1, selEnd = -1, insertion = "world"))
        assertEquals("Hello world" to 11, computeInsertedText("Hello ", isHint = false, selStart = -1, selEnd = -1, insertion = "world"))
    }
}
