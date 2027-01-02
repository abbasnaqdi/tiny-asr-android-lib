package com.tinyasr.sample.ime

/**
 * Lightweight on-device word suggestions + conservative typo correction for the voice keyboard.
 * Uses a compact built-in vocabulary plus a persistent user dictionary learned from typed words;
 * no network or large model files are involved.
 */
internal class SuggestionEngine(
    initialUserWords: Collection<String> = emptyList(),
    importedWords: Collection<String> = emptyList(),
) {
    private val userWords = LinkedHashSet<String>()
    private val imported = LinkedHashSet<String>()

    init {
        for (w in importedWords) normalizeWord(w)?.let { w2 ->
            if (w2.length >= 2) {
                imported.remove(w2)
                imported.add(w2)
            }
        }
        for (w in initialUserWords) normalizeWord(w)?.let { remember(it) }
    }

    fun suggestions(prefix: String, persian: Boolean, limit: Int = 3, previousWord: String? = null): List<String> {
        val q = normalizeWord(prefix).orEmpty()
        val pool = ArrayList<String>()
        val prev = previousWord?.let { normalizeWord(it) }
        if (q.isEmpty()) {
            // Context-aware next-word prediction first (Gboard-style bigram hints).
            if (prev != null && hasPersianScript(prev) == persian) {
                val bigrams = if (persian) PERSIAN_BIGRAMS[prev] else ENGLISH_BIGRAMS[prev]
                bigrams?.forEach { w ->
                    if (w.length >= 1 && w != prev && w !in pool) pool.add(w)
                }
            }
            userWords.toList().asReversed().forEach {
                if (it.length >= 2 && hasPersianScript(it) == persian && it !in pool) pool.add(it)
            }
            imported.toList().asReversed().forEach {
                if (it.length >= 2 && hasPersianScript(it) == persian && it !in pool) pool.add(it)
            }
            val defaults = if (persian) PERSIAN_TOP else ENGLISH_TOP
            for (w in defaults) if (w !in pool) pool.add(w)
        } else {
            for (w in userWords.toList().asReversed()) {
                if (w.length > q.length && w.startsWith(q, ignoreCase = true) && w != prefix) pool.add(w)
            }
            for (w in imported.toList().asReversed()) {
                if (w.length > q.length && w.startsWith(q, ignoreCase = true) && w != prefix && w !in pool) pool.add(w)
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

        private val ENGLISH_WORDS_BASE: List<String> = listOf(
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

        private val PERSIAN_WORDS_BASE: List<String> = listOf(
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
        private val ENGLISH_EXTRA: List<String> = listOf(
            "able", "about", "above", "accept", "account", "across", "action", "actually", "add", "address",
            "again", "against", "age", "ago", "agree", "ahead", "air", "all", "almost", "alone", "along",
            "already", "also", "although", "always", "among", "amount", "another", "answer", "anyone", "app",
            "appointment", "area", "around", "arrive", "ask", "available", "away", "baby", "bad", "bag",
            "ball", "bank", "base", "beautiful", "became", "bed", "been", "before", "begin", "behind",
            "believe", "best", "better", "between", "big", "bill", "bit", "black", "blue", "board", "body",
            "book", "born", "both", "box", "boy", "break", "bring", "brother", "build", "business", "busy",
            "buy", "call", "came", "can", "car", "care", "carry", "case", "cat", "catch", "cause", "center",
            "certain", "change", "check", "child", "choose", "city", "class", "clean", "clear", "close",
            "coffee", "cold", "college", "color", "come", "company", "computer", "contact", "continue", "cool",
            "cost", "country", "course", "cut", "dad", "data", "date", "daughter", "days", "dead", "deal",
            "dear", "decide", "deep", "did", "die", "different", "difficult", "dinner", "direction", "doctor",
            "does", "dog", "done", "door", "down", "draw", "dream", "drink", "drive", "drop", "during", "each",
            "early", "easy", "eat", "education", "effect", "eight", "either", "else", "end", "enough", "enter",
            "especially", "evening", "ever", "every", "everyone", "everything", "example", "exercise", "expect",
            "explain", "face", "fact", "fall", "family", "far", "fast", "father", "feel", "few", "field",
            "fight", "figure", "fill", "find", "fine", "finish", "fire", "first", "fish", "five", "floor",
            "flower", "fly", "focus", "follow", "food", "foot", "forget", "form", "forward", "four", "free",
            "fresh", "friend", "front", "full", "fun", "future", "game", "garden", "get", "girl", "give",
            "glad", "glass", "go", "goal", "good", "great", "green", "group", "grow", "guess", "guy", "had",
            "half", "hand", "happen", "happy", "hard", "has", "hate", "head", "health", "hear", "heart", "heat",
            "heavy", "held", "hello", "help", "her", "here", "high", "him", "his", "history", "hit", "hold",
            "home", "hope", "horse", "hospital", "hot", "hour", "house", "how", "however", "huge", "human",
            "hundred", "hungry", "idea", "important", "include", "inside", "instead", "interest", "internet",
            "into", "issue", "job", "join", "just", "keep", "kept", "key", "kind", "kitchen", "knew", "know",
            "land", "language", "large", "last", "late", "later", "laugh", "lead", "learn", "leave", "left",
            "leg", "less", "let", "letter", "level", "life", "light", "like", "line", "list", "listen", "little",
            "live", "local", "long", "look", "lose", "lot", "love", "low", "lunch", "machine", "made", "mail",
            "main", "make", "man", "many", "map", "market", "match", "matter", "may", "maybe", "mean", "meet",
            "meeting", "member", "men", "message", "middle", "might", "mile", "mind", "minute", "miss", "moment",
            "money", "month", "more", "morning", "most", "mother", "move", "movie", "much", "music", "must",
            "name", "near", "need", "never", "new", "news", "next", "nice", "night", "nine", "none", "noon",
            "normal", "nothing", "notice", "number", "of", "off", "office", "often", "old", "once", "one",
            "online", "open", "order", "other", "our", "out", "over", "own", "page", "paper", "parent", "part",
            "party", "pay", "pen", "people", "perhaps", "person", "phone", "photo", "pick", "picture", "piece",
            "place", "plan", "play", "please", "point", "police", "possible", "power", "prefer", "prepare",
            "present", "pretty", "price", "problem", "program", "project", "pull", "purpose", "push", "put",
            "question", "quick", "quiet", "quite", "radio", "rain", "raise", "rather", "reach", "read", "ready",
            "real", "really", "reason", "receive", "red", "remember", "reply", "report", "rest", "result", "return",
            "right", "river", "road", "room", "round", "run", "safe", "said", "same", "save", "say", "school",
            "sea", "second", "see", "seem", "sell", "send", "sentence", "serious", "service", "set", "seven",
            "several", "she", "short", "should", "show", "side", "sign", "since", "sing", "sister", "sit", "six",
            "size", "sleep", "slow", "small", "smile", "so", "some", "someone", "son", "song", "soon", "sorry",
            "sound", "speak", "special", "spend", "stand", "start", "state", "stay", "still", "stop", "story",
            "street", "strong", "student", "study", "stuff", "such", "summer", "sun", "sure", "table", "take",
            "talk", "teach", "team", "tell", "ten", "test", "text", "thank", "thanks", "that", "the", "their",
            "them", "then", "there", "these", "they", "thing", "think", "third", "this", "those", "though",
            "three", "through", "time", "today", "together", "told", "tomorrow", "tonight", "too", "top",
            "town", "traffic", "train", "travel", "tree", "trip", "true", "try", "turn", "two", "under", "understand",
            "until", "up", "us", "use", "usually", "very", "video", "visit", "voice", "wait", "walk", "want",
            "warm", "was", "watch", "water", "way", "we", "wear", "weather", "week", "weekend", "welcome",
            "well", "went", "were", "what", "when", "where", "whether", "which", "while", "white", "who", "whole",
            "why", "wife", "will", "win", "wind", "window", "wish", "with", "without", "woman", "women", "wonder",
            "word", "work", "world", "worry", "would", "write", "wrong", "year", "yes", "yesterday", "yet", "you",
            "young", "your", "yourself",
        )

        private val PERSIAN_EXTRA: List<String> = listOf(
            "آب", "آسمان", "آسان", "آماده", "آموزش", "آهنگ", "آیا", "آرام", "آخر", "آخرین", "ابتدا", "ابزار",
            "اتاق", "اتفاق", "اتوبوس", "اجازه", "احتمالا", "احتیاج", "احوال", "اخبار", "اختیار", "ادامه", "اداره",
            "ارزان", "ارسال", "از", "است", "استفاده", "اسکای", "اسم", "اشتراک", "اصل", "اطلاع", "اعتماد", "اعلام",
            "اقدام", "الان", "البته", "امتحان", "امروزی", "امکان", "امنیت", "انجام", "اندازه", "انرژی", "انگشت",
            "او", "اول", "ایران", "ایده", "این", "اینجا", "اینترنت", "با", "بار", "باران", "بازی", "باز", "بازار",
            "بازکردن", "باعث", "بالا", "بالاخره", "بانک", "باید", "بچه", "بخوان", "بده", "بدون", "بر", "برنامه",
            "برگ", "برو", "بسیار", "بعد", "بعضی", "بگذار", "بگیر", "بگو", "بلند", "بله", "بلی", "بنویس", "به",
            "بهتر", "بهترین", "بهمن", "بود", "بودن", "بیرون", "بیشتر", "بین", "بیا", "پایین", "پدر", "پسر",
            "پست", "پس", "پنج", "پنجره", "پول", "پیدا", "پیر", "تا", "تاریخ", "تازه", "تبدیل", "تجربه", "تحت",
            "تحویل", "تخت", "تدریس", "تدوین", "ترجمه", "تست", "تشخیص", "تصمیم", "تغییر", "تفاوت", "تقریبا",
            "تلفن", "تماشا", "تمام", "تماس", "تمرین", "تنها", "تو", "توسط", "تومان", "تهران", "توجه", "تولید",
            "ثانیه", "ثبت", "جا", "جای", "جالب", "جامعه", "جان", "جایگزین", "جدید", "جدی", "جریان", "جز", "جشن",
            "جلسه", "جمله", "جنب", "جواب", "جوان", "جلو", "جستجو", "جلد", "جهت", "جهان", "چاپ", "چت", "چرا",
            "چطور", "چقدر", "چند", "چه", "چون", "چیز", "حال", "حالا", "حتما", "حتی", "حرکت", "حس", "حساب", "حاضر",
            "حفظ", "حق", "حقیقت", "حل", "حرف", "حمایت", "حواس", "حوصله", "خارج", "خاموش", "خانم", "خبر", "خدا",
            "خرید", "خریدم", "خروج", "خوبی", "خود", "خودت", "خوردن", "خوشحال", "خیلی", "داخل", "دادن", "دار",
            "دارم", "داشتن", "داغ", "داخل", "درباره", "درست", "دریافت", "دست", "دستگاه", "دقیق", "دقیقه", "دل",
            "دنبال", "دنیا", "ده", "دوباره", "دور", "دوست", "دوستت", "دیروز", "دیگر", "دیوار", "ذاکر", "راحت",
            "رابط", "راست", "راه", "راهنما", "ربط", "رنگ", "رو", "روز", "روزی", "روشن", "روند", "روی", "ریز",
            "زبان", "زحمت", "زمان", "زمین", "زندگی", "زیاد", "زیبایی", "ساخت", "ساده", "ساعت", "ساز", "سفر",
            "سلامت", "سوال", "سریع", "سرد", "سلام", "سنگ", "سوال", "سوی", "سپاس", "سیاه", "سیستم", "شامل",
            "شاید", "شب", "شخص", "شروع", "شهر", "شما", "شماره", "شنبه", "شکر", "شک", "شکل", "شکست", "شغل", "شروع",
            "صبح", "صبر", "صحبت", "صفحه", "صدا", "صدای", "صورت", "صبر", "ضروری", "ضعیف", "طبق", "طراحی", "طرف",
            "طول", "عبارت", "عکس", "عزیز", "عضو", "عقب", "علاوه", "علم", "عمل", "عمر", "عوض", "غذا", "غیر",
            "فرد", "فکر", "فعال", "فقط", "فهمیدم", "قابل", "قبل", "قبلی", "قدم", "قرار", "قسمت", "قصد", "قطار",
            "قلب", "قوی", "کامل", "کامپیوتر", "کتاب", "کدام", "کرد", "کردن", "کسب", "کسی", "کلمه", "کمک", "کنار",
            "کنترل", "کنم", "کنید", "کیف", "کیفیت", "کوتاه", "کوچک", "کودک", "که", "کجا", "کجا", "گفت", "گفتگو",
            "گروه", "گرفتن", "گرم", "گوش", "گوشی", "گیاه", "لاگ", "لازم", "لحظه", "لینک", "ماه", "ممنون", "من",
            "منظور", "موبایل", "موضوع", "موقت", "مهم", "میان", "میانبر", "میز", "می‌خواهم", "می‌توانم", "می‌دانم",
            "می‌شود", "می‌کنم", "می‌گیرم", "می‌بینم", "می‌شنوم", "می‌نویسم", "ناراحت", "نام", "نشان", "نظر", "نزدیک",
            "نشانی", "نشسته", "نتیجه", "نفس", "نقل", "نگاه", "نمی‌دانم", "نمی‌شود", "نه", "نوع", "نور", "نیاز",
            "نیست", "هفته", "هستی", "هستید", "هوا", "هواپیما", "هیچ", "هیچی", "و", "واقعا", "وقتی", "وقت", "ولی",
            "وی", "ویژه", "یا", "یاد", "یادم", "یعنی", "یک", "یکی", "یکشنبه",
        )

        val ENGLISH_WORDS: List<String> = (ENGLISH_WORDS_BASE + ENGLISH_EXTRA).distinct()
        val PERSIAN_WORDS: List<String> = (PERSIAN_WORDS_BASE + PERSIAN_EXTRA).distinct()

        val ENGLISH_BIGRAMS: Map<String, List<String>> = mapOf(
            "the" to listOf("best", "same", "first", "only", "next", "last", "most", "other", "end", "world"),
            "and" to listOf("the", "then", "I", "you", "we", "it", "they", "so", "also", "now"),
            "you" to listOf("are", "can", "have", "want", "need", "know", "will", "should", "were", "see"),
            "that" to listOf("is", "was", "the", "you", "it", "this", "would", "will", "can", "works"),
            "hello" to listOf("how", "there", "everyone", "friend", "again", "world"),
            "how" to listOf("are", "is", "much", "many", "do", "can", "about", "was"),
            "thank" to listOf("you", "god", "goodness"),
            "thanks" to listOf("for", "again", "so", "a"),
            "please" to listOf("let", "send", "check", "tell", "confirm", "help"),
            "good" to listOf("morning", "evening", "night", "luck", "idea", "job", "day", "to", "for"),
            "see" to listOf("you", "it", "that", "this", "what"),
            "i" to listOf("am", "have", "will", "can", "need", "want", "think", "know", "like", "was"),
            "we" to listOf("are", "have", "will", "can", "need", "should", "were", "want"),
            "they" to listOf("are", "have", "will", "were", "can", "want"),
            "it" to listOf("is", "was", "will", "can", "looks", "works", "seems"),
            "what" to listOf("is", "are", "do", "did", "happened", "about", "time"),
            "where" to listOf("is", "are", "can", "do", "did"),
            "when" to listOf("is", "are", "do", "did", "will", "can"),
            "can" to listOf("you", "i", "we", "it", "be", "help", "send"),
            "let" to listOf("me", "us", "it", "them", "know", "go"),
            "im" to listOf("sorry", "here", "ready", "going", "fine", "good"),
            "sorry" to listOf("for", "about", "i", "to", "but"),
            "goodbye" to listOf("see", "for", "take", "friend"),
        )

        val PERSIAN_BIGRAMS: Map<String, List<String>> = mapOf(
            "سلام" to listOf("چطوری", "خوبی", "صبح", "عزیز", "ممنون"),
            "ممنون" to listOf("از", "لطف", "خیلی", "که", "ممنونم"),
            "لطفا" to listOf("کمک", "صبر", "بگو", "بفرست", "ببین", "منتظر"),
            "چطوری" to listOf("خوبی", "هستی", "روزت", "می‌گذرد"),
            "خوبی" to listOf("ممنون", "مرسی", "تو", "چه"),
            "امروز" to listOf("چه", "هوا", "می‌روم", "خوب", "کار"),
            "فردا" to listOf("می‌بینمت", "صبح", "قرار", "چه", "می‌آیم"),
            "چه" to listOf("خبر", "خوب", "کار", "وقت", "طور"),
            "خبر" to listOf("داری", "تازه", "خوب", "بد", "مهم"),
            "وقت" to listOf("داری", "خوب", "کم", "دارم", "شما"),
            "چشم" to listOf("حتما", "ممنون", "باشه", "الان"),
            "باشه" to listOf("حتما", "ممنون", "باشه", "چشم", "بعدا"),
            "الان" to listOf("می‌آیم", "می‌روم", "وقت", "دارم", "می‌بینمت"),
            "صبح" to listOf("بخیر", "خوش", "زود", "فردا"),
            "شب" to listOf("بخیر", "خوش", "آرام", "فردا"),
            "خداحافظ" to listOf("فعلا", "می‌بینمت", "مواظب", "به"),
            "ببخشید" to listOf("که", "دیر", "مزاحم", "شدم"),
            "تشکر" to listOf("می‌کنم", "از", "لطف", "فراوان"),
            "می‌خواهم" to listOf("بگویم", "بروم", "ببینم", "بدانم", "کمک"),
            "می‌توانم" to listOf("کمک", "بگویم", "ببینم", "بروم"),
            "می‌دانم" to listOf("که", "چرا", "چه", "ممنون"),
            "نمی‌دانم" to listOf("چرا", "چه", "که", "هنوز"),
            "می‌روم" to listOf("خانه", "کار", "بیرون", "فردا", "الان"),
            "می‌آیم" to listOf("الان", "فردا", "خانه", "پیش", "دنبالت"),
            "خانه" to listOf("هستم", "می‌روم", "برویم", "ما"),
            "کار" to listOf("دارم", "خوب", "من", "تمام", "جدید"),
            "زبان" to listOf("فارسی", "انگلیسی", "خوب", "مشترک"),
            "فارسی" to listOf("صحبت", "می‌کنی", "خوب", "بلدم"),
            "انگلیسی" to listOf("صحبت", "می‌کنی", "یاد", "خوب"),
            "دوست" to listOf("دارم", "عزیز", "من", "خوب"),
            "خانواده" to listOf("من", "خوب", "عزیز", "دور"),
            "پروژه" to listOf("جدید", "خوب", "ما", "من"),
            "سوال" to listOf("دارم", "مهم", "دیگر", "شما"),
            "جواب" to listOf("درست", "خوب", "می‌دهم", "ندارم"),
            "پیام" to listOf("مهم", "جدید", "فرستادم", "شما"),
            "متن" to listOf("خوب", "جدید", "من", "طولانی"),
            "صدا" to listOf("خوب", "می‌آید", "شما", "واضح"),
            "وقت" to listOf("داری", "خوب", "کم", "شما"),
            "جلسه" to listOf("دارم", "بعد", "فردا", "جدید"),
            "سفر" to listOf("خوب", "خوش", "ما", "بعدی"),
        )


    }
}
