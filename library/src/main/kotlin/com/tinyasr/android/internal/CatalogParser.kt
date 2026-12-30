package com.tinyasr.android.internal

import com.tinyasr.android.*

internal object CatalogParser {
    private val embedded: TinyAsrCatalog by lazy {
        val stream = CatalogParser::class.java.getResourceAsStream("/com/tinyasr/android/tinyasr-catalog.json")
            ?: throw IllegalStateException("tinyasr-catalog.json resource missing")
        parse(stream.use { it.readBytes().toString(Charsets.UTF_8) })
    }

    fun loadEmbedded(): TinyAsrCatalog = embedded

    fun parse(json: String): TinyAsrCatalog {
        val root = Json.parse(json).asObject()
        val up = root.obj("upstream")
        val upstream = UpstreamInfo(
            repository = up.string("repository"),
            revision = up.string("revision"),
            modelRepository = up.string("modelRepository"),
            modelRevision = up.string("modelRevision"),
            downloadBase = up.string("downloadBase"),
            license = up.string("license"),
        )
        val comps = root.obj("components")
        val vad = component(comps.obj("vad"))
        val lidObj = comps.obj("tinylid")
        val tinylid = component(lidObj)
        val tinypar = component(comps.obj("tinypar"))
        val lidLangs = lidObj.stringList("languages")
        val toAsrObj = lidObj.obj("toAsr")
        val lid = LidCatalogInfo(
            version = lidObj.int("ver"),
            nMels = lidObj.int("nMels"),
            dModel = lidObj.int("dModel"),
            heads = lidObj.int("heads"),
            layers = lidObj.int("layers"),
            classes = lidLangs.size,
            languages = lidLangs,
            toAsr = toAsrObj.values.mapValues { it.value.asString() },
            asrSupported = lidObj.stringList("asrSupported"),
            asrUnsupported = lidObj.stringList("asrUnsupported"),
        )
        val packs = root.array("packs").items.map { item ->
            val o = item.asObject()
            ModelPack(
                id = o.string("id"),
                file = o.string("file"),
                downloadFile = o.string("downloadFile"),
                format = o.string("format"),
                architecture = o.string("architecture"),
                chunkMs = o.int("chunkMs"),
                nLanguages = o.int("nLanguages"),
                languages = o.stringList("languages"),
                gzipBytes = o.long("gzSize"),
                rawBytes = o.long("rawSize"),
                sha256Gz = o.string("sha256Gz"),
                sha256Raw = o.string("sha256Raw"),
                vadOn = o.float("vadOn"),
                vadOff = o.float("vadOff"),
            )
        }
        val langs = root.array("languages").items.map { item ->
            val o = item.asObject()
            val units = when (val u = o.string("units")) {
                "word" -> WordUnits.WORD
                "char" -> WordUnits.CHAR
                "khmer" -> WordUnits.KHMER
                else -> throw JsonParseException("unknown units: $u")
            }
            LanguageInfo(
                code = o.string("code"),
                bcp47 = o.string("bcp47"),
                baseCode = o.string("base"),
                script = o.string("script"),
                displayName = o.string("displayName"),
                nativeName = o.string("nativeName"),
                packId = o.string("pack"),
                defaultForBase = o.bool("defaultForBase"),
                hasOwnCharacters = o.bool("ownCharacters"),
                units = units,
                ends = o.string("ends"),
                fullStop = o.string("fullStop"),
            )
        }
        return TinyAsrCatalog(upstream, packs, langs, Components(vad, tinylid, tinypar, lid))
    }

    private fun component(o: JsonObject): ComponentAsset = ComponentAsset(
        id = o.string("id"),
        file = o.string("file"),
        downloadFile = o.string("downloadFile"),
        kind = o.string("kind"),
        gzipBytes = o.long("gzSize"),
        rawBytes = o.long("rawSize"),
        sha256Gz = o.string("sha256Gz"),
        sha256Raw = o.string("sha256Raw"),
    )
}
