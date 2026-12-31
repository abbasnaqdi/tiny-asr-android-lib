package com.tinyasr.android

/**
 * Metadata for the optional on-device translation engine (TinyTranslate, Apache-2.0).
 * Models are modular `.ttpack` packs: `core` + source language + source encoder + target language
 * + target decoder. The library is engine-only; the host app downloads/verifies/stores packs.
 */
data class TranslateUpstreamInfo(
    val repository: String,
    val revision: String,
    val downloadBase: String,
    val license: String,
    val modelsJsonSha256: String,
)

data class TranslateLanguageInfo(
    val code: String,
    val aliases: List<String>,
    val bcp47: String,
    val displayName: String,
    val nativeName: String,
) {
    val language: Language get() = Language.of(code)

    fun matches(code: String): Boolean {
        val norm = normalizeTranslateCode(code)
        if (norm.isEmpty()) return false
        return normalizeTranslateCode(this.code) == norm ||
            aliases.any { normalizeTranslateCode(it) == norm } ||
            normalizeTranslateCode(bcp47) == norm
    }
}

internal fun normalizeTranslateCode(code: String): String =
    code.trim().lowercase().replace('_', '-')

data class TranslatePair(
    val source: TranslateLanguageInfo,
    val target: TranslateLanguageInfo,
)

/** Parsed `tinytranslate-catalog.json` embedded in the library (static metadata, no I/O). */
class TinyTranslateCatalog(
    val upstream: TranslateUpstreamInfo,
    val core: AssetDescriptor,
    val languages: List<TranslateLanguageInfo>,
    val assets: Map<String, AssetDescriptor>,
) {
    private val byCode: Map<String, TranslateLanguageInfo> = buildMap {
        for (l in languages) {
            put(normalizeTranslateCode(l.code), l)
            for (a in l.aliases) putIfAbsent(normalizeTranslateCode(a), l)
            putIfAbsent(normalizeTranslateCode(l.bcp47), l)
        }
    }

    fun language(code: String): TranslateLanguageInfo? = byCode[normalizeTranslateCode(code)]

    fun resolve(language: Language): TranslateLanguageInfo? = language(language.code)

    fun asset(id: String): AssetDescriptor? = assets[id] ?: assets["tt_$id"]

    /** Unique assets required to translate [source] -> [target], in download order. */
    fun assetsFor(source: TranslateLanguageInfo, target: TranslateLanguageInfo): List<AssetDescriptor> = buildList {
        fun add(id: String) {
            val a = assets[id] ?: throw IllegalArgumentException("translate catalog missing asset: $id")
            if (none { it.id == a.id }) add(a)
        }
        add(core.id)
        add("tt_" + source.code)
        add("tt_" + source.code + "_in")
        add("tt_" + target.code)
        add("tt_" + target.code + "_out")
    }

    /** Resolves a directed language pair; null when either side is unsupported or both are equal. */
    fun resolvePair(source: Language, target: Language): TranslatePair? {
        val s = resolve(source) ?: return null
        val t = resolve(target) ?: return null
        if (s.code == t.code) return null
        return TranslatePair(s, t)
    }
}

/** Local uncompressed `.ttpack` files needed by one directed translation pair. */
data class TranslateFiles(
    val core: java.io.File,
    val source: java.io.File,
    val sourceInput: java.io.File,
    val target: java.io.File,
    val targetOutput: java.io.File,
)

/**
 * Application-supplied source of local TinyTranslate packs. Implementations own downloading,
 * integrity checks, storage and bundled assets; the library only loads local files.
 */
interface TranslateModelSource {
    suspend fun resolve(source: Language, target: Language): TranslateFiles?
}

/** Per-request translation options. [beamWidth] 4 is the default high-accuracy beam. */
data class TranslateOptions(
    /** 0 = default (4), 1 = greedy fastest, 2..8 = batched beam search. */
    val beamWidth: Int = 4,
    /** Preserve/mask supported HTML tags (`<b>`, `<a href>`, `<code>`, ...) for rich text hosts. */
    val isHtml: Boolean = false,
    /** Decoder control bits: gender/formality/plural/variant (0 = automatic/default). */
    val ctrlMask: Int = 0,
    /** Length penalty exponent, default 0.6. */
    val lengthPenalty: Float = 0.6f,
    /** Maximum output tokens per chunk; 0 = automatic. */
    val maxTokensPerChunk: Int = 0,
)

data class TranslateConfig(
    val sourceLanguage: Language = Language.ENGLISH,
    val targetLanguage: Language = Language.PERSIAN,
    val modelSource: TranslateModelSource? = null,
    val models: TranslateFiles? = null,
    val threads: Threading = Threading.Auto,
)

internal fun validateTranslateOptions(options: TranslateOptions) {
    if (options.beamWidth < 0 || options.beamWidth > 8) {
        throw TinyAsrException.InvalidInput("beamWidth must be in 0..8 (0 = default 4)")
    }
    if (options.ctrlMask < 0 || options.ctrlMask > 0x3ff) {
        throw TinyAsrException.InvalidInput("ctrlMask must be in 0..1023")
    }
    if (!options.lengthPenalty.isFinite() || options.lengthPenalty <= 0f) {
        throw TinyAsrException.InvalidInput("lengthPenalty must be finite and > 0")
    }
    if (options.maxTokensPerChunk < 0 || options.maxTokensPerChunk > 4096) {
        throw TinyAsrException.InvalidInput("maxTokensPerChunk must be in 0..4096")
    }
}

internal fun validateTranslateConfig(config: TranslateConfig, catalog: TinyTranslateCatalog) {
    val s = catalog.resolve(config.sourceLanguage)
        ?: throw TinyAsrException.UnsupportedLanguage(config.sourceLanguage.code)
    val t = catalog.resolve(config.targetLanguage)
        ?: throw TinyAsrException.UnsupportedLanguage(config.targetLanguage.code)
    if (s.code == t.code) throw TinyAsrException.InvalidInput("sourceLanguage and targetLanguage must differ")
    val threads = config.threads
    if (threads is Threading.Fixed && threads.threads < 1) {
        throw TinyAsrException.InvalidInput("threads must be >= 1")
    }
    if (config.modelSource == null && config.models == null) {
        throw TinyAsrException.InvalidInput("Provide TranslateConfig.modelSource or TranslateConfig.models")
    }
}
