package com.tinyasr.android

import com.tinyasr.android.internal.LanguageResolver

/** Writing rules of a language, from the model file (`units`). */
enum class WordUnits { WORD, CHAR, KHMER }

data class UpstreamInfo(
    val repository: String,
    val revision: String,
    val modelRepository: String,
    val modelRevision: String,
    val downloadBase: String,
    val license: String,
)

data class ModelPack(
    val id: String,
    val file: String,
    val downloadFile: String,
    val format: String,
    val architecture: String,
    val chunkMs: Int,
    val nLanguages: Int,
    val languages: List<String>,
    val gzipBytes: Long,
    val rawBytes: Long,
    val sha256Gz: String,
    val sha256Raw: String,
    val vadOn: Float,
    val vadOff: Float,
)

data class ComponentAsset(
    val id: String,
    val file: String,
    val downloadFile: String,
    val kind: String,
    val gzipBytes: Long,
    val rawBytes: Long,
    val sha256Gz: String,
    val sha256Raw: String,
)

data class LidCatalogInfo(
    val version: Int,
    val nMels: Int,
    val dModel: Int,
    val heads: Int,
    val layers: Int,
    val classes: Int,
    val languages: List<String>,
    val toAsr: Map<String, String>,
    val asrSupported: List<String>,
    val asrUnsupported: List<String>,
)

data class LanguageInfo(
    val code: String,
    val bcp47: String,
    val baseCode: String,
    val script: String,
    val displayName: String,
    val nativeName: String,
    val packId: String,
    val defaultForBase: Boolean,
    val hasOwnCharacters: Boolean,
    val units: WordUnits,
    val ends: String,
    val fullStop: String,
) {
    val language: Language get() = Language.of(code)
}

data class ResolvedLanguage(val language: LanguageInfo, val pack: ModelPack)

data class AssetDescriptor(
    val id: String,
    val file: String,
    val downloadFile: String,
    val gzipBytes: Long,
    val rawBytes: Long,
    val sha256Gz: String,
    val sha256Raw: String,
    /** Optional download base URL override (e.g. the pinned TinyTranslate GitHub revision). */
    val downloadBase: String? = null,
)

class Components(
    val vad: ComponentAsset,
    val tinylid: ComponentAsset,
    val tinypar: ComponentAsset,
    val lid: LidCatalogInfo,
)

class TinyAsrCatalog(
    val upstream: UpstreamInfo,
    val packs: List<ModelPack>,
    val allLanguageEntries: List<LanguageInfo>,
    val components: Components,
) {
    val packsById: Map<String, ModelPack> = packs.associateBy { it.id }

    /** One canonical entry per runtime language code (94 entries; shared codes use their default pack). */
    val languages: List<LanguageInfo> = run {
        val seen = LinkedHashMap<String, LanguageInfo>()
        for (e in allLanguageEntries) {
            val cur = seen[e.code]
            if (cur == null || (!cur.defaultForBase && e.defaultForBase)) seen[e.code] = e
        }
        seen.values.toList()
    }

    val languagesByPack: Map<String, List<LanguageInfo>> = allLanguageEntries.groupBy { it.packId }

    val lid: LidCatalogInfo get() = components.lid

    val assets: Map<String, AssetDescriptor> = buildMap {
        for (p in packs) put(p.id, AssetDescriptor(p.id, p.file, p.downloadFile, p.gzipBytes, p.rawBytes, p.sha256Gz, p.sha256Raw))
        for (c in listOf(components.vad, components.tinylid, components.tinypar)) {
            put(c.id, AssetDescriptor(c.id, c.file, c.downloadFile, c.gzipBytes, c.rawBytes, c.sha256Gz, c.sha256Raw))
        }
    }

    fun asset(id: String): AssetDescriptor? = assets[id]

    fun pack(id: String): ModelPack = packsById[id] ?: throw IllegalArgumentException("unknown model pack: $id")

    fun languagesOf(packId: String): List<LanguageInfo> = languagesByPack[packId] ?: throw IllegalArgumentException("unknown model pack: $packId")

    fun findLanguage(code: String): LanguageInfo? = LanguageResolver.resolve(this, code)?.language

    fun resolve(code: String, packId: String? = null): ResolvedLanguage? = LanguageResolver.resolve(this, code, packId)
}
