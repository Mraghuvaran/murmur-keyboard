package app.murmur.voice.data

import kotlinx.serialization.Serializable

@Serializable
data class ModelLanguage(val code: String, val name: String)

@Serializable
data class ModelPack(
    val id: String,
    val fileName: String,
    val bytes: Long,
    val sha256: String,
    val languages: List<ModelLanguage>,
) {
    val displayName: String get() = languages.joinToString(" · ") { it.name }
    val sizeLabel: String get() = "%.1f MB".format(bytes / 1_000_000.0)
}
