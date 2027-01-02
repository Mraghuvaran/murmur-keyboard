package app.murmur.voice.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ModelResolverTest {
    private fun lang(code: String, name: String = code) = ModelLanguage(code, name)
    private fun pack(id: String, vararg languages: ModelLanguage) =
        ModelPack(id = id, fileName = "$id.tzf.gz", bytes = 1, sha256 = "x", languages = languages.toList())

    private val enPack = pack("en", lang("en-US", "English"))
    private val enRuUk = pack("en-ru-uk", lang("en", "English"), lang("ru", "Russian"), lang("uk", "Ukrainian"))
    private val enEsItPt = pack("en-es-it-pt", lang("en", "English"), lang("es", "Spanish"), lang("it", "Italian"), lang("pt", "Portuguese"))
    private val all = listOf(enPack, enRuUk, enEsItPt)

    @Test
    fun englishPrefersTheNewDedicatedPackOverTheOlderMixedPack() {
        assertEquals(ResolvedModel("en", "en-US"), resolveModel("en", all, setOf("en", "en-ru-uk", "en-es-it-pt")))
        assertEquals(ResolvedModel("en", "en-US"), resolveModel("en-US", all, setOf("en", "en-ru-uk")))
    }

    @Test
    fun fallsBackToTheOlderEnglishWhenTheNewPackIsNotInstalled() {
        assertEquals(ResolvedModel("en-ru-uk", "en"), resolveModel("en", all, setOf("en-ru-uk")))
    }

    @Test
    fun russianAndUkrainianUseTheMixedPack() {
        assertEquals(ResolvedModel("en-ru-uk", "ru"), resolveModel("ru", all, setOf("en", "en-ru-uk")))
        assertEquals(ResolvedModel("en-ru-uk", "uk"), resolveModel("uk", all, setOf("en", "en-ru-uk")))
    }

    @Test
    fun exactNonEnglishCodeWinsOverBaseLanguageFallback() {
        assertEquals(ResolvedModel("en-es-it-pt", "es"), resolveModel("es", all, setOf("en", "en-es-it-pt")))
        assertEquals(ResolvedModel("en-es-it-pt", "it"), resolveModel("it-IT", all, setOf("en", "en-es-it-pt")))
    }

    @Test
    fun unknownLanguageAndUninstalledPacksReturnNull() {
        assertNull(resolveModel("ja", all, setOf("en", "en-ru-uk")))
        assertNull(resolveModel("en", all, emptySet()))
        assertNull(resolveModel("  ", all, setOf("en")))
    }
}
