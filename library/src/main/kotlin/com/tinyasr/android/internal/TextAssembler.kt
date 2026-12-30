package com.tinyasr.android.internal

import com.tinyasr.android.TranscriptionWord

internal object TextAssembler {
    fun appendWord(text: String, word: TranscriptionWord): String {
        val w = word.text
        if (w == "\n" || w == "\n\n") return text + w
        val sb = StringBuilder(text)
        if (sb.isNotEmpty() && !word.join && !sb[sb.length - 1].isWhitespace()) sb.append(' ')
        sb.append(w)
        return sb.toString()
    }

    fun textOf(words: List<TranscriptionWord>): String {
        var text = ""
        for (w in words) text = appendWord(text, w)
        return text
    }
}
