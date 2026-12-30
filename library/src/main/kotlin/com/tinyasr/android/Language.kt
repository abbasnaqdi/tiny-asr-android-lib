package com.tinyasr.android

import com.tinyasr.android.internal.CatalogParser

/**
 * A language to recognize, or [AUTO] for spoken language identification.
 * Not an enum: every code of the catalog is reachable via [of], and future packs remain selectable.
 */
@JvmInline
value class Language private constructor(val code: String) {
    companion object {
        val AUTO = Language("auto")
        val ENGLISH = Language("en")
        val PERSIAN = Language("fa")
        val ARABIC = Language("ar")
        val CHINESE = Language("zh-Hans")
        val JAPANESE = Language("ja")
        val GERMAN = Language("de")
        val FRENCH = Language("fr")
        val HINDI = Language("hi")
        val RUSSIAN = Language("ru")
        val SPANISH = Language("es")
        val KOREAN = Language("ko")
        val TURKISH = Language("tr")
        val HEBREW = Language("he")
        val BENGALI = Language("bn")
        val URDU = Language("ur")

        operator fun invoke(code: String): Language = of(code)

        fun of(code: String): Language = Language(code.trim())

        /** All canonical catalog languages (94 entries, 73 base languages). */
        fun catalog(): List<LanguageInfo> = CatalogParser.loadEmbedded().languages
    }
}

/** True for [Language.AUTO] (spoken language identification). */
val Language.isAuto: Boolean get() = this == Language.AUTO
