package com.tinyasr.android.internal

import com.tinyasr.android.TranscriptionWord

internal sealed interface NativeEvent {
    data class Commit(val words: List<TranscriptionWord>) : NativeEvent
    data class Replace(val words: List<TranscriptionWord>) : NativeEvent
    data class Partial(val open: List<TranscriptionWord>, val tail: List<TranscriptionWord>) : NativeEvent
    data class Eou(val atSeconds: Float, val probability: Float) : NativeEvent
}

internal object NativeEventParser {
    fun parseEvents(json: String): List<NativeEvent> {
        val arr = Json.parse(json).asArray()
        val out = ArrayList<NativeEvent>(arr.items.size)
        for (item in arr.items) {
            val o = item.asObject()
            when (val type = o.string("type")) {
                "commit" -> out.add(NativeEvent.Commit(words(o["words"])))
                "replace" -> out.add(NativeEvent.Replace(words(o["words"])))
                "partial" -> out.add(NativeEvent.Partial(words(o["open"]), words(o["tail"])))
                "eou" -> out.add(NativeEvent.Eou(o["at"].asFloat(), o["p"].asFloat()))
                else -> Unit // forward-compatible: ignore unknown event types
            }
        }
        return out
    }

    fun parseWords(json: String): List<TranscriptionWord> = words(Json.parse(json))

    private fun words(v: JsonValue): List<TranscriptionWord> = v.asArray().items.map { item ->
        val o = item.asObject()
        val join = o.opt("join")?.let { if (it is JsonNull) false else it.asBool() } ?: false
        TranscriptionWord(
            text = o.string("text"),
            startSeconds = o["start"].asFloat(),
            endSeconds = o["end"].asFloat(),
            join = join,
        )
    }
}
