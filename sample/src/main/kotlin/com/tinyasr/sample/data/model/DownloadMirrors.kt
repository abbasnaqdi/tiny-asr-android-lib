package com.tinyasr.sample.data.model

/**
 * Download source fallbacks. Official upstream hosts (HuggingFace / raw.githubusercontent.com) are tried
 * first; essential English/Persian speech packs and fa<->en translation packs are also mirrored unmodified
 * (same SHA-256 verification) on this project's GitHub `mirrors/` directory, reachable directly or through
 * public GitHub mirrors. This keeps first-use model downloads working where the official hosts are blocked.
 */
internal object DownloadMirrors {
    const val REPO_RAW_ROOT = "https://raw.githubusercontent.com/abbasnaqdi/tiny-asr-android-lib/main/mirrors/"
    const val REPO_JSDELIVR_ROOT = "https://cdn.jsdelivr.net/gh/abbasnaqdi/tiny-asr-android-lib@main/mirrors/"
    const val REPO_GITHACK_ROOT = "https://raw.githack.com/abbasnaqdi/tiny-asr-android-lib/main/mirrors/"

    val mirrorSpeechAssets: Set<String> = setOf("vad", "tinylid", "tinypar", "en-ru-uk", "fa")
    val mirrorTranslateAssets: Set<String> = setOf(
        "core", "tt_en", "tt_en_in", "tt_en_out", "tt_fa", "tt_fa_in", "tt_fa_out",
    )

    private fun normalized(base: String): String = if (base.endsWith("/")) base else "$base/"

    private fun githubRawMirrors(rawBase: String): List<String> {
        val out = ArrayList<String>()
        out += "https://ghproxy.net/$rawBase"
        out += "https://gh-proxy.com/$rawBase"
        val prefix = "https://raw.githubusercontent.com/"
        if (rawBase.startsWith(prefix)) {
            val rest = rawBase.removePrefix(prefix)
            val parts = rest.split("/")
            if (parts.size >= 4) {
                val owner = parts[0]
                val repo = parts[1]
                val ref = parts[2]
                val path = parts.drop(3).joinToString("/").trimEnd('/')
                out += "https://raw.githack.com/$owner/$repo/$ref/$path/"
                out += "https://cdn.jsdelivr.net/gh/$owner/$repo@$ref/$path/"
            }
        }
        return out
    }

    fun candidates(assetId: String, primaryBase: String): List<String> {
        val primary = normalized(primaryBase)
        val out = LinkedHashSet<String>()
        out += primary
        if (assetId in mirrorSpeechAssets) {
            val repo = REPO_RAW_ROOT + "speech/"
            out += repo
            out += "https://ghproxy.net/$repo"
            out += "https://gh-proxy.com/$repo"
            out += REPO_GITHACK_ROOT + "speech/"
            out += REPO_JSDELIVR_ROOT + "speech/"
        } else if (assetId in mirrorTranslateAssets) {
            val repo = REPO_RAW_ROOT + "translate/"
            out += repo
            out += "https://ghproxy.net/$repo"
            out += "https://gh-proxy.com/$repo"
            out += REPO_GITHACK_ROOT + "translate/"
            out += REPO_JSDELIVR_ROOT + "translate/"
        }
        if (primary.startsWith("https://huggingface.co/")) {
            out += primary.replaceFirst("https://huggingface.co/", "https://hf.co/")
            out += primary.replaceFirst("https://huggingface.co/", "https://hf-mirror.com/")
        }
        if (primary.startsWith("https://raw.githubusercontent.com/")) {
            out += githubRawMirrors(primary)
        }
        return out.toList()
    }
}
