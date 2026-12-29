package app.murmur.voice.asr

import org.junit.Assert.assertEquals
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
}
