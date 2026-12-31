package com.tinyasr.android.internal

import com.tinyasr.android.AssetDescriptor
import com.tinyasr.android.TinyTranslateCatalog
import com.tinyasr.android.TranslateLanguageInfo
import com.tinyasr.android.TranslateUpstreamInfo

internal object TranslateCatalogParser {
    private val embedded: TinyTranslateCatalog by lazy {
        val stream = TranslateCatalogParser::class.java.getResourceAsStream("/com/tinyasr/android/tinytranslate-catalog.json")
            ?: throw IllegalStateException("tinytranslate-catalog.json resource missing")
        parse(stream.use { it.readBytes().toString(Charsets.UTF_8) })
    }

    fun loadEmbedded(): TinyTranslateCatalog = embedded

    fun parse(json: String): TinyTranslateCatalog {
        val root = Json.parse(json).asObject()
        val up = root.obj("upstream")
        val upstream = TranslateUpstreamInfo(
            repository = up.string("repository"),
            revision = up.string("revision"),
            downloadBase = up.string("downloadBase"),
            license = up.string("license"),
            modelsJsonSha256 = up.string("modelsJsonSha256"),
        )
        val core = asset(root.obj("core"))
        val assets = LinkedHashMap<String, AssetDescriptor>()
        for (item in root.array("assets").items) {
            val a = asset(item.asObject())
            assets[a.id] = a
        }
        val languages = root.array("languages").items.map { item ->
            val o = item.asObject()
            TranslateLanguageInfo(
                code = o.string("code"),
                aliases = o.stringList("aliases"),
                bcp47 = o.string("bcp47"),
                displayName = o.string("displayName"),
                nativeName = o.string("nativeName"),
            )
        }
        return TinyTranslateCatalog(upstream, core, languages, assets)
    }

    private fun asset(o: JsonObject): AssetDescriptor = AssetDescriptor(
        id = o.string("id"),
        file = o.string("file"),
        downloadFile = o.string("downloadFile"),
        gzipBytes = o.long("gzSize"),
        rawBytes = o.long("rawSize"),
        sha256Gz = o.string("sha256Gz"),
        sha256Raw = o.string("sha256Raw"),
        downloadBase = o.optString("downloadBase"),
    )
}
