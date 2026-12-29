package app.murmur.voice.asr

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.float
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

data class Word(val text: String, val start: Float, val end: Float, val join: Boolean = false)

data class TranscriptState(
    val committed: List<Word> = emptyList(),
    val partialOpen: List<Word> = emptyList(),
    val partialTail: List<Word> = emptyList(),
) {
    val visible: List<Word> get() = committed + partialOpen + partialTail
    val text: String get() = buildString {
        visible.forEachIndexed { index, word ->
            if (index > 0 && !word.join && word.text != "\n" && word.text != "\n\n") append(' ')
            append(word.text)
        }
    }
}

object TranscriptEvents {
    private val json = Json { ignoreUnknownKeys = true }

    fun apply(current: TranscriptState, payload: String): TranscriptState {
        var committed = current.committed
        var open = current.partialOpen
        var tail = current.partialTail
        for (event in json.parseToJsonElement(payload).jsonArray) {
            val obj = event.jsonObject
            when (obj.getValue("type").jsonPrimitive.content) {
                "commit" -> committed = committed + parseWords(obj["words"])
                "replace" -> {
                    committed = parseWords(obj["words"])
                    open = emptyList()
                    tail = emptyList()
                }
                "partial" -> {
                    open = parseWords(obj["open"])
                    tail = parseWords(obj["tail"])
                }
            }
        }
        return TranscriptState(committed, open, tail)
    }

    private fun parseWords(element: kotlinx.serialization.json.JsonElement?): List<Word> =
        element?.jsonArray?.map { word ->
            val obj = word.jsonObject
            Word(
                text = obj.getValue("text").jsonPrimitive.content,
                start = obj["start"]?.jsonPrimitive?.float ?: 0f,
                end = obj["end"]?.jsonPrimitive?.float ?: 0f,
                join = obj["join"]?.jsonPrimitive?.content == "true",
            )
        }.orEmpty()
}
