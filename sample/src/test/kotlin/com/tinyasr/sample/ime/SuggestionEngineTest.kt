package com.tinyasr.sample.ime

import org.junit.Assert.*
import org.junit.Test

class SuggestionEngineTest {
    @Test fun englishPrefixLearningAndLimit() {
        val e = SuggestionEngine()
        assertEquals(listOf("the", "that"), e.suggestions("th", persian = false, limit = 2))
        assertTrue(e.suggestions("", persian = false).isNotEmpty())
        assertTrue(e.suggestions("zzzz", persian = false).isEmpty())
        assertEquals(3, e.suggestions("t", persian = false, limit = 3).size)
        assertFalse(e.suggestions("T", persian = false).any { it == "T" })
        // Learned words are prioritized and deduplicated, case-normalized for Latin.
        assertTrue(e.learn("TinyASR", persian = false))
        assertTrue(e.learn("tinyasr", persian = false) == false)
        assertEquals("tinyasr", e.suggestions("ti", persian = false, limit = 1).first())
        assertTrue(e.learn("tea", persian = false))
        assertTrue(e.learn("team", persian = false))
        assertTrue(e.suggestions("te", persian = false, limit = 2).containsAll(listOf("team", "tea")))
        // Too-short / invalid inputs are ignored.
        assertFalse(e.learn("ab", persian = false))
        assertFalse(e.learn("two words", persian = false))
        assertFalse(e.learn("", persian = false))
        assertFalse(e.learn("123", persian = false))
        // Bounded user dictionary.
        fun letterWord(i: Int): String {
            val sb = StringBuilder("word")
            var n = i
            repeat(3) { sb.append(('a' + (n % 26))); n /= 26 }
            return sb.toString()
        }
        val bounded = SuggestionEngine((1..500).map { letterWord(it) })
        assertEquals(400, bounded.exportUserWords().size)
        assertTrue(bounded.exportUserWords().all { it.startsWith("word") })
    }

    @Test fun persianNormalizationAndAutoCorrect() {
        val e = SuggestionEngine(listOf("مي‌روم"))
        assertEquals("می‌روم", SuggestionEngine.normalizeWord("مي‌روم"))
        assertTrue(e.suggestions("می", persian = true).any { it == "می‌روم" })
        assertTrue(e.learn("سلام", persian = true))
        assertTrue(e.suggestions("س", persian = true).contains("سلام"))
        assertEquals("ممنون", e.autoCorrect("ممنونن", persian = true))
        assertEquals("سلام", e.autoCorrect("سلاام", persian = true))
        assertNull(e.autoCorrect("ممنون", persian = true))
        assertEquals("the", e.autoCorrect("teh", persian = false))
        assertEquals("the", e.autoCorrect("TEH", persian = false))
        assertEquals("hello", e.autoCorrect("helo", persian = false))
        assertNull(e.autoCorrect("hello", persian = false))
        assertNull(e.autoCorrect("two words", persian = false))
        assertTrue(e.suggestions("", persian = true).isNotEmpty())
        assertTrue(SuggestionEngine.normalizeWord("a".repeat(41)) == null)
    }

    @Test fun contextBigramsImportedDictionaryAndPersianNextWord() {
        val e = SuggestionEngine(importedWords = listOf("Nazanin", "نازیلا", "x"))
        assertTrue(e.suggestions("", persian = false, previousWord = "hello").first() == "how")
        assertTrue(e.suggestions("", persian = false, previousWord = "thanks").contains("for"))
        assertTrue(e.suggestions("", persian = false, previousWord = "please").contains("check"))
        assertTrue(e.suggestions("na", persian = false).contains("nazanin"))
        // Persian next-word prediction and imported system dictionary words.
        val fa = e.suggestions("", persian = true, previousWord = "سلام")
        assertTrue(fa.first() == "چطوری")
        assertTrue(fa.contains("خوبی"))
        val prev = e.suggestions("س", persian = true, limit = 3)
        assertTrue(prev.isNotEmpty())
        assertTrue(fa.all { it.any { ch -> ch.code in 0x0600..0x06FF } })
        val p = SuggestionEngine(importedWords = listOf("نازیلا"))
        assertTrue(p.suggestions("نا", persian = true).contains("نازیلا"))
        // Imported words are not re-exported as user-learned words.
        assertTrue(p.exportUserWords().isEmpty())
        assertTrue(e.suggestions("", persian = false).none { it == "x" })
        assertTrue(SuggestionEngine.ENGLISH_WORDS.size > 400)
        assertTrue(SuggestionEngine.PERSIAN_WORDS.size > 300)
    }
}
