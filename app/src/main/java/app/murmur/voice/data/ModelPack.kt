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

/** The installed pack and the exact engine language code chosen for a requested language. */
data class ResolvedModel(val packId: String, val language: String)

/**
 * Chooses which installed pack and exact TinyASR language code should serve [language].
 *
 * English always prefers the dedicated v11 `en` pack (TZF8, en-US/en-CA/en-GB/en-AU, punctuation and
 * capitalization built in) whenever it is installed; the older `en-ru-uk` pack's English is only a
 * fallback. Other languages match an exact code first (case-insensitively), then a pack whose code
 * shares the base language (so `ru-RU` can fall back to `ru`).
 */
fun resolveModel(language: String, packs: List<ModelPack>, installed: Set<String>): ResolvedModel? {
    val requested = language.trim()
    if (requested.isEmpty()) return null
    val base = requested.substringBefore("-").lowercase()
    val installedPacks = packs.filter { it.id in installed }
    if (base == "en") {
        installedPacks.firstOrNull { it.id == "en" }?.let { pack ->
            val variant = pack.languages.firstOrNull { it.code.equals(requested, ignoreCase = true) }
                ?: pack.languages.firstOrNull { it.code.equals("en-US", ignoreCase = true) }
                ?: pack.languages.first()
            return ResolvedModel(pack.id, variant.code)
        }
    }
    installedPacks.firstOrNull { pack -> pack.languages.any { it.code.equals(requested, ignoreCase = true) } }
        ?.let { pack ->
            return ResolvedModel(pack.id, pack.languages.first { it.code.equals(requested, ignoreCase = true) }.code)
        }
    installedPacks.firstOrNull { pack -> pack.languages.any { it.code.substringBefore("-").equals(base, ignoreCase = true) } }
        ?.let { pack ->
            return ResolvedModel(pack.id, pack.languages.first { it.code.substringBefore("-").equals(base, ignoreCase = true) }.code)
        }
    return null
}
