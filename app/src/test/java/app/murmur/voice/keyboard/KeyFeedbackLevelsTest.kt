package app.murmur.voice.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyFeedbackLevelsTest {
    @Test
    fun soundGainFollowsSliderAndClamps() {
        assertEquals(0f, KeyFeedbackLevels.soundGain(0), 0.0001f)
        assertEquals(0.4f, KeyFeedbackLevels.soundGain(40), 0.0001f)
        assertEquals(1f, KeyFeedbackLevels.soundGain(100), 0.0001f)
        assertEquals(0f, KeyFeedbackLevels.soundGain(-25), 0.0001f)
        assertEquals(1f, KeyFeedbackLevels.soundGain(250), 0.0001f)
    }

    @Test
    fun vibrationAmplitudeScalesAcrossTheSliderAndClamps() {
        assertEquals(20, KeyFeedbackLevels.vibrationAmplitude(0))
        assertEquals(137, KeyFeedbackLevels.vibrationAmplitude(50))
        assertEquals(161, KeyFeedbackLevels.vibrationAmplitude(60))
        assertEquals(255, KeyFeedbackLevels.vibrationAmplitude(100))
        assertEquals(20, KeyFeedbackLevels.vibrationAmplitude(-10))
        assertEquals(255, KeyFeedbackLevels.vibrationAmplitude(999))
        assertTrue(KeyFeedbackLevels.vibrationAmplitude(80) > KeyFeedbackLevels.vibrationAmplitude(20))
    }

    @Test
    fun vibrationDurationGrowsWithStrengthAndLongPress() {
        assertTrue(KeyFeedbackLevels.vibrationDurationMs(100) > KeyFeedbackLevels.vibrationDurationMs(10))
        assertTrue(KeyFeedbackLevels.vibrationDurationMs(50, longPress = true) > KeyFeedbackLevels.vibrationDurationMs(50))
        assertTrue(KeyFeedbackLevels.vibrationDurationMs(100) in 16..26)
        assertTrue(KeyFeedbackLevels.vibrationDurationMs(100, longPress = true) in 26..36)
    }
}
