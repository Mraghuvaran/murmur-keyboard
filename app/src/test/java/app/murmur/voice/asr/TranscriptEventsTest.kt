package app.murmur.voice.asr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptEventsTest {
    @Test
    fun commitsAndReplacesPartialText() {
        val committed = TranscriptEvents.apply(
            TranscriptState(),
            """[{"type":"commit","words":[{"text":"Hello,","start":0.1,"end":0.5}]}]""",
        )
        assertEquals("Hello,", committed.text)

        val partial = TranscriptEvents.apply(
            committed,
            """[{"type":"partial","open":[{"text":"world","start":0.6,"end":0.9}],"tail":[]}]""",
        )
        assertEquals("Hello, world", partial.text)

        val replaced = TranscriptEvents.apply(
            partial,
            """[{"type":"replace","words":[{"text":"Hello,","start":0.1,"end":0.5},{"text":"world!","start":0.6,"end":0.9}]}]""",
        )
        assertEquals("Hello, world!", replaced.text)
    }

    @Test
    fun joinsCharactersWithoutSpaces() {
        val state = TranscriptEvents.apply(
            TranscriptState(),
            """[{"type":"commit","words":[{"text":"你","start":0,"end":0.2},{"text":"好","start":0.2,"end":0.4,"join":true}]}]""",
        )
        assertEquals("你好", state.text)
    }

    @Test
    fun endOfTurnEventsAreIgnored() {
        val state = TranscriptEvents.apply(
            TranscriptState(),
            """[{"type":"commit","words":[{"text":"Hello","start":0.1,"end":0.5}]}]""",
        )
        val after = TranscriptEvents.apply(state, """[{"type":"eou","at":3.1,"p":0.93}]""")
        assertEquals(state, after)
        assertEquals("Hello", after.text)
    }

    @Test
    fun unknownEventTypesAreIgnored() {
        val state = TranscriptEvents.apply(
            TranscriptState(),
            """[{"type":"commit","words":[{"text":"Hi","start":0,"end":1}]}]""",
        )
        assertEquals(state, TranscriptEvents.apply(state, """[{"type":"something-new","value":1}]"""))
    }

    @Test
    fun severalEventsInOnePayloadApplyInOrder() {
        val state = TranscriptEvents.apply(
            TranscriptState(),
            """[{"type":"commit","words":[{"text":"one","start":0,"end":1}]},{"type":"partial","open":[{"text":"two","start":1,"end":2}],"tail":[{"text":"…","start":2,"end":2}]},{"type":"eou","at":2,"p":0.9}]""",
        )
        assertEquals("one two …", state.text)
    }

    @Test
    fun replaceDropsThePreviousPartial() {
        val partial = TranscriptEvents.apply(
            TranscriptState(),
            """[{"type":"partial","open":[{"text":"draft","start":0,"end":1}],"tail":[{"text":"…","start":1,"end":1}]}]""",
        )
        assertEquals("draft …", partial.text)
        val replaced = TranscriptEvents.apply(
            partial,
            """[{"type":"replace","words":[{"text":"Final.","start":0,"end":1}]}]""",
        )
        assertEquals("Final.", replaced.text)
        assertTrue(replaced.partialOpen.isEmpty())
        assertTrue(replaced.partialTail.isEmpty())
    }

    @Test
    fun paragraphBreakWordsCarryJoinAndDoNotGainASpaceAfterTheNewline() {
        // Shape emitted by tinypar at finish: Word { text: "\n", join: true } followed by a word with join = true.
        val state = TranscriptEvents.apply(
            TranscriptState(),
            """[{"type":"commit","words":[{"text":"End.","start":0,"end":1}]},{"type":"commit","words":[{"text":"\n","start":1,"end":1,"join":true},{"text":"Next","start":1,"end":2,"join":true},{"text":"sentence","start":2,"end":3}]}]""",
        )
        assertEquals("End.\nNext sentence", state.text)
    }

    @Test
    fun paragraphBreakWordsFromReplaceAreKept() {
        val state = TranscriptEvents.apply(
            TranscriptState(),
            """[{"type":"replace","words":[{"text":"One.","start":0,"end":1},{"text":"\n\n","start":1,"end":1,"join":true},{"text":"Two.","start":1,"end":2,"join":true}]}]""",
        )
        assertEquals("One.\n\nTwo.", state.text)
    }

    @Test
    fun malformedJsonThrowsSoTheControllerCanFailTheDictation() {
        assertThrows(IllegalArgumentException::class.java) {
            TranscriptEvents.apply(TranscriptState(), "not json")
        }
        assertThrows(NoSuchElementException::class.java) {
            TranscriptEvents.apply(TranscriptState(), """[{"words":[]}]""")
        }
    }

    @Test
    fun missingWordsListIsTreatedAsEmpty() {
        val state = TranscriptEvents.apply(TranscriptState(), """[{"type":"commit"}]""")
        assertEquals("", state.text)
    }
}
