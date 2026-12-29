package app.murmur.voice

import android.app.Application
import app.murmur.voice.data.KeyboardSettings
import app.murmur.voice.asr.ModelRepository

class MurmurApp : Application() {
    val container by lazy { AppContainer(this) }
}

class AppContainer(app: Application) {
    val settingsKeyboard = KeyboardSettings(app)
    val models = ModelRepository(app)
}
