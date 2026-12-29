package app.murmur.voice

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SetupUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun showsVoiceFirstSetup() {
        compose.onNodeWithText("Say it.", substring = true).assertExists()
        compose.onNodeWithText("Private by design").assertExists()
    }
}
