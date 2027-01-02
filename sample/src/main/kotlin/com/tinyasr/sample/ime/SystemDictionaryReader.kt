package com.tinyasr.sample.ime

import android.content.Context
import android.provider.UserDictionary

/**
 * Reads the system personal dictionary (shared by AOSP keyboards and synced Gboard personal words when
 * the user saved them there). Gboard's private learned-word statistics are app-private and intentionally
 * inaccessible to third-party IMEs; this provider is the supported system-wide dictionary API.
 */
internal object SystemDictionaryReader {
    fun read(context: Context, limit: Int = 400): List<String> = try {
        val out = LinkedHashSet<String>()
        context.contentResolver.query(
            UserDictionary.Words.CONTENT_URI,
            arrayOf(UserDictionary.Words.WORD, UserDictionary.Words.FREQUENCY),
            null,
            null,
            "${UserDictionary.Words.FREQUENCY} DESC",
        )?.use { cursor ->
            while (cursor.moveToNext() && out.size < limit) {
                val word = cursor.getString(0)
                if (!word.isNullOrBlank() && word.length <= 40) out += word
            }
        }
        out.toList()
    } catch (_: Throwable) {
        emptyList()
    }
}
