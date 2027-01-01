package com.tinyasr.sample.ime

/**
 * Lightweight on-device word suggestions + conservative typo correction for the voice keyboard.
 * Uses a compact built-in vocabulary plus a persistent user dictionary learned from typed words;
 * no network or large model files are involved.
 */
internal class SuggestionEngine(initialUserWords: Collection<String> = emptyList()) {
    private val userWords = LinkedHashSet<String>()

    init {
        for (w in initialUserWords) normalizeWord(w)?.let { remember(it) }
    }

    fun suggestions(prefix: String, persian: Boolean, limit: Int = 3): List<String> {
        val q = normalizeWord(prefix).orEmpty()
        val pool = ArrayList<String>()
        if (q.isEmpty()) {
            userWords.toList().asReversed().forEach {
                if (it.length >= 2 && hasPersianScript(it) == persian) pool.add(it)
            }
            val defaults = if (persian) PERSIAN_TOP else ENGLISH_TOP
            for (w in defaults) if (w !in pool) pool.add(w)
        } else {
            for (w in userWords.toList().asReversed()) {
                if (w.length > q.length && w.startsWith(q, ignoreCase = true) && w != prefix) pool.add(w)
            }
            val vocab = if (persian) PERSIAN_WORDS else ENGLISH_WORDS
            for (w in vocab) {
                if (w.length > q.length && w.startsWith(q, ignoreCase = true) && w !in pool && w != prefix) pool.add(w)
            }
        }
        return pool.take(limit.coerceAtLeast(0))
    }

    /** Learns a completed word into the user dictionary (bounded) and returns true if accepted. */
    fun learn(word: String, persian: Boolean): Boolean {
        val w = normalizeWord(word) ?: return false
        if (w.length < 3) return false
        if (w == word && word in userWords) return false
        remember(w)
        return true
    }

    fun autoCorrect(word: String, persian: Boolean): String? {
        val w = normalizeWord(word) ?: return null
        val fix = if (persian) PERSIAN_TYPOS[w] else ENGLISH_TYPOS[w]
        return fix?.takeIf { it != w && it.isNotBlank() }
    }

    fun exportUserWords(): Set<String> = userWords.toSet()

    private fun remember(word: String) {
        userWords.remove(word)
        userWords.add(word)
        while (userWords.size > MAX_USER_WORDS) {
            val oldest = userWords.firstOrNull() ?: break
            userWords.remove(oldest)
        }
    }

    companion object {
        private const val MAX_USER_WORDS = 400
        private val WORD_RE = Regex("^[\\p{L}\\p{M}'’\\u200C]+$")

        private fun hasPersianScript(word: String): Boolean = word.any { it.code in 0x0600..0x06FF }

        fun normalizeWord(raw: String): String? {
            if (raw.isBlank()) return null
            val trimmed = raw.trim()
            if (trimmed.length > 40) return null
            val normalized = trimmed
                .replace('ي', 'ی')
                .replace('ك', 'ک')
            if (!WORD_RE.matches(normalized)) return null
            // Persian/Arabic scripts keep their case; Latin words are lower-cased.
            return if (normalized.any { it.code in 0x0600..0x06FF }) normalized else normalized.lowercase()
        }

        val ENGLISH_WORDS: List<String> = listOf(
            "the", "and", "you", "that", "have", "for", "not", "with", "this", "but", "from", "they",
            "will", "would", "there", "their", "what", "about", "which", "when", "make", "like", "time",
            "just", "know", "take", "people", "into", "year", "your", "good", "some", "could", "them",
            "other", "than", "then", "now", "look", "only", "come", "over", "think", "also", "back",
            "after", "use", "two", "how", "work", "first", "well", "way", "even", "new", "want",
            "because", "any", "these", "give", "day", "most", "hello", "thanks", "please", "message",
            "today", "tomorrow", "yes", "okay", "great", "sorry", "help", "home", "phone", "name", "text",
            "voice", "speak", "meeting", "morning", "evening", "friend", "family", "project", "question",
            "answer", "language", "keyboard", "computer", "welcome", "beautiful", "important", "different",
            "possible", "remember", "understand", "tomorrow", "together", "something", "anything", "nothing",
        ).distinct()

        val PERSIAN_WORDS: List<String> = listOf(
            "سلام", "ممنون", "لطفا", "بله", "خوب", "خیلی", "امروز", "فردا", "چطور", "هستی", "هستید",
            "خبر", "پیام", "متن", "صدا", "زبان", "خانه", "کار", "وقت", "دقیقه", "ساعت", "فارسی",
            "انگلیسی", "دوست", "خانواده", "پروژه", "سوال", "جواب", "کامپیوتر", "کیبورد", "خوش",
            "آمدید", "زیبا", "مهم", "مختلف", "ممکن", "یادم", "می‌آید", "می‌فهمم", "فردا", "امشب",
            "صبح", "بعدازظهر", "شب", "خداحافظ", "ببخشید", "حتما", "چشم", "درست", "اشتباه", "لطفاً",
            "تشکر", "می‌کنم", "دارم", "داریم", "می‌روم", "می‌آیم", "ببینم", "بگویم", "بنویس", "بخوان",
            "تلفن", "شماره", "نشانی", "جلسه", "قرار", "سفر", "غذا", "آب", "کتاب", "مدرسه", "دانشگاه",
            "استاد", "دانشجو", "شهر", "کشور", "ایران", "تهران", "امروز", "دیروز", "هفته", "ماه", "سال",
        ).distinct()

        val ENGLISH_TOP: List<String> = listOf("the", "and", "you", "that", "hello", "thanks", "please")
        val PERSIAN_TOP: List<String> = listOf("سلام", "ممنون", "لطفا", "امروز", "چطور", "خوب")

        val ENGLISH_TYPOS: Map<String, String> = mapOf(
            "teh" to "the", "adn" to "and", "yu" to "you", "yuo" to "you", "waht" to "what",
            "thier" to "their", "recieve" to "receive", "seperate" to "separate", "definately" to "definitely",
            "alot" to "a lot", "dont" to "don't", "cant" to "can't", "im" to "I'm", "ive" to "I've",
            "helo" to "hello", "thnaks" to "thanks", "plase" to "please", "tomo" to "tomorrow",
            "beacuse" to "because", "woudl" to "would", "shoud" to "should", "taht" to "that",
            "hte" to "the", "wnat" to "want", "goign" to "going", "doign" to "doing", "turly" to "truly",
        )

        val PERSIAN_TYPOS: Map<String, String> = mapOf(
            "ممنونن" to "ممنون", "لطفاا" to "لطفا", "سلاام" to "سلام", "تشکرر" to "تشکر",
            "خوبب" to "خوب", "ببخشیدد" to "ببخشید", "چطوریی" to "چطوری", "امرووز" to "امروز",
        )
    }
}
